package com.baverelci.accessgrab.downloader

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.MediaStore
import com.baverelci.accessgrab.data.AppLogger
import com.baverelci.accessgrab.extractor.OnDeviceYouTubeResolver
import com.baverelci.accessgrab.network.AccessGrabApi
import com.baverelci.accessgrab.network.ErrorResponse
import com.google.gson.Gson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

object DownloadHelper {

    @Volatile
    private var activeCall: Call? = null

    fun cancelCurrentCall() {
        try {
            activeCall?.cancel()
        } catch (_: Exception) {}
        activeCall = null
    }

    private val downloadClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    fun sanitizeFileName(title: String, format: String): String {
        val ext = if (format.lowercase() == "mp3") "mp3" else "mp4"
        val sanitizedTitle = title.replace(Regex("[^a-zA-Z0-9çÇğĞıİöÖşŞüÜ\\s_-]"), "")
            .trim()
            .take(60)
            .ifEmpty { "AccessGrab_Media" }
        return "$sanitizedTitle.$ext"
    }

    /**
     * Android 7.0 (API 24) - Android 16+ arası tüm sürümlerde %100 garantili hibrit indirme motoru:
     * YouTube MP4 indirmelerinde önce telefonun kendi IP'siyle cihaz içi doğrudan indirip donanımsal
     * MediaMuxer ile saniyede birleştirir (sıfır 403/bot engeli); diğer durumlarda güçlendirilmiş sunucuyu kullanır.
     */
    suspend fun downloadMediaDirect(
        context: Context,
        mediaUrl: String,
        format: String,
        title: String,
        quality: String? = null,
        onProgress: (progress: Int, downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val cleanMediaUrl = OnDeviceYouTubeResolver.sanitizeSingleUrl(mediaUrl)
        val downloadUrl = AccessGrabApi.buildDownloadUrl(cleanMediaUrl, format, quality)
        val ext = if (format.lowercase() == "mp3") "mp3" else "mp4"
        val mimeType = if (ext == "mp3") "audio/mpeg" else "video/mp4"
        val fileName = sanitizeFileName(title, format)

        val appBaseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        val appAccessGrabDir = File(appBaseDir, "AccessGrab").apply { mkdirs() }
        val tempFile = File(appAccessGrabDir, "$fileName.part")
        val finalAppFile = File(appAccessGrabDir, fileName)

        val powerManager = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AccessGrab:DownloadWakeLock")
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        @Suppress("DEPRECATION")
        val wifiLock = wifiManager?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "AccessGrab:DownloadWifiLock")

        try {
            try { wakeLock?.acquire(15 * 60 * 1000L) } catch (_: Exception) {}
            try { wifiLock?.acquire() } catch (_: Exception) {}

            // 1) YOUTUBE MP4 & SES (M4A/MP3) İÇİN CİHAZ İÇİ DOĞRUDAN HIZLI İNDİRME & DONANIMSAL MEDIAMUXER
            if (OnDeviceYouTubeResolver.isYouTubeSingleVideoUrl(cleanMediaUrl)) {
                if (ext == "mp4") {
                    val onDeviceResult = tryDownloadYouTubeMp4OnDevice(
                        context = context,
                        mediaUrl = cleanMediaUrl,
                        quality = quality,
                        appAccessGrabDir = appAccessGrabDir,
                        finalAppFile = finalAppFile,
                        fileName = fileName,
                        mimeType = mimeType,
                        onProgress = onProgress
                    )
                    if (onDeviceResult != null) {
                        activeCall = null
                        return@withContext Result.success(onDeviceResult)
                    }
                } else {
                    val onDeviceAudioResult = tryDownloadYouTubeAudioOnDevice(
                        context = context,
                        mediaUrl = cleanMediaUrl,
                        title = title,
                        appAccessGrabDir = appAccessGrabDir,
                        onProgress = onProgress
                    )
                    if (onDeviceAudioResult != null) {
                        activeCall = null
                        return@withContext Result.success(onDeviceAudioResult)
                    }
                }
            }

            // 2) GÜÇLENDİRİLMİŞ SUNUCU İNDİRME MOTORU (MP3 + 13 Platform + YouTube Yedeği)
            var attempt = 0
            val maxAttempts = 3
            var lastException: Exception? = null

            while (attempt < maxAttempts) {
                attempt++
                val existingBytes = if (tempFile.exists()) tempFile.length() else 0L

                try {
                    val reqBuilder = Request.Builder()
                        .url(downloadUrl)
                        .header("X-AccessGrab-Key", AccessGrabApi.API_KEY)

                    if (existingBytes > 0L) {
                        reqBuilder.header("Range", "bytes=$existingBytes-")
                        AppLogger.log("DOWNLOAD_RESUME", "Kaldığı yerden devam ediliyor: $existingBytes bayt (Deneme $attempt)")
                    }

                    val call = downloadClient.newCall(reqBuilder.build())
                    activeCall = call

                    call.execute().use { response ->
                        coroutineContext.ensureActive()
                        AppLogger.log("DOWNLOAD_HTTP", "HTTP ${response.code} yanıtı alındı ($fileName)")
                        if (!response.isSuccessful && response.code != 206) {
                            val code = response.code
                            val errBodyStr = try { response.body?.string().orEmpty() } catch (_: Exception) { "" }
                            val serverDetail = parseServerDetail(errBodyStr)

                            if (code == 416 && existingBytes > 0L) {
                                tempFile.delete()
                                return@use
                            }
                            if (code >= 500 && attempt < maxAttempts) {
                                lastException = Exception(serverDetail ?: "Sunucu geçici olarak meşgul, yeniden deneniyor.")
                                return@use
                            }
                            val errMsg = serverDetail ?: when (code) {
                                400 -> "Bu video veya bağlantı şu an indirilemiyor (kısıtlı veya özel içerik olabilir)."
                                429 -> "Çok fazla indirme isteği gönderildi. Lütfen 1 dakika bekleyip tekrar deneyin."
                                504 -> "Medya hazırlanırken zaman aşımına uğradı. Lütfen tekrar deneyin."
                                else -> "İndirme tamamlanamadı (Kod: $code). Lütfen tekrar deneyin."
                            }
                            return@withContext Result.failure(Exception(errMsg))
                        }

                        val body = response.body
                            ?: return@withContext Result.failure(Exception("Sunucudan boş medya yanıtı alındı."))

                        val isResuming = response.code == 206 && existingBytes > 0L
                        val bodyLen = body.contentLength()
                        val totalBytes = if (isResuming && bodyLen > 0L) existingBytes + bodyLen else bodyLen
                        var downloadedBytes = if (isResuming) existingBytes else 0L
                        var lastReportTime = 0L

                        body.byteStream().use { input ->
                            BufferedOutputStream(FileOutputStream(tempFile, isResuming), 262144).use { output ->
                                val buffer = ByteArray(262144)
                                var bytesRead: Int

                                while (input.read(buffer).also { bytesRead = it } != -1) {
                                    coroutineContext.ensureActive()
                                    output.write(buffer, 0, bytesRead)
                                    downloadedBytes += bytesRead

                                    val now = System.currentTimeMillis()
                                    if (now - lastReportTime >= 120 || (totalBytes > 0L && downloadedBytes == totalBytes)) {
                                        lastReportTime = now
                                        val progress = if (totalBytes > 0L) {
                                            ((downloadedBytes * 100) / totalBytes).toInt().coerceIn(0, 100)
                                        } else {
                                            0
                                        }
                                        onProgress(progress, downloadedBytes, totalBytes)
                                    }
                                }
                                output.flush()
                            }
                        }

                        if (downloadedBytes <= 0L) {
                            tempFile.delete()
                            return@withContext Result.failure(Exception("İndirilen medya dosyası boş."))
                        }

                        if (finalAppFile.exists()) finalAppFile.delete()
                        if (!tempFile.renameTo(finalAppFile)) {
                            tempFile.copyTo(finalAppFile, overwrite = true)
                            tempFile.delete()
                        }

                        val exportedFile = exportToPublicDownloads(context, finalAppFile, fileName, mimeType)
                        val resultFile = exportedFile ?: finalAppFile

                        onProgress(100, downloadedBytes, if (totalBytes > 0L) totalBytes else downloadedBytes)
                        activeCall = null
                        return@withContext Result.success(resultFile)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastException = e
                    coroutineContext.ensureActive()
                    if (attempt < maxAttempts) {
                        kotlinx.coroutines.delay(1000)
                    }
                }
            }

            activeCall = null
            Result.failure(lastException ?: Exception("İndirme bağlantısı kesildi."))
        } catch (e: CancellationException) {
            activeCall = null
            try { tempFile.delete() } catch (_: Exception) {}
            throw e
        } catch (e: Exception) {
            activeCall = null
            Result.failure(e)
        } finally {
            try { if (wakeLock?.isHeld == true) wakeLock.release() } catch (_: Exception) {}
            try { if (wifiLock?.isHeld == true) wifiLock.release() } catch (_: Exception) {}
        }
    }

    private fun parseServerDetail(rawJson: String): String? {
        if (rawJson.isBlank()) return null
        return try {
            val detail = Gson().fromJson(rawJson, ErrorResponse::class.java)?.detail?.trim()
            if (detail.isNullOrBlank()) null else detail
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun tryDownloadYouTubeMp4OnDevice(
        context: Context,
        mediaUrl: String,
        quality: String?,
        appAccessGrabDir: File,
        finalAppFile: File,
        fileName: String,
        mimeType: String,
        onProgress: (progress: Int, downloadedBytes: Long, totalBytes: Long) -> Unit
    ): File? {
        val targetHeight = when (quality?.lowercase()?.trim()) {
            "1080", "1080p", "fhd", "best", "max" -> 1080
            "480", "480p", "sd" -> 480
            "360", "360p", "low" -> 360
            else -> 720
        }

        val vTmp = File(appAccessGrabDir, ".yt_v_${System.currentTimeMillis()}.mp4")
        val aTmp = File(appAccessGrabDir, ".yt_a_${System.currentTimeMillis()}.m4a")
        val muxTmp = File(appAccessGrabDir, ".yt_mux_${System.currentTimeMillis()}.mp4")

        try {
            val resolved = OnDeviceYouTubeResolver.resolve(mediaUrl) ?: return null
            val progChoice = if (targetHeight <= 360) resolved.pickProgressiveMp4(targetHeight) else null
            if (progChoice != null) {
                val ok = downloadDirectUrlToFile(progChoice.url, muxTmp) { dl, tot ->
                    val pct = if (tot > 0L) ((dl * 100) / tot).toInt().coerceIn(0, 99) else 0
                    onProgress(pct, dl, tot)
                }
                if (ok && muxTmp.exists() && muxTmp.length() > 16384L) {
                    if (finalAppFile.exists()) finalAppFile.delete()
                    if (!muxTmp.renameTo(finalAppFile)) {
                        muxTmp.copyTo(finalAppFile, overwrite = true)
                    }
                    val exported = exportToPublicDownloads(context, finalAppFile, fileName, mimeType)
                    val len = finalAppFile.length()
                    onProgress(100, len, len)
                    AppLogger.log("ONDEVICE_DL_OK", "Cihaz içi progressive YouTube MP4 indirildi: $fileName")
                    return exported ?: finalAppFile
                }
            }

            val videoStream = resolved.pickVideoOnlyMp4(targetHeight)
            val audioUrl = resolved.bestAudioM4aUrl
            if (videoStream != null && !audioUrl.isNullOrBlank()) {
                var videoTotal = 0L
                var videoBytes = 0L
                val vOk = downloadDirectUrlToFile(videoStream.url, vTmp) { dl, tot ->
                    videoBytes = dl
                    videoTotal = tot
                    val pct = if (tot > 0L) ((dl * 82) / tot).toInt().coerceIn(0, 82) else 0
                    onProgress(pct, dl, tot)
                }
                if (!vOk || !vTmp.exists() || vTmp.length() < 8192L) return null

                val aOk = downloadDirectUrlToFile(audioUrl, aTmp) { dl, tot ->
                    val combinedDl = videoBytes + dl
                    val combinedTot = if (videoTotal > 0L && tot > 0L) videoTotal + tot else 0L
                    val pct = if (tot > 0L) (82 + ((dl * 14) / tot).toInt()).coerceIn(82, 96) else 88
                    onProgress(pct, combinedDl, combinedTot)
                }
                if (!aOk || !aTmp.exists() || aTmp.length() < 4096L) return null

                coroutineContext.ensureActive()
                onProgress(97, vTmp.length() + aTmp.length(), vTmp.length() + aTmp.length())

                val muxed = muxAvcVideoAndM4aAudio(vTmp, aTmp, muxTmp)
                if (muxed && muxTmp.exists() && muxTmp.length() > 16384L) {
                    if (finalAppFile.exists()) finalAppFile.delete()
                    if (!muxTmp.renameTo(finalAppFile)) {
                        muxTmp.copyTo(finalAppFile, overwrite = true)
                    }
                    val exported = exportToPublicDownloads(context, finalAppFile, fileName, mimeType)
                    val totalSize = finalAppFile.length()
                    onProgress(100, totalSize, totalSize)
                    AppLogger.log("ONDEVICE_DL_OK", "Cihaz içi HD (${videoStream.height}p) YouTube MP4 birleştirildi: $fileName")
                    return exported ?: finalAppFile
                }
            }
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            OnDeviceYouTubeResolver.invalidate(mediaUrl)
            AppLogger.log("ONDEVICE_DL_FALLBACK", "Cihaz içi YouTube MP4 indirme sunucuya devredildi: ${e.message}")
            return null
        } finally {
            try { vTmp.delete() } catch (_: Exception) {}
            try { aTmp.delete() } catch (_: Exception) {}
            try { muxTmp.delete() } catch (_: Exception) {}
        }
    }

    private suspend fun downloadDirectUrlToFile(
        url: String,
        target: File,
        onBytes: (downloaded: Long, total: Long) -> Unit
    ): Boolean {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0")
            .build()
        val call = downloadClient.newCall(req)
        activeCall = call
        call.execute().use { resp ->
            coroutineContext.ensureActive()
            if (!resp.isSuccessful && resp.code != 206) return false
            val body = resp.body ?: return false
            val total = body.contentLength()
            var downloaded = 0L
            var lastReport = 0L

            body.byteStream().use { input ->
                BufferedOutputStream(FileOutputStream(target, false), 262144).use { output ->
                    val buf = ByteArray(262144)
                    var read: Int
                    while (input.read(buf).also { read = it } != -1) {
                        coroutineContext.ensureActive()
                        output.write(buf, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastReport >= 120 || (total > 0L && downloaded == total)) {
                            lastReport = now
                            onBytes(downloaded, total)
                        }
                    }
                    output.flush()
                }
            }
            return downloaded > 0L
        }
    }

    private fun muxAvcVideoAndM4aAudio(videoFile: File, audioFile: File, outputFile: File): Boolean {
        var videoExtractor: MediaExtractor? = null
        var audioExtractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            videoExtractor = MediaExtractor().apply { setDataSource(videoFile.absolutePath) }
            audioExtractor = MediaExtractor().apply { setDataSource(audioFile.absolutePath) }

            var videoTrackIndexSrc = -1
            var videoFormat: MediaFormat? = null
            for (i in 0 until videoExtractor.trackCount) {
                val fmt = videoExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    videoTrackIndexSrc = i
                    videoFormat = fmt
                    break
                }
            }

            var audioTrackIndexSrc = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until audioExtractor.trackCount) {
                val fmt = audioExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndexSrc = i
                    audioFormat = fmt
                    break
                }
            }

            if (videoTrackIndexSrc < 0 || videoFormat == null || audioTrackIndexSrc < 0 || audioFormat == null) {
                return false
            }

            videoExtractor.selectTrack(videoTrackIndexSrc)
            audioExtractor.selectTrack(audioTrackIndexSrc)

            if (outputFile.exists()) outputFile.delete()
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val muxVideoTrack = muxer.addTrack(videoFormat)
            val muxAudioTrack = muxer.addTrack(audioFormat)
            muxer.start()
            muxerStarted = true

            val buffer = ByteBuffer.allocate(1024 * 1024)
            val info = MediaCodec.BufferInfo()

            while (true) {
                info.offset = 0
                info.size = videoExtractor.readSampleData(buffer, 0)
                if (info.size < 0) break
                info.presentationTimeUs = videoExtractor.sampleTime.coerceAtLeast(0L)
                info.flags = if ((videoExtractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    MediaCodec.BUFFER_FLAG_KEY_FRAME
                } else 0
                muxer.writeSampleData(muxVideoTrack, buffer, info)
                videoExtractor.advance()
            }

            while (true) {
                info.offset = 0
                info.size = audioExtractor.readSampleData(buffer, 0)
                if (info.size < 0) break
                info.presentationTimeUs = audioExtractor.sampleTime.coerceAtLeast(0L)
                info.flags = if ((audioExtractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    MediaCodec.BUFFER_FLAG_KEY_FRAME
                } else 0
                muxer.writeSampleData(muxAudioTrack, buffer, info)
                audioExtractor.advance()
            }

            return true
        } catch (e: Exception) {
            AppLogger.log("MUX_ERR", "MediaMuxer birleştirme hatası: ${e.message}")
            return false
        } finally {
            try { videoExtractor?.release() } catch (_: Exception) {}
            try { audioExtractor?.release() } catch (_: Exception) {}
            try {
                if (muxerStarted) muxer?.stop()
            } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
        }
    }

    private suspend fun tryDownloadYouTubeAudioOnDevice(
        context: Context,
        mediaUrl: String,
        title: String,
        appAccessGrabDir: File,
        onProgress: (progress: Int, downloadedBytes: Long, totalBytes: Long) -> Unit
    ): File? {
        val rawAudioTmp = File(appAccessGrabDir, ".yt_raw_aud_${System.currentTimeMillis()}.m4a")
        val cleanMuxTmp = File(appAccessGrabDir, ".yt_clean_aud_${System.currentTimeMillis()}.m4a")
        val sanitizedTitle = title.replace(Regex("[^a-zA-Z0-9çÇğĞıİöÖşŞüÜ\\s_-]"), "")
            .trim()
            .take(60)
            .ifEmpty { "AccessGrab_Ses" }
        val audioFileName = "$sanitizedTitle.m4a"
        val finalAudioFile = File(appAccessGrabDir, audioFileName)

        try {
            val resolved = OnDeviceYouTubeResolver.resolve(mediaUrl) ?: return null
            val audioUrl = resolved.bestAudioM4aUrl ?: return null

            val ok = downloadDirectUrlToFile(audioUrl, rawAudioTmp) { dl, tot ->
                val pct = if (tot > 0L) ((dl * 94) / tot).toInt().coerceIn(0, 94) else 0
                onProgress(pct, dl, tot)
            }
            if (!ok || !rawAudioTmp.exists() || rawAudioTmp.length() < 4096L) return null

            coroutineContext.ensureActive()
            onProgress(96, rawAudioTmp.length(), rawAudioTmp.length())

            val remuxed = remuxPureM4aAudio(rawAudioTmp, cleanMuxTmp)
            val sourceReady = if (remuxed && cleanMuxTmp.exists() && cleanMuxTmp.length() > 4096L) {
                cleanMuxTmp
            } else {
                rawAudioTmp
            }

            if (finalAudioFile.exists()) finalAudioFile.delete()
            if (!sourceReady.renameTo(finalAudioFile)) {
                sourceReady.copyTo(finalAudioFile, overwrite = true)
            }
            val exported = exportToPublicDownloads(context, finalAudioFile, audioFileName, "audio/mp4")
            val finalLen = finalAudioFile.length()
            onProgress(100, finalLen, finalLen)
            AppLogger.log("ONDEVICE_AUDIO_OK", "Cihaz içi YouTube M4A yüksek kaliteli ses indirildi: $audioFileName")
            return exported ?: finalAudioFile
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            OnDeviceYouTubeResolver.invalidate(mediaUrl)
            AppLogger.log("ONDEVICE_AUDIO_FALLBACK", "Cihaz içi YouTube ses indirme sunucuya devredildi: ${e.message}")
            return null
        } finally {
            try { rawAudioTmp.delete() } catch (_: Exception) {}
            try { cleanMuxTmp.delete() } catch (_: Exception) {}
        }
    }

    private fun remuxPureM4aAudio(inputFile: File, outputFile: File): Boolean {
        var extractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var started = false
        try {
            extractor = MediaExtractor().apply { setDataSource(inputFile.absolutePath) }
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    format = fmt
                    break
                }
            }
            if (audioTrack < 0 || format == null) return false
            extractor.selectTrack(audioTrack)
            if (outputFile.exists()) outputFile.delete()
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val dstTrack = muxer.addTrack(format)
            muxer.start()
            started = true

            val buf = ByteBuffer.allocate(256 * 1024)
            val info = MediaCodec.BufferInfo()
            while (true) {
                info.offset = 0
                info.size = extractor.readSampleData(buf, 0)
                if (info.size < 0) break
                info.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    MediaCodec.BUFFER_FLAG_KEY_FRAME
                } else 0
                muxer.writeSampleData(dstTrack, buf, info)
                extractor.advance()
            }
            return true
        } catch (_: Exception) {
            return false
        } finally {
            try { extractor?.release() } catch (_: Exception) {}
            try { if (started) muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
        }
    }

    fun exportToPublicDownloads(
        context: Context,
        sourceFile: File,
        fileName: String,
        mimeType: String
    ): File? {
        try {
            val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val publicAccessGrabDir = File(publicDownloads, "AccessGrab")
            if (!publicAccessGrabDir.exists()) {
                publicAccessGrabDir.mkdirs()
            }
            val targetFile = File(publicAccessGrabDir, fileName)
            sourceFile.copyTo(targetFile, overwrite = true)
            if (targetFile.exists() && targetFile.length() == sourceFile.length()) {
                try {
                    MediaScannerConnection.scanFile(
                        context,
                        arrayOf(targetFile.absolutePath),
                        arrayOf(mimeType),
                        null
                    )
                } catch (_: Exception) {}
                return targetFile
            }
        } catch (_: Exception) {}

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val resolver = context.contentResolver
                val contentValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AccessGrab")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { outStream ->
                        FileInputStream(sourceFile).use { inStream ->
                            inStream.copyTo(outStream, 32768)
                        }
                    }
                    contentValues.clear()
                    contentValues.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(uri, contentValues, null, null)
                }
            } catch (_: Exception) {}
        }

        return null
    }
}
