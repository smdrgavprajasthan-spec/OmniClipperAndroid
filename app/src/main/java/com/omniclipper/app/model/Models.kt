package com.omniclipper.app.model

import kotlinx.serialization.Serializable

@Serializable
enum class AspectRatioSpec(
    val id: String,
    val label: String,
    val width: Int,
    val height: Int
) {
    VERTICAL_9_16("9:16", "9:16 Vertical (1080x1920)", 1080, 1920),
    PORTRAIT_4_5("4:5", "4:5 Portrait (1080x1350)", 1080, 1350),
    SQUARE_1_1("1:1", "1:1 Square (1080x1080)", 1080, 1080),
    LANDSCAPE_16_9("16:9", "16:9 Landscape (1920x1080)", 1920, 1080)
}

@Serializable
enum class TargetPlatform(
    val displayName: String,
    val aspectRatio: AspectRatioSpec,
    val maxDurationSec: Int
) {
    YOUTUBE_SHORTS("YouTube Shorts", AspectRatioSpec.VERTICAL_9_16, 60),
    INSTAGRAM_REELS("Instagram Reels", AspectRatioSpec.VERTICAL_9_16, 90),
    FACEBOOK_REELS("Facebook Reels", AspectRatioSpec.VERTICAL_9_16, 90),
    INSTAGRAM_FEED("Instagram Feed (4:5)", AspectRatioSpec.PORTRAIT_4_5, 60),
    FACEBOOK_SQUARE("Facebook Square (1:1)", AspectRatioSpec.SQUARE_1_1, 120),
    YOUTUBE_VIDEO("YouTube Video (16:9)", AspectRatioSpec.LANDSCAPE_16_9, 180),
    FACEBOOK_VIDEO("Facebook Video (16:9)", AspectRatioSpec.LANDSCAPE_16_9, 180)
}

@Serializable
enum class FramingMode(val displayName: String, val description: String) {
    BLUR_FILL("Blur-Fill Fit", "Keeps full speaker/frame visible with blurred background"),
    CENTER_CROP("Center Crop", "Fills the entire screen by zooming center")
}

@Serializable
enum class ContentCategory(val displayName: String, val aiGuidance: String) {
    PODCAST_INTERVIEW(
        "Podcasts & Interviews",
        "Find compelling stories, sharp disagreements, surprising insights, emotional truths, or memorable one-liners."
    ),
    NEWS_COMMENTARY(
        "News, Tech & Commentary",
        "Find breaking takeaways, clear explanations, bold predictions, or strong reactions to current topics."
    ),
    EDUCATION_FINANCE(
        "Education, Finance & Tutorials",
        "Find actionable tips, clear step-by-step explanations, myth-busting moments, or high-value advice."
    ),
    MOTIVATION_SPEECH(
        "Motivation & Speeches",
        "Find inspiring quotes, mindset shifts, emotional delivery peaks, or punchy life lessons."
    ),
    COMEDY_IRL_VLOG(
        "Comedy, Vlogs & IRL",
        "Find genuine laughs, unexpected real-life moments, storytelling payoffs, or high-energy reactions."
    ),
    EVENTS_HIGHLIGHTS(
        "Events, Conferences & Q&A",
        "Find audience reactions, standout Q&A answers, product reveals, or key stage moments."
    ),
    CUSTOM(
        "Custom Category",
        "Follow the user's custom clipping instructions closely."
    )
}

@Serializable
enum class ClipStatus {
    PENDING_REVIEW,
    POSTING,
    POSTED,
    REJECTED,
    FAILED
}

@Serializable
data class SubtitleSegment(
    val startSec: Double,
    val endSec: Double,
    val text: String
)

@Serializable
data class ClipVariant(
    val aspectRatio: AspectRatioSpec,
    val filePath: String,
    val platforms: List<TargetPlatform>
)

@Serializable
data class ClipItem(
    val id: String,
    val sourceTitle: String,
    val sourceChannel: String,
    val sourceUrl: String,
    val category: ContentCategory,
    val score: Int,
    val hookScore: Int = 0,
    val clarityScore: Int = 0,
    val emotionScore: Int = 0,
    val shareScore: Int = 0,
    val title: String,
    val caption: String,
    val credits: String,
    val hashtags: List<String>,
    val tags: List<String>,
    val startSec: Double,
    val endSec: Double,
    val subtitles: List<SubtitleSegment> = emptyList(),
    val variants: List<ClipVariant> = emptyList(),
    val status: ClipStatus = ClipStatus.PENDING_REVIEW,
    val postedPlatforms: Map<String, String> = emptyMap(),
    val lastError: String? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis()
) {
    fun fullSocialCaption(): String {
        val parts = mutableListOf<String>()
        if (caption.isNotBlank()) parts += caption.trim()
        if (credits.isNotBlank()) parts += credits.trim()
        if (hashtags.isNotEmpty()) {
            parts += hashtags.joinToString(" ") { tag ->
                if (tag.startsWith("#")) tag else "#${tag.replace(" ", "")}"
            }
        }
        return parts.joinToString("\n\n")
    }

    fun variantFor(platform: TargetPlatform): ClipVariant? {
        return variants.firstOrNull { platform in it.platforms }
            ?: variants.firstOrNull { it.aspectRatio == platform.aspectRatio }
            ?: variants.firstOrNull()
    }
}

@Serializable
data class LiveWatchTarget(
    val id: String,
    val url: String,
    val label: String,
    val category: ContentCategory = ContentCategory.PODCAST_INTERVIEW,
    val customPrompt: String = "",
    val platforms: List<TargetPlatform> = listOf(
        TargetPlatform.YOUTUBE_SHORTS,
        TargetPlatform.INSTAGRAM_REELS,
        TargetPlatform.FACEBOOK_REELS
    ),
    val framingMode: FramingMode = FramingMode.BLUR_FILL,
    val pollIntervalMinutes: Int = 3,
    val segmentSeconds: Int = 150,
    val enabled: Boolean = true,
    val lastCheckedMs: Long = 0L,
    val lastStatus: String = "Ready"
)

@Serializable
data class AccountSettings(
    val geminiApiKey: String = "",
    val geminiModel: String = "gemini-2.5-flash",
    // YouTube OAuth 2.0 (Google Cloud Desktop/Installed OAuth Client)
    val ytClientId: String = "",
    val ytClientSecret: String = "",
    val ytAccessToken: String = "",
    val ytRefreshToken: String = "",
    val ytTokenExpiryMs: Long = 0L,
    val ytChannelName: String = "",
    // Instagram Graph API (Professional account + Long-lived token)
    val igUserId: String = "",
    val igAccessToken: String = "",
    val igUsername: String = "",
    // Facebook Page Graph API
    val fbPageId: String = "",
    val fbPageAccessToken: String = "",
    val fbPageName: String = "",
    // Automation & Rendering preferences
    val autoPostEnabled: Boolean = false,
    val minAutoPostScore: Int = 78,
    val dailyPostLimit: Int = 6,
    val minSpacingMinutes: Int = 45,
    val quietStartHour: Int = 23,
    val quietEndHour: Int = 7,
    val burnSubtitles: Boolean = true,
    val includeCredits: Boolean = true,
    val watermarkText: String = "",
    val maxClipsPerVideo: Int = 4,
    val clipMinSeconds: Int = 20,
    val clipMaxSeconds: Int = 55
)
