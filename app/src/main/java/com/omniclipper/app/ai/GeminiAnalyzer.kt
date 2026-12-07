package com.omniclipper.app.ai

import com.omniclipper.app.model.ContentCategory
import com.omniclipper.app.model.SubtitleSegment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

@Serializable
data class DetectedClipMoment(
    val startSec: Double,
    val endSec: Double,
    val score: Int,
    val hookScore: Int = 0,
    val clarityScore: Int = 0,
    val emotionScore: Int = 0,
    val shareScore: Int = 0,
    val title: String,
    val caption: String,
    val credits: String,
    val hashtags: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val subtitles: List<SubtitleSegment> = emptyList()
)

class GeminiAnalyzer {

    private val client = OkHttpClient.Builder()
        .connectTimeout(45, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun testApiKey(apiKey: String, model: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanKey = apiKey.trim()
            require(cleanKey.isNotBlank()) { "Please enter your Google AI Studio API key." }
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$model?key=$cleanKey"
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error("Gemini API error (${resp.code}): ${extractErrorMessage(body)}")
                }
                "Connected to $model successfully"
            }
        }
    }

    suspend fun analyzeVideo(
        apiKey: String,
        model: String,
        videoFile: File,
        sourceTitle: String,
        sourceChannel: String,
        category: ContentCategory,
        customPrompt: String,
        maxClips: Int,
        minClipSec: Int,
        maxClipSec: Int,
        includeCredits: Boolean,
        onProgress: (String) -> Unit
    ): List<DetectedClipMoment> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotBlank()) { "Google AI Studio API key is missing. Add it in Setup." }
        require(videoFile.exists() && videoFile.length() > 0L) { "Video file for analysis is missing." }

        val sizeMb = String.format("%.1f", videoFile.length() / (1024.0 * 1024.0))
        onProgress("Uploading video ($sizeMb MB) to Gemini AI...")
        val uploaded = uploadToGeminiFileApi(cleanKey, videoFile)
        val fileName = uploaded.first
        val fileUri = uploaded.second

        try {
            onProgress("Waiting for Gemini to process video...")
            waitUntilFileActive(cleanKey, fileName)

            onProgress("Gemini is finding best moments, captions & hashtags...")
            val prompt = buildAnalysisPrompt(
                sourceTitle = sourceTitle,
                sourceChannel = sourceChannel,
                category = category,
                customPrompt = customPrompt,
                maxClips = maxClips,
                minClipSec = minClipSec,
                maxClipSec = maxClipSec,
                includeCredits = includeCredits
            )

            val requestBodyJson = buildJsonObject {
                put("contents", buildJsonArray {
                    add(buildJsonObject {
                        put("parts", buildJsonArray {
                            add(buildJsonObject {
                                put("file_data", buildJsonObject {
                                    put("mime_type", "video/mp4")
                                    put("file_uri", fileUri)
                                })
                            })
                            add(buildJsonObject {
                                put("text", prompt)
                            })
                        })
                    })
                })
                put("generationConfig", buildJsonObject {
                    put("temperature", 0.4)
                    put("responseMimeType", "application/json")
                })
            }.toString()

            val generateUrl =
                "https://generativelanguage.googleapis.com/v1beta/models/${model.trim()}:generateContent?key=$cleanKey"
            val req = Request.Builder()
                .url(generateUrl)
                .post(requestBodyJson.toRequestBody("application/json".toMediaType()))
                .build()

            val rawResponse = client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error("Gemini generateContent failed (${resp.code}): ${extractErrorMessage(text)}")
                }
                text
            }

            parseMomentsFromResponse(rawResponse, sourceTitle, sourceChannel, includeCredits)
        } finally {
            runCatching { deleteGeminiFile(cleanKey, fileName) }
        }
    }

    private fun uploadToGeminiFileApi(apiKey: String, file: File): Pair<String, String> {
        val fileLength = file.length()
        val startReqBody = buildJsonObject {
            put("file", buildJsonObject {
                put("display_name", file.name)
            })
        }.toString()

        val startReq = Request.Builder()
            .url("https://generativelanguage.googleapis.com/upload/v1beta/files?key=$apiKey")
            .header("X-Goog-Upload-Protocol", "resumable")
            .header("X-Goog-Upload-Command", "start")
            .header("X-Goog-Upload-Header-Content-Length", fileLength.toString())
            .header("X-Goog-Upload-Header-Content-Type", "video/mp4")
            .post(startReqBody.toRequestBody("application/json".toMediaType()))
            .build()

        val uploadUrl = client.newCall(startReq).execute().use { resp ->
            if (!resp.isSuccessful) {
                val err = resp.body?.string().orEmpty()
                error("Gemini upload start failed (${resp.code}): ${extractErrorMessage(err)}")
            }
            resp.header("X-Goog-Upload-URL")
                ?: error("Gemini did not return an upload URL")
        }

        val uploadReq = Request.Builder()
            .url(uploadUrl)
            .header("Content-Length", fileLength.toString())
            .header("X-Goog-Upload-Offset", "0")
            .header("X-Goog-Upload-Command", "upload, finalize")
            .post(file.asRequestBody("video/mp4".toMediaType()))
            .build()

        val uploadRespJson = client.newCall(uploadReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                error("Gemini file upload failed (${resp.code}): ${extractErrorMessage(body)}")
            }
            json.parseToJsonElement(body).jsonObject
        }

        val fileObj = uploadRespJson["file"]?.jsonObject ?: uploadRespJson
        val name = fileObj["name"]?.jsonPrimitive?.content
            ?: error("Missing file name in Gemini upload response")
        val uri = fileObj["uri"]?.jsonPrimitive?.content
            ?: error("Missing file uri in Gemini upload response")
        return name to uri
    }

    private suspend fun waitUntilFileActive(apiKey: String, fileName: String) {
        val normalizedName = if (fileName.startsWith("files/")) fileName else "files/$fileName"
        val checkUrl = "https://generativelanguage.googleapis.com/v1beta/$normalizedName?key=$apiKey"
        repeat(120) {
            val req = Request.Builder().url(checkUrl).get().build()
            val state = client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error("Gemini file status error (${resp.code}): ${extractErrorMessage(body)}")
                }
                val obj = json.parseToJsonElement(body).jsonObject
                obj["state"]?.jsonPrimitive?.content ?: "PROCESSING"
            }
            when (state) {
                "ACTIVE" -> return
                "FAILED" -> error("Gemini could not process this video file.")
                else -> delay(2500)
            }
        }
        error("Timed out waiting for Gemini to process the video.")
    }

    private fun deleteGeminiFile(apiKey: String, fileName: String) {
        val normalizedName = if (fileName.startsWith("files/")) fileName else "files/$fileName"
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/$normalizedName?key=$apiKey")
            .delete()
            .build()
        client.newCall(req).execute().close()
    }

    private fun buildAnalysisPrompt(
        sourceTitle: String,
        sourceChannel: String,
        category: ContentCategory,
        customPrompt: String,
        maxClips: Int,
        minClipSec: Int,
        maxClipSec: Int,
        includeCredits: Boolean
    ): String {
        val guidance = buildString {
            appendLine(category.aiGuidance)
            if (customPrompt.isNotBlank()) {
                appendLine("Extra instructions from user: $customPrompt")
            }
        }
        val creditRule = if (includeCredits) {
            "Set 'credits' to a clean attribution line referencing creator '$sourceChannel' and video '$sourceTitle'."
        } else {
            "Set 'credits' to an empty string \"\"."
        }

        return """
You are an expert short-form video editor and social media strategist.
Watch and listen carefully to this entire video.
Source Title: "$sourceTitle"
Source Creator / Channel: "$sourceChannel"
Content Category: "${category.displayName}"
$guidance

Task:
Identify up to $maxClips standalone, high-retention clip moments suitable for Instagram Reels, Facebook Reels/Feed, and YouTube Shorts/Videos.
Each clip MUST:
- Have a strong opening hook and a natural ending (do NOT cut mid-sentence).
- Be between $minClipSec and $maxClipSec seconds long.
- Include accurate subtitle segments spoken during that clip, using timestamps in seconds relative to the FULL source video (between startSec and endSec). Each subtitle line should be short (2 to 6 words) so it looks crisp on mobile screens.
- $creditRule

Return ONLY valid JSON matching this exact structure:
{
  "clips": [
    {
      "startSec": 12.5,
      "endSec": 48.0,
      "score": 88,
      "hookScore": 90,
      "clarityScore": 86,
      "emotionScore": 85,
      "shareScore": 89,
      "title": "Catchy concise title under 70 characters",
      "caption": "Engaging 1-3 sentence social post caption summarizing the takeaway or hook.",
      "credits": "Credit: $sourceChannel | Source: $sourceTitle",
      "hashtags": ["#podcast", "#insights", "#motivation"],
      "tags": ["topic keyword", "creator name", "short clip"],
      "subtitles": [
        {"startSec": 12.5, "endSec": 15.0, "text": "First spoken line"},
        {"startSec": 15.0, "endSec": 17.8, "text": "Next spoken phrase"}
      ]
    }
  ]
}
        """.trimIndent()
    }

    private fun parseMomentsFromResponse(
        rawResponse: String,
        sourceTitle: String,
        sourceChannel: String,
        includeCredits: Boolean
    ): List<DetectedClipMoment> {
        val root = json.parseToJsonElement(rawResponse).jsonObject
        val candidates = root["candidates"]?.jsonArray
        if (candidates == null || candidates.isEmpty()) {
            val blockReason = root["promptFeedback"]?.jsonObject?.get("blockReason")?.jsonPrimitive?.content
            error("Gemini returned no candidates${blockReason?.let { " (blocked: $it)" } ?: ""}.")
        }

        val firstCand = candidates[0].jsonObject
        val finishReason = firstCand["finishReason"]?.jsonPrimitive?.content
        val parts = firstCand["content"]?.jsonObject?.get("parts")?.jsonArray
            ?: error("Gemini returned empty content (finishReason=$finishReason).")

        // Skip thinking parts if model returned thought blocks alongside answer
        val textPayload = parts.lastOrNull { elem ->
            val obj = elem.jsonObject
            obj["thought"]?.jsonPrimitive?.booleanOrNull != true && obj["text"] != null
        }?.jsonObject?.get("text")?.jsonPrimitive?.content
            ?: parts.lastOrNull()?.jsonObject?.get("text")?.jsonPrimitive?.content
            ?: error("Gemini returned no text output (finishReason=$finishReason).")

        val cleaned = textPayload
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val parsedElem = runCatching { json.parseToJsonElement(cleaned) }
            .getOrElse { err ->
                error("Could not parse Gemini JSON (${err.message}): ${cleaned.take(160)}")
            }

        val clipArray: JsonArray = when {
            parsedElem is JsonArray -> parsedElem
            parsedElem is JsonObject -> parsedElem["clips"]?.jsonArray
                ?: error("Gemini JSON had no 'clips' list: ${cleaned.take(160)}")
            else -> error("Unexpected Gemini JSON format.")
        }

        return clipArray.mapNotNull { elem ->
            val obj = elem.jsonObject
            val start = obj.doubleOrNull("startSec", "start_sec") ?: return@mapNotNull null
            val end = obj.doubleOrNull("endSec", "end_sec") ?: return@mapNotNull null
            if (end <= start + 3.0) return@mapNotNull null

            val defaultCredit = if (includeCredits) {
                "Credit: ${sourceChannel.ifBlank { "Original Creator" }} | Source: $sourceTitle"
            } else ""

            val subs = obj["subtitles"]?.jsonArray?.mapNotNull { subElem ->
                val subObj = subElem.jsonObject
                val s = subObj.doubleOrNull("startSec", "start_sec") ?: return@mapNotNull null
                val e = subObj.doubleOrNull("endSec", "end_sec") ?: return@mapNotNull null
                val t = subObj["text"]?.jsonPrimitive?.content?.trim().orEmpty()
                if (t.isBlank() || e <= s) null else SubtitleSegment(s, e, t)
            } ?: emptyList()

            DetectedClipMoment(
                startSec = start,
                endSec = end,
                score = obj.intOr("score", 75).coerceIn(0, 100),
                hookScore = obj.intOr("hookScore", 75).coerceIn(0, 100),
                clarityScore = obj.intOr("clarityScore", 75).coerceIn(0, 100),
                emotionScore = obj.intOr("emotionScore", 75).coerceIn(0, 100),
                shareScore = obj.intOr("shareScore", 75).coerceIn(0, 100),
                title = obj["title"]?.jsonPrimitive?.content?.trim().orEmpty()
                    .ifBlank { sourceTitle.take(65) },
                caption = obj["caption"]?.jsonPrimitive?.content?.trim().orEmpty(),
                credits = obj["credits"]?.jsonPrimitive?.content?.trim()?.ifBlank { defaultCredit }
                    ?: defaultCredit,
                hashtags = obj["hashtags"]?.jsonArray?.mapNotNull {
                    it.jsonPrimitive.content.trim().takeIf { s -> s.isNotBlank() }
                } ?: emptyList(),
                tags = obj["tags"]?.jsonArray?.mapNotNull {
                    it.jsonPrimitive.content.trim().takeIf { s -> s.isNotBlank() }
                } ?: emptyList(),
                subtitles = subs
            )
        }
    }

    private fun JsonObject.doubleOrNull(vararg keys: String): Double? {
        for (k in keys) {
            val v = this[k]?.jsonPrimitive?.content?.toDoubleOrNull()
            if (v != null) return v
        }
        return null
    }

    private fun JsonObject.intOr(key: String, fallback: Int): Int {
        return this[key]?.jsonPrimitive?.content?.toDoubleOrNull()?.toInt() ?: fallback
    }

    private fun extractErrorMessage(body: String): String {
        return runCatching {
            val obj = json.parseToJsonElement(body).jsonObject
            obj["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content ?: body.take(220)
        }.getOrDefault(body.take(220))
    }
}
