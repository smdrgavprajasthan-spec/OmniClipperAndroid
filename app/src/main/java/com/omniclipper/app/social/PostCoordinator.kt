package com.omniclipper.app.social

import android.content.Context
import com.omniclipper.app.data.ClipRepository
import com.omniclipper.app.data.SettingsStore
import com.omniclipper.app.model.ClipItem
import com.omniclipper.app.model.ClipStatus
import com.omniclipper.app.model.TargetPlatform
import java.io.File
import java.util.Calendar

class PostCoordinator(private val context: Context) {

    private val ytUploader = YouTubeUploader(context)
    private val metaUploader = MetaUploader()
    private val settingsStore = SettingsStore.get(context)
    private val repo = ClipRepository.get(context)

    fun isInQuietHours(): Boolean {
        val s = settingsStore.current()
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return if (s.quietStartHour <= s.quietEndHour) {
            hour in s.quietStartHour until s.quietEndHour
        } else {
            hour >= s.quietStartHour || hour < s.quietEndHour
        }
    }

    fun canAutoPostNow(): Pair<Boolean, String> {
        val s = settingsStore.current()
        if (!s.autoPostEnabled) return false to "Auto-post is disabled"
        if (isInQuietHours()) return false to "Inside quiet hours (${s.quietStartHour}:00 - ${s.quietEndHour}:00)"
        if (repo.postsInLast24Hours() >= s.dailyPostLimit) {
            return false to "Daily post limit (${s.dailyPostLimit}) reached"
        }
        val lastMs = repo.lastPostTimestampMs()
        if (lastMs > 0L) {
            val elapsedMin = (System.currentTimeMillis() - lastMs) / 60_000L
            if (elapsedMin < s.minSpacingMinutes) {
                return false to "Waiting ${s.minSpacingMinutes - elapsedMin}m spacing before next post"
            }
        }
        return true to "OK"
    }

    suspend fun postClipToPlatform(
        clip: ClipItem,
        platform: TargetPlatform
    ): Result<String> {
        val s = settingsStore.current()
        val variant = clip.variantFor(platform)
            ?: return Result.failure(IllegalStateException("No rendered video found for ${platform.displayName}"))
        val videoFile = File(variant.filePath)
        if (!videoFile.exists()) {
            return Result.failure(IllegalStateException("Rendered file missing on disk"))
        }

        val result = when (platform) {
            TargetPlatform.YOUTUBE_SHORTS,
            TargetPlatform.YOUTUBE_VIDEO -> {
                ytUploader.uploadClip(clip, videoFile, variant.aspectRatio)
            }
            TargetPlatform.INSTAGRAM_REELS -> {
                metaUploader.uploadInstagramReelOrVideo(
                    igUserId = s.igUserId,
                    accessToken = s.igAccessToken,
                    clip = clip,
                    videoFile = videoFile,
                    isReels = true
                )
            }
            TargetPlatform.INSTAGRAM_FEED -> {
                metaUploader.uploadInstagramReelOrVideo(
                    igUserId = s.igUserId,
                    accessToken = s.igAccessToken,
                    clip = clip,
                    videoFile = videoFile,
                    isReels = false
                )
            }
            TargetPlatform.FACEBOOK_REELS -> {
                metaUploader.uploadFacebookReel(
                    pageId = s.fbPageId,
                    pageAccessToken = s.fbPageAccessToken,
                    clip = clip,
                    videoFile = videoFile
                )
            }
            TargetPlatform.FACEBOOK_SQUARE,
            TargetPlatform.FACEBOOK_VIDEO -> {
                metaUploader.uploadFacebookFeedVideo(
                    pageId = s.fbPageId,
                    pageAccessToken = s.fbPageAccessToken,
                    clip = clip,
                    videoFile = videoFile
                )
            }
        }

        result.onSuccess { url ->
            repo.recordPostNow()
            repo.updateClip(clip.id) { curr ->
                val updatedMap = curr.postedPlatforms + (platform.displayName to url)
                curr.copy(
                    status = ClipStatus.POSTED,
                    postedPlatforms = updatedMap,
                    lastError = null
                )
            }
        }.onFailure { err ->
            repo.updateClip(clip.id) { curr ->
                curr.copy(
                    status = if (curr.postedPlatforms.isEmpty()) ClipStatus.FAILED else curr.status,
                    lastError = "${platform.displayName}: ${err.message}"
                )
            }
        }

        return result
    }

    suspend fun postClipToAllConnectedTargets(clip: ClipItem): List<Pair<TargetPlatform, Result<String>>> {
        val s = settingsStore.current()
        val desiredPlatforms = clip.variants.flatMap { it.platforms }.distinct()
        val results = mutableListOf<Pair<TargetPlatform, Result<String>>>()

        repo.updateClip(clip.id) { it.copy(status = ClipStatus.POSTING, lastError = null) }

        for (platform in desiredPlatforms) {
            if (clip.postedPlatforms.containsKey(platform.displayName)) continue
            val isConfigured = when (platform) {
                TargetPlatform.YOUTUBE_SHORTS,
                TargetPlatform.YOUTUBE_VIDEO -> s.ytRefreshToken.isNotBlank() || s.ytAccessToken.isNotBlank()
                TargetPlatform.INSTAGRAM_REELS,
                TargetPlatform.INSTAGRAM_FEED -> s.igUserId.isNotBlank() && s.igAccessToken.isNotBlank()
                TargetPlatform.FACEBOOK_REELS,
                TargetPlatform.FACEBOOK_SQUARE,
                TargetPlatform.FACEBOOK_VIDEO -> s.fbPageId.isNotBlank() && s.fbPageAccessToken.isNotBlank()
            }
            if (!isConfigured) continue

            val res = postClipToPlatform(clip, platform)
            results += platform to res
        }

        if (results.isEmpty()) {
            repo.updateClip(clip.id) {
                it.copy(
                    status = ClipStatus.PENDING_REVIEW,
                    lastError = "No connected accounts match this clip's target platforms. Connect accounts in Settings or use Share."
                )
            }
        }
        return results
    }
}
