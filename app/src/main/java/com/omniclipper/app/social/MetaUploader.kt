package com.omniclipper.app.social

import com.omniclipper.app.model.ClipItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

class MetaUploader {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    companion object {
        private const val GRAPH_VERSION = "v21.0"
        private const val GRAPH_BASE = "https://graph.facebook.com/$GRAPH_VERSION"
        private const val RUPLOAD_BASE = "https://rupload.facebook.com"
    }

    suspend fun testInstagram(igUserId: String, token: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanId = igUserId.trim()
            val cleanToken = token.trim()
            require(cleanId.isNotBlank() && cleanToken.isNotBlank()) {
                "Enter Instagram User ID and Access Token."
            }
            val req = Request.Builder()
                .url("$GRAPH_BASE/$cleanId?fields=id,username&access_token=$cleanToken")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("Instagram check failed (${resp.code}): $body")
                val obj = json.parseToJsonElement(body).jsonObject
                val username = obj["username"]?.jsonPrimitive?.content ?: cleanId
                "@$username"
            }
        }
    }

    suspend fun testFacebookPage(pageId: String, pageToken: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanId = pageId.trim()
            val cleanToken = pageToken.trim()
            require(cleanId.isNotBlank() && cleanToken.isNotBlank()) {
                "Enter Facebook Page ID and Page Access Token."
            }
            val req = Request.Builder()
                .url("$GRAPH_BASE/$cleanId?fields=id,name&access_token=$cleanToken")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("Facebook check failed (${resp.code}): $body")
                val obj = json.parseToJsonElement(body).jsonObject
                obj["name"]?.jsonPrimitive?.content ?: cleanId
            }
        }
    }

    suspend fun uploadInstagramReelOrVideo(
        igUserId: String,
        accessToken: String,
        clip: ClipItem,
        videoFile: File,
        isReels: Boolean = true
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanId = igUserId.trim()
            val cleanToken = accessToken.trim()
            require(cleanId.isNotBlank() && cleanToken.isNotBlank()) {
                "Instagram credentials are missing in Settings."
            }
            require(videoFile.exists() && videoFile.length() > 0L) { "Video file not found." }

            // 1. Create resumable media container
            val form = FormBody.Builder()
                .add("access_token", cleanToken)
                .add("upload_type", "resumable")
                .add("media_type", if (isReels) "REELS" else "VIDEO")
                .add("caption", clip.fullSocialCaption().take(2150))
                .apply {
                    if (isReels) add("share_to_feed", "true")
                }
                .build()

            val createReq = Request.Builder()
                .url("$GRAPH_BASE/$cleanId/media")
                .post(form)
                .build()

            val containerId = client.newCall(createReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("IG container creation failed (${resp.code}): $body")
                json.parseToJsonElement(body).jsonObject["id"]?.jsonPrimitive?.content
                    ?: error("Missing Instagram container ID")
            }

            // 2. Upload binary video to rupload.facebook.com
            val fileSize = videoFile.length()
            val uploadReq = Request.Builder()
                .url("$RUPLOAD_BASE/ig-api-upload/$GRAPH_VERSION/$containerId")
                .header("Authorization", "OAuth $cleanToken")
                .header("offset", "0")
                .header("file_size", fileSize.toString())
                .header("Content-Type", "video/mp4")
                .post(videoFile.asRequestBody("video/mp4".toMediaType()))
                .build()

            client.newCall(uploadReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("IG binary upload failed (${resp.code}): $body")
            }

            // 3. Poll until container processing is FINISHED
            var ready = false
            repeat(36) {
                val statusReq = Request.Builder()
                    .url("$GRAPH_BASE/$containerId?fields=status_code,status&access_token=$cleanToken")
                    .get()
                    .build()
                val statusCode = client.newCall(statusReq).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) error("IG status check failed (${resp.code}): $body")
                    json.parseToJsonElement(body).jsonObject["status_code"]?.jsonPrimitive?.content ?: ""
                }
                when (statusCode) {
                    "FINISHED" -> {
                        ready = true
                        return@repeat
                    }
                    "ERROR", "EXPIRED" -> error("Instagram video processing failed ($statusCode).")
                    else -> delay(5000)
                }
            }
            require(ready) { "Timed out waiting for Instagram to finish processing video." }

            // 4. Publish container
            val pubForm = FormBody.Builder()
                .add("creation_id", containerId)
                .add("access_token", cleanToken)
                .build()
            val pubReq = Request.Builder()
                .url("$GRAPH_BASE/$cleanId/media_publish")
                .post(pubForm)
                .build()

            val mediaId = client.newCall(pubReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("IG publish failed (${resp.code}): $body")
                json.parseToJsonElement(body).jsonObject["id"]?.jsonPrimitive?.content ?: containerId
            }

            "https://www.instagram.com/reel/$mediaId"
        }
    }

    suspend fun uploadFacebookReel(
        pageId: String,
        pageAccessToken: String,
        clip: ClipItem,
        videoFile: File
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPageId = pageId.trim()
            val cleanToken = pageAccessToken.trim()
            require(cleanPageId.isNotBlank() && cleanToken.isNotBlank()) {
                "Facebook Page credentials are missing in Settings."
            }
            require(videoFile.exists() && videoFile.length() > 0L) { "Video file not found." }

            // 1. Start upload session
            val startForm = FormBody.Builder()
                .add("upload_phase", "start")
                .add("access_token", cleanToken)
                .build()
            val startReq = Request.Builder()
                .url("$GRAPH_BASE/$cleanPageId/video_reels")
                .post(startForm)
                .build()

            val startObj = client.newCall(startReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("FB Reel start failed (${resp.code}): $body")
                json.parseToJsonElement(body).jsonObject
            }

            val videoId = startObj["video_id"]?.jsonPrimitive?.content
                ?: error("Missing video_id from Facebook Reels start")
            val uploadUrl = startObj["upload_url"]?.jsonPrimitive?.content
                ?: "$RUPLOAD_BASE/video-upload/$GRAPH_VERSION/$videoId"

            // 2. Upload binary video
            val fileSize = videoFile.length()
            val uploadReq = Request.Builder()
                .url(uploadUrl)
                .header("Authorization", "OAuth $cleanToken")
                .header("offset", "0")
                .header("file_size", fileSize.toString())
                .post(videoFile.asRequestBody("application/octet-stream".toMediaType()))
                .build()

            client.newCall(uploadReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("FB Reel upload failed (${resp.code}): $body")
            }

            // 3. Finish & publish
            val finishForm = FormBody.Builder()
                .add("upload_phase", "finish")
                .add("video_id", videoId)
                .add("video_state", "PUBLISHED")
                .add("description", clip.fullSocialCaption())
                .add("access_token", cleanToken)
                .build()

            val finishReq = Request.Builder()
                .url("$GRAPH_BASE/$cleanPageId/video_reels")
                .post(finishForm)
                .build()

            client.newCall(finishReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("FB Reel publish failed (${resp.code}): $body")
            }

            "https://www.facebook.com/reel/$videoId"
        }
    }

    suspend fun uploadFacebookFeedVideo(
        pageId: String,
        pageAccessToken: String,
        clip: ClipItem,
        videoFile: File
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPageId = pageId.trim()
            val cleanToken = pageAccessToken.trim()
            require(cleanPageId.isNotBlank() && cleanToken.isNotBlank()) {
                "Facebook Page credentials are missing in Settings."
            }
            require(videoFile.exists() && videoFile.length() > 0L) { "Video file not found." }

            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("access_token", cleanToken)
                .addFormDataPart("title", clip.title)
                .addFormDataPart("description", clip.fullSocialCaption())
                .addFormDataPart(
                    "source",
                    videoFile.name,
                    videoFile.asRequestBody("video/mp4".toMediaType())
                )
                .build()

            val req = Request.Builder()
                .url("https://graph-video.facebook.com/$GRAPH_VERSION/$cleanPageId/videos")
                .post(multipart)
                .build()

            val videoId = client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("FB video upload failed (${resp.code}): $body")
                json.parseToJsonElement(body).jsonObject["id"]?.jsonPrimitive?.content ?: "uploaded"
            }

            "https://www.facebook.com/$cleanPageId/videos/$videoId"
        }
    }
}
