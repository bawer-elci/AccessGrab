package com.baverelci.accessgrab.network

import com.google.gson.annotations.SerializedName

data class ExtractRequest(
    @SerializedName("url") val url: String = "",
    @SerializedName("key") val key: String? = null
)

data class SearchRequest(
    @SerializedName("query") val query: String,
    @SerializedName("limit") val limit: Int = 8,
    @SerializedName("key") val key: String? = null
)

data class SearchResultItem(
    @SerializedName("platform") val platform: String,
    @SerializedName("title") val title: String,
    @SerializedName("author") val author: String,
    @SerializedName("duration") val duration: Int,
    @SerializedName("duration_formatted") val durationFormatted: String,
    @SerializedName("thumbnail") val thumbnail: String,
    @SerializedName("url") val url: String
)

data class SearchResponse(
    @SerializedName("success") val success: Boolean,
    @SerializedName("query") val query: String,
    @SerializedName("results") val results: List<SearchResultItem>
)

data class FormatOption(
    @SerializedName("format") val format: String,
    @SerializedName("label") val label: String,
    @SerializedName("desc") val desc: String
)

data class ExtractResponse(
    @SerializedName("success") val success: Boolean,
    @SerializedName("platform") val platform: String,
    @SerializedName("title") val title: String,
    @SerializedName("author") val author: String,
    @SerializedName("duration") val duration: Int,
    @SerializedName("duration_formatted") val durationFormatted: String,
    @SerializedName("thumbnail") val thumbnail: String,
    @SerializedName("url") val url: String,
    @SerializedName("supported_formats") val supportedFormats: List<FormatOption>
)

data class UpdateInfo(
    @SerializedName("latest_version_code") val latestVersionCode: Int,
    @SerializedName("latest_version_name") val latestVersionName: String,
    @SerializedName("apk_url") val apkUrl: String,
    @SerializedName("release_date") val releaseDate: String,
    @SerializedName("changelog") val changelog: String,
    @SerializedName("mandatory") val mandatory: Boolean
)

data class ErrorResponse(
    @SerializedName("detail") val detail: String?
)

data class LogReportRequest(
    @SerializedName("device_manufacturer") val deviceManufacturer: String,
    @SerializedName("device_model") val deviceModel: String,
    @SerializedName("android_version") val androidVersion: String,
    @SerializedName("sdk_int") val sdkInt: Int,
    @SerializedName("app_version") val appVersion: String,
    @SerializedName("logs") val logs: String,
    @SerializedName("user_note") val userNote: String? = null,
    @SerializedName("key") val key: String? = null
)

data class LogReportResponse(
    @SerializedName("success") val success: Boolean,
    @SerializedName("report_id") val reportId: String?,
    @SerializedName("message") val message: String?
)

data class AnnouncementInfo(
    @SerializedName("active") val active: Boolean = false,
    @SerializedName("id") val id: String = "",
    @SerializedName("title") val title: String = "",
    @SerializedName("message") val message: String = ""
)

data class FeedbackRequest(
    @SerializedName("device_info") val deviceInfo: String,
    @SerializedName("app_version") val appVersion: String,
    @SerializedName("sender_name") val senderName: String? = null,
    @SerializedName("message") val message: String,
    @SerializedName("key") val key: String? = null
)

data class FeedbackResponse(
    @SerializedName("success") val success: Boolean,
    @SerializedName("feedback_id") val feedbackId: String?,
    @SerializedName("message") val message: String?
)

data class TranscriptResponse(
    @SerializedName("success") val success: Boolean,
    @SerializedName("title") val title: String,
    @SerializedName("language") val language: String,
    @SerializedName("transcript") val transcript: String
)

data class RecognizeRequest(
    @SerializedName("audio_base64") val audioBase64: String,
    @SerializedName("ext") val ext: String = "m4a",
    @SerializedName("key") val key: String? = null
)

data class RecognizeResponse(
    @SerializedName("success") val success: Boolean = false,
    @SerializedName("recognized") val recognized: Boolean = false,
    @SerializedName("track_title") val trackTitle: String = "",
    @SerializedName("artist") val artist: String = "",
    @SerializedName("full_query") val fullQuery: String = "",
    @SerializedName("cover_url") val coverUrl: String = "",
    @SerializedName("message") val message: String? = null,
    @SerializedName("best_match") val bestMatch: SearchResultItem? = null,
    @SerializedName("results") val results: List<SearchResultItem> = emptyList()
)

data class RelatedRequest(
    @SerializedName("url") val url: String = "",
    @SerializedName("title") val title: String = "",
    @SerializedName("author") val author: String = "",
    @SerializedName("limit") val limit: Int = 8,
    @SerializedName("key") val key: String? = null
)

data class LyricsRequest(
    @SerializedName("title") val title: String = "",
    @SerializedName("artist") val artist: String = "",
    @SerializedName("url") val url: String = "",
    @SerializedName("key") val key: String? = null
)

data class LyricsResponse(
    @SerializedName("success") val success: Boolean = false,
    @SerializedName("found") val found: Boolean = false,
    @SerializedName("title") val title: String = "",
    @SerializedName("artist") val artist: String = "",
    @SerializedName("lyrics") val lyrics: String = ""
)

data class RadioStationItem(
    @SerializedName("id") val id: String = "",
    @SerializedName("name") val name: String = "",
    @SerializedName("category") val category: String = "radio",
    @SerializedName("genre") val genre: String = "Canlı Radyo",
    @SerializedName("city") val city: String = "Türkiye",
    @SerializedName("stream_url") val streamUrl: String = ""
)

data class RadioStationsResponse(
    @SerializedName("success") val success: Boolean = false,
    @SerializedName("category") val category: String = "",
    @SerializedName("query") val query: String = "",
    @SerializedName("stations") val stations: List<RadioStationItem> = emptyList()
)

data class DubbingCue(
    @SerializedName("start_ms") val startMs: Int = 0,
    @SerializedName("end_ms") val endMs: Int = 0,
    @SerializedName("text") val text: String = ""
)

data class DubbingResponse(
    @SerializedName("success") val success: Boolean = false,
    @SerializedName("title") val title: String = "",
    @SerializedName("source_language") val sourceLanguage: String = "",
    @SerializedName("cue_count") val cueCount: Int = 0,
    @SerializedName("cues") val cues: List<DubbingCue> = emptyList()
)
