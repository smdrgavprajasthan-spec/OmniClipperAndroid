package com.omniclipper.app.social

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.browser.customtabs.CustomTabsIntent
import com.omniclipper.app.data.SettingsStore
import com.omniclipper.app.model.AspectRatioSpec
import com.omniclipper.app.model.ClipItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

class YouTubeUploader(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    companion object {
        private const val REDIRECT_PORT = 8910
        private const val REDIRECT_URI = "http://127.0.0.1:$REDIRECT_PORT/callback"
        private const val AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
        private const val TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
        private const val SCOPE =
            "https://www.googleapis.com/auth/youtube.upload https://www.googleapis.com/auth/youtube.readonly"
    }

    suspend fun signInWithGoogle(
        clientId: String,
        clientSecret: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanClientId = clientId.trim()
            require(cleanClientId.isNotBlank()) { "Enter your Google Cloud OAuth Client ID first." }

            val verifier = generateCodeVerifier()
            val challenge = generateCodeChallenge(verifier)

            val serverSocket = ServerSocket(REDIRECT_PORT, 1, InetAddress.getByName("127.0.0.1")).apply {
                soTimeout = 180_000
            }

            try {
                val authUri = Uri.parse(AUTH_ENDPOINT).buildUpon()
                    .appendQueryParameter("client_id", cleanClientId)
                    .appendQueryParameter("redirect_uri", REDIRECT_URI)
                    .appendQueryParameter("response_type", "code")
                    .appendQueryParameter("scope", SCOPE)
                    .appendQueryParameter("access_type", "offline")
                    .appendQueryParameter("prompt", "consent")
                    .appendQueryParameter("code_challenge", challenge)
                    .appendQueryParameter("code_challenge_method", "S256")
                    .build()

                withContext(Dispatchers.Main) {
                    val customTabs = CustomTabsIntent.Builder().build()
                    customTabs.intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    customTabs.launchUrl(context, authUri)
                }

                val code = waitForCallbackCode(serverSocket)
                exchangeCodeForTokens(cleanClientId, clientSecret.trim(), code, verifier)
            } finally {
                runCatching { serverSocket.close() }
            }
        }
    }

    private fun waitForCallbackCode(serverSocket: ServerSocket): String {
        serverSocket.accept().use { socket ->
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val requestLine = reader.readLine().orEmpty()
            val path = requestLine.split(" ").getOrNull(1).orEmpty()
            val query = path.substringAfter("?", "")
            val params = query.split("&").mapNotNull { part ->
                val idx = part.indexOf("=")
                if (idx <= 0) null
                else URLDecoder.decode(part.substring(0, idx), "UTF-8") to
                    URLDecoder.decode(part.substring(idx + 1), "UTF-8")
            }.toMap()

            val html = if (params.containsKey("code")) {
                "<html><body style='font-family:sans-serif;text-align:center;padding:40px;'>" +
                    "<h2>YouTube Connected!</h2><p>You can close this tab and return to OmniClipper.</p></body></html>"
            } else {
                "<html><body style='font-family:sans-serif;text-align:center;padding:40px;'>" +
                    "<h2>Sign-In Cancelled</h2><p>${params["error"] ?: "No authorization code received."}</p></body></html>"
            }

            val response = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=UTF-8\r\nContent-Length: ${html.toByteArray().size}\r\nConnection: close\r\n\r\n$html"
            socket.getOutputStream().write(response.toByteArray())
            socket.getOutputStream().flush()

            params["error"]?.let { error("Google OAuth error: $it") }
            return params["code"] ?: error("Did not receive Google authorization code.")
        }
    }

    private fun exchangeCodeForTokens(
        clientId: String,
        clientSecret: String,
        code: String,
        verifier: String
    ): String {
        val formBuilder = FormBody.Builder()
            .add("client_id", clientId)
            .add("code", code)
            .add("code_verifier", verifier)
            .add("redirect_uri", REDIRECT_URI)
            .add("grant_type", "authorization_code")
        if (clientSecret.isNotBlank()) {
            formBuilder.add("client_secret", clientSecret)
        }

        val req = Request.Builder().url(TOKEN_ENDPOINT).post(formBuilder.build()).build()
        val tokenObj = client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("Token exchange failed (${resp.code}): $body")
            json.parseToJsonElement(body).jsonObject
        }

        val accessToken = tokenObj["access_token"]?.jsonPrimitive?.content
            ?: error("Missing access_token")
        val refreshToken = tokenObj["refresh_token"]?.jsonPrimitive?.content.orEmpty()
        val expiresInSec = tokenObj["expires_in"]?.jsonPrimitive?.content?.toLongOrNull() ?: 3600L
        val channelName = fetchChannelName(accessToken)

        SettingsStore.get(context).update { s ->
            s.copy(
                ytClientId = clientId,
                ytClientSecret = clientSecret,
                ytAccessToken = accessToken,
                ytRefreshToken = refreshToken.ifBlank { s.ytRefreshToken },
                ytTokenExpiryMs = System.currentTimeMillis() + (expiresInSec - 60) * 1000L,
                ytChannelName = channelName
            )
        }
        return channelName
    }

    private fun ensureValidAccessToken(): String {
        val store = SettingsStore.get(context)
        val s = store.current()
        require(s.ytRefreshToken.isNotBlank() || s.ytAccessToken.isNotBlank()) {
            "YouTube is not connected. Sign in from Settings first."
        }
        if (s.ytAccessToken.isNotBlank() && System.currentTimeMillis() < s.ytTokenExpiryMs) {
            return s.ytAccessToken
        }
        require(s.ytRefreshToken.isNotBlank() && s.ytClientId.isNotBlank()) {
            "YouTube token expired. Please sign in again in Settings."
        }

        val form = FormBody.Builder()
            .add("client_id", s.ytClientId)
            .add("refresh_token", s.ytRefreshToken)
            .add("grant_type", "refresh_token")
        if (s.ytClientSecret.isNotBlank()) {
            form.add("client_secret", s.ytClientSecret)
        }

        val req = Request.Builder().url(TOKEN_ENDPOINT).post(form.build()).build()
        val tokenObj = client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("Token refresh failed (${resp.code}): $body")
            json.parseToJsonElement(body).jsonObject
        }

        val newAccess = tokenObj["access_token"]?.jsonPrimitive?.content
            ?: error("Missing refreshed access_token")
        val expiresIn = tokenObj["expires_in"]?.jsonPrimitive?.content?.toLongOrNull() ?: 3600L

        store.update { curr ->
            curr.copy(
                ytAccessToken = newAccess,
                ytTokenExpiryMs = System.currentTimeMillis() + (expiresIn - 60) * 1000L
            )
        }
        return newAccess
    }

    private fun fetchChannelName(accessToken: String): String {
        val req = Request.Builder()
            .url("https://www.googleapis.com/youtube/v3/channels?part=snippet&mine=true")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use "YouTube Channel"
                val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                obj["items"]?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("snippet")
                    ?.jsonObject?.get("title")
                    ?.jsonPrimitive?.content
                    ?: "YouTube Channel"
            }
        }.getOrDefault("YouTube Channel")
    }

    suspend fun uploadClip(
        clip: ClipItem,
        videoFile: File,
        aspectRatio: AspectRatioSpec,
        privacyStatus: String = "public"
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(videoFile.exists() && videoFile.length() > 0L) { "Clip video file not found." }
            val accessToken = ensureValidAccessToken()

            val isShorts = aspectRatio == AspectRatioSpec.VERTICAL_9_16 &&
                (clip.endSec - clip.startSec) <= 60.0
            val titleWithShortTag = if (isShorts && !clip.title.contains("#Shorts", ignoreCase = true)) {
                "${clip.title.take(88)} #Shorts"
            } else {
                clip.title.take(98)
            }

            val description = clip.fullSocialCaption()
            val metadataJson = buildJsonObject {
                put("snippet", buildJsonObject {
                    put("title", titleWithShortTag)
                    put("description", description)
                    put("tags", buildJsonArray {
                        clip.tags.take(15).forEach { tag ->
                            add(kotlinx.serialization.json.JsonPrimitive(tag))
                        }
                    })
                    put("categoryId", "22")
                })
                put("status", buildJsonObject {
                    put("privacyStatus", privacyStatus)
                    put("selfDeclaredMadeForKids", false)
                })
            }.toString()

            val fileLength = videoFile.length()
            val initReq = Request.Builder()
                .url("https://www.googleapis.com/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status")
                .header("Authorization", "Bearer $accessToken")
                .header("X-Upload-Content-Length", fileLength.toString())
                .header("X-Upload-Content-Type", "video/mp4")
                .post(metadataJson.toRequestBody("application/json; charset=UTF-8".toMediaType()))
                .build()

            val uploadUrl = client.newCall(initReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("YouTube upload init failed (${resp.code}): ${resp.body?.string().orEmpty()}")
                }
                resp.header("Location") ?: error("Missing YouTube upload Location header")
            }

            val uploadReq = Request.Builder()
                .url(uploadUrl)
                .header("Authorization", "Bearer $accessToken")
                .header("Content-Length", fileLength.toString())
                .put(videoFile.asRequestBody("video/mp4".toMediaType()))
                .build()

            val videoId = client.newCall(uploadReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("YouTube video upload failed (${resp.code}): $body")
                json.parseToJsonElement(body).jsonObject["id"]?.jsonPrimitive?.content
                    ?: error("Missing video ID in YouTube response")
            }

            if (isShorts) "https://youtube.com/shorts/$videoId" else "https://youtu.be/$videoId"
        }
    }

    private fun generateCodeVerifier(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun generateCodeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }
}
