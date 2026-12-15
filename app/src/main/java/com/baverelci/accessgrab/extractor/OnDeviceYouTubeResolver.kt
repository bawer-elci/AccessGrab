package com.baverelci.accessgrab.extractor

import com.baverelci.accessgrab.data.AppLogger
import com.baverelci.accessgrab.network.ExtractResponse
import com.baverelci.accessgrab.network.FormatOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class VideoStreamChoice(
    val url: String,
    val height: Int,
    val bitrate: Int,
    val isProgressive: Boolean
)

data class ResolvedYouTubeMedia(
    val canonicalUrl: String,
    val title: String,
    val author: String,
    val durationSec: Int,
    val thumbnailUrl: String,
    val hlsUrl: String?,
    val bestAudioM4aUrl: String?,
    val progressiveMp4Streams: List<VideoStreamChoice>,
    val videoOnlyAvcMp4Streams: List<VideoStreamChoice>,
    val resolvedAtMs: Long = System.currentTimeMillis()
) {
    fun pickProgressiveMp4(maxHeight: Int): VideoStreamChoice? {
        if (progressiveMp4Streams.isEmpty()) return null
        return progressiveMp4Streams
            .filter { it.height in 1..maxHeight }
            .maxWithOrNull(compareBy<VideoStreamChoice> { it.height }.thenBy { it.bitrate })
            ?: progressiveMp4Streams.minByOrNull { it.height }
    }

    fun pickVideoOnlyMp4(maxHeight: Int): VideoStreamChoice? {
        if (videoOnlyAvcMp4Streams.isEmpty()) return null
        return videoOnlyAvcMp4Streams
            .filter { it.height in 1..maxHeight }
            .maxWithOrNull(compareBy<VideoStreamChoice> { it.height }.thenBy { it.bitrate })
            ?: videoOnlyAvcMp4Streams.minByOrNull { it.height }
    }

    fun toExtractResponse(requestUrl: String): ExtractResponse {
        val mins = durationSec / 60
        val secs = durationSec % 60
        val durText = if (durationSec > 0) String.format("%02d:%02d", mins, secs) else "Canlı / Video"
        return ExtractResponse(
            success = true,
            platform = "YouTube",
            title = title,
            author = author,
            duration = durationSec,
            durationFormatted = durText,
            thumbnail = thumbnailUrl,
            url = requestUrl,
            supportedFormats = listOf(
                FormatOption("mp4", "Video (MP4)", "HD Video"),
                FormatOption("mp3", "Ses (MP3)", "Yüksek Kalite Ses")
            )
        )
    }
}

object OnDeviceYouTubeResolver {

    private const val CACHE_TTL_MS = 15 * 60 * 1000L
    private const val DEFAULT_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"

    @Volatile
    private var initialized = false

    private val cache = ConcurrentHashMap<String, ResolvedYouTubeMedia>()

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private class OkHttpNewPipeDownloader(private val client: OkHttpClient) : Downloader() {
        @Throws(IOException::class)
        override fun execute(request: Request): Response {
            val method = request.httpMethod()
            val url = request.url()
            val dataToSend = request.dataToSend()

            val reqBuilder = okhttp3.Request.Builder()
                .url(url)
                .header("User-Agent", DEFAULT_UA)

            for ((headerName, headerValues) in request.headers()) {
                reqBuilder.removeHeader(headerName)
                for (v in headerValues) {
                    reqBuilder.addHeader(headerName, v)
                }
            }

            val body = when {
                dataToSend != null -> dataToSend.toRequestBody(null)
                method.equals("POST", ignoreCase = true) || method.equals("PUT", ignoreCase = true) ->
                    ByteArray(0).toRequestBody(null)
                else -> null
            }
            reqBuilder.method(method, body)

            client.newCall(reqBuilder.build()).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                val latestUrl = resp.request.url.toString()
                return Response(
                    resp.code,
                    resp.message,
                    resp.headers.toMultimap(),
                    bodyStr,
                    latestUrl
                )
            }
        }
    }

    @Synchronized
    private fun ensureInitialized() {
        if (!initialized) {
            NewPipe.init(OkHttpNewPipeDownloader(httpClient), Localization("tr", "TR"))
            initialized = true
        }
    }

    fun sanitizeSingleUrl(raw: String): String {
        val trimmed = raw.trim()
        val gluedMatch = Regex("(https?://.+?)(?=https?://)", RegexOption.IGNORE_CASE).find(trimmed)
        return (gluedMatch?.groupValues?.get(1) ?: trimmed).trim()
    }

    fun isYouTubeSingleVideoUrl(rawUrl: String): Boolean {
        val u = sanitizeSingleUrl(rawUrl).lowercase()
        if (!u.startsWith("http://") && !u.startsWith("https://")) return false
        val isYt = u.contains("youtube.com/") || u.contains("youtu.be/")
        if (!isYt) return false
        if (u.contains("youtube.com/playlist")) return false
        if (u.contains("list=") && !u.contains("watch?v=") && !u.contains("youtu.be/")) return false
        return true
    }

    fun normalizeYouTubeUrl(rawUrl: String): String {
        val clean = sanitizeSingleUrl(rawUrl)
        val shortsMatch = Regex("youtube\\.com/shorts/([a-zA-Z0-9_-]{6,20})", RegexOption.IGNORE_CASE).find(clean)
        if (shortsMatch != null) {
            return "https://www.youtube.com/watch?v=${shortsMatch.groupValues[1]}"
        }
        val shortLinkMatch = Regex("youtu\\.be/([a-zA-Z0-9_-]{6,20})", RegexOption.IGNORE_CASE).find(clean)
        if (shortLinkMatch != null) {
            return "https://www.youtube.com/watch?v=${shortLinkMatch.groupValues[1]}"
        }
        return clean
    }

    fun invalidate(rawUrl: String) {
        val key = normalizeYouTubeUrl(rawUrl)
        cache.remove(key)
    }

    suspend fun resolve(rawUrl: String, forceRefresh: Boolean = false): ResolvedYouTubeMedia? =
        withContext(Dispatchers.IO) {
            if (!isYouTubeSingleVideoUrl(rawUrl)) return@withContext null
            val normUrl = normalizeYouTubeUrl(rawUrl)
            val now = System.currentTimeMillis()

            if (!forceRefresh) {
                val cached = cache[normUrl]
                if (cached != null && now - cached.resolvedAtMs < CACHE_TTL_MS) {
                    return@withContext cached
                }
            }

            try {
                ensureInitialized()
                val info = StreamInfo.getInfo(normUrl)

                val progressiveList = info.videoStreams.orEmpty()
                    .filter { vs ->
                        vs.isUrl &&
                            !vs.content.isNullOrBlank() &&
                            vs.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
                            vs.format == MediaFormat.MPEG_4
                    }
                    .map { vs ->
                        val h = if (vs.height > 0) vs.height else parseHeight(vs.resolution)
                        VideoStreamChoice(
                            url = vs.content,
                            height = if (h > 0) h else 360,
                            bitrate = vs.bitrate.coerceAtLeast(0),
                            isProgressive = true
                        )
                    }

                val videoOnlyAvcList = info.videoOnlyStreams.orEmpty()
                    .filter { vs ->
                        val codec = (vs.codec ?: "").lowercase()
                        vs.isUrl &&
                            !vs.content.isNullOrBlank() &&
                            vs.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
                            vs.format == MediaFormat.MPEG_4 &&
                            (codec.isBlank() || codec.startsWith("avc1") || codec.contains("h264"))
                    }
                    .map { vs ->
                        val h = if (vs.height > 0) vs.height else parseHeight(vs.resolution)
                        VideoStreamChoice(
                            url = vs.content,
                            height = if (h > 0) h else 720,
                            bitrate = vs.bitrate.coerceAtLeast(0),
                            isProgressive = false
                        )
                    }

                val m4aCandidates = info.audioStreams.orEmpty()
                    .filter { a ->
                        val codec = (a.codec ?: "").lowercase()
                        a.isUrl &&
                            !a.content.isNullOrBlank() &&
                            a.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
                            (a.format == MediaFormat.M4A || codec.startsWith("mp4a"))
                    }

                val bestM4a = m4aCandidates
                    .sortedWith(
                        compareByDescending<org.schabi.newpipe.extractor.stream.AudioStream> {
                            it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL
                        }.thenByDescending { it.averageBitrate }
                            .thenByDescending { it.bitrate }
                    )
                    .firstOrNull()
                    ?.content

                val hls = info.hlsUrl?.takeIf { it.startsWith("http") }

                if (bestM4a == null && hls == null && progressiveList.isEmpty()) {
                    return@withContext null
                }

                val resolved = ResolvedYouTubeMedia(
                    canonicalUrl = normUrl,
                    title = (info.name ?: "YouTube Medyası").trim(),
                    author = (info.uploaderName ?: "YouTube").trim(),
                    durationSec = info.duration.coerceAtLeast(0L).toInt(),
                    thumbnailUrl = info.thumbnails.orEmpty().maxByOrNull { it.height }?.url.orEmpty(),
                    hlsUrl = hls,
                    bestAudioM4aUrl = bestM4a,
                    progressiveMp4Streams = progressiveList,
                    videoOnlyAvcMp4Streams = videoOnlyAvcList,
                    resolvedAtMs = now
                )
                cache[normUrl] = resolved
                AppLogger.log(
                    "ONDEVICE_YT_OK",
                    "Cihaz içi YouTube çözüldü: ${resolved.title} (avc=${videoOnlyAvcList.size}, m4a=${bestM4a != null}, hls=${hls != null})"
                )
                resolved
            } catch (e: Throwable) {
                AppLogger.log("ONDEVICE_YT_FALLBACK", "Cihaz içi YouTube çözümü sunucuya devredildi ($normUrl): ${e.message}")
                null
            }
        }

    private fun parseHeight(res: String?): Int {
        if (res.isNullOrBlank()) return 0
        return Regex("^(\\d{3,4})").find(res.trim())?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }
}
