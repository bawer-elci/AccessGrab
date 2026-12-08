package com.baverelci.accessgrab.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer

sealed class PendingToneAction {
    data class SetTone(val file: File, val toneType: Int) : PendingToneAction()
    data class Trim30SecRingtone(
        val sourceFile: File,
        val startMs: Int,
        val totalDurationMs: Int
    ) : PendingToneAction()
}

object RingtoneHelper {

    @Volatile
    private var pendingAction: PendingToneAction? = null

    fun canWriteSettings(context: Context): Boolean {
        return Settings.System.canWrite(context)
    }

    fun requestWriteSettingsPermission(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {}
    }

    /**
     * Kullanıcı 'Sistem ayarlarını değiştir' iznini açıp Geri döndüğünde (MainActivity.onResume)
     * bekleyen zil/alarm/bildirim sesi işlemini hiçbir ek dokunuşa gerek kalmadan otomatik tamamlar!
     */
    fun consumePendingActionIfPermitted(context: Context, prefs: PreferencesManager): Result<String>? {
        val action = pendingAction ?: return null
        if (!canWriteSettings(context)) return null
        pendingAction = null
        return when (action) {
            is PendingToneAction.SetTone -> setSystemTone(context, action.file, action.toneType, prefs)
            is PendingToneAction.Trim30SecRingtone -> trim30SecAndSetRingtone(
                context = context,
                sourceFile = action.sourceFile,
                startMs = action.startMs,
                totalDurationMs = action.totalDurationMs,
                prefs = prefs
            )
        }
    }

    fun setAsRingtone(context: Context, file: File, prefs: PreferencesManager): Result<String> {
        return setSystemTone(context, file, RingtoneManager.TYPE_RINGTONE, prefs)
    }

    fun setAsAlarm(context: Context, file: File, prefs: PreferencesManager): Result<String> {
        return setSystemTone(context, file, RingtoneManager.TYPE_ALARM, prefs)
    }

    fun setAsNotificationSound(context: Context, file: File, prefs: PreferencesManager): Result<String> {
        return setSystemTone(context, file, RingtoneManager.TYPE_NOTIFICATION, prefs)
    }

    private fun setSystemTone(
        context: Context,
        file: File,
        toneType: Int,
        prefs: PreferencesManager
    ): Result<String> {
        val label = when (toneType) {
            RingtoneManager.TYPE_ALARM -> "alarm sesi"
            RingtoneManager.TYPE_NOTIFICATION -> "bildirim sesi"
            else -> "telefon zil sesi"
        }

        return try {
            if (!file.exists() || file.length() <= 0L) {
                return Result.failure(Exception("Ses dosyası bulunamadı."))
            }

            if (!canWriteSettings(context)) {
                pendingAction = PendingToneAction.SetTone(file, toneType)
                requestWriteSettingsPermission(context)
                return Result.failure(
                    Exception("${label.replaceFirstChar { it.uppercase() }} yapmak için açılan ekranda 'Sistem ayarlarını değiştirmeye izin ver' anahtarını açıp Geri tuşuna basın; döndüğünüzde otomatik ayarlanacaktır.")
                )
            }

            // Mevcut sistem sesini yedekle
            when (toneType) {
                RingtoneManager.TYPE_RINGTONE -> {
                    if (prefs.activeRingtonePath.value == null) {
                        try {
                            RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE)?.let {
                                prefs.setPreviousRingtoneUri(it.toString())
                            }
                        } catch (_: Exception) {}
                    }
                }
                RingtoneManager.TYPE_ALARM -> {
                    if (prefs.activeAlarmPath.value == null) {
                        try {
                            RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM)?.let {
                                prefs.setPreviousAlarmUri(it.toString())
                            }
                        } catch (_: Exception) {}
                    }
                }
                RingtoneManager.TYPE_NOTIFICATION -> {
                    if (prefs.activeNotificationSoundPath.value == null) {
                        try {
                            RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_NOTIFICATION)?.let {
                                prefs.setPreviousNotificationSoundUri(it.toString())
                            }
                        } catch (_: Exception) {}
                    }
                }
            }

            // ÖNEMLİ UYUMLULUK: Samsung (OneUI), Xiaomi/Redmi (HyperOS/MIUI), Oppo ve Android 11-16 cihazlar
            // içinde video kanalı bulunan .mp4 dosyalarını zil sesi deposuna reddeder veya sessiz çalar!
            // Eğer kaynak dosya .mp4 ise görüntüyü ayıklayıp saf ses (.m4a) dosyasına dönüştürürüz.
            val cleanTitle = MediaFileManager.cleanDisplayName(file.nameWithoutExtension)
            val rawExt = file.extension.lowercase()
            var tempExtractedAudio: File? = null
            val effectiveAudioFile: File = if (rawExt == "mp4") {
                val tmpM4a = File(context.cacheDir, "tone_pure_${System.currentTimeMillis()}.m4a")
                if (extractPureAudioSegment(file, tmpM4a, startMs = 0, clipDurationMs = null)) {
                    tempExtractedAudio = tmpM4a
                    tmpM4a
                } else {
                    file
                }
            } else {
                file
            }

            try {
                val effExt = effectiveAudioFile.extension.lowercase()
                val mimeType = if (effExt == "mp3") "audio/mpeg" else "audio/mp4"
                val safeExt = if (effExt == "mp3") "mp3" else "m4a"
                val resolver = context.contentResolver

                val isRing = toneType == RingtoneManager.TYPE_RINGTONE
                val isAlarm = toneType == RingtoneManager.TYPE_ALARM
                val isNotif = toneType == RingtoneManager.TYPE_NOTIFICATION
                val targetFolder = when (toneType) {
                    RingtoneManager.TYPE_ALARM -> Environment.DIRECTORY_ALARMS
                    RingtoneManager.TYPE_NOTIFICATION -> Environment.DIRECTORY_NOTIFICATIONS
                    else -> Environment.DIRECTORY_RINGTONES
                }

                val safeBase = cleanTitle.replace(Regex("[^a-zA-Z0-9çÇğĞıİöÖşŞüÜ\\s_-]"), "").trim().take(40).ifEmpty { "AccessGrab_Tone" }
                val displayFileName = "AccessGrab_${toneType}_${System.currentTimeMillis()}_$safeBase.$safeExt"

                val toneUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, displayFileName)
                        put(MediaStore.MediaColumns.TITLE, cleanTitle)
                        put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                        put(MediaStore.Audio.Media.IS_RINGTONE, isRing)
                        put(MediaStore.Audio.Media.IS_ALARM, isAlarm)
                        put(MediaStore.Audio.Media.IS_NOTIFICATION, isNotif)
                        put(MediaStore.Audio.Media.IS_MUSIC, false)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, targetFolder)
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val inserted = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                    if (inserted != null) {
                        resolver.openOutputStream(inserted)?.use { outStream ->
                            FileInputStream(effectiveAudioFile).use { inStream ->
                                inStream.copyTo(outStream, 65536)
                            }
                        }
                        values.clear()
                        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                        resolver.update(inserted, values, null, null)
                    }
                    inserted
                } else {
                    val publicToneDir = Environment.getExternalStoragePublicDirectory(targetFolder).apply { mkdirs() }
                    val copiedToneFile = File(publicToneDir, displayFileName)
                    val targetDiskFile = try {
                        effectiveAudioFile.copyTo(copiedToneFile, overwrite = true)
                        copiedToneFile
                    } catch (_: Exception) {
                        effectiveAudioFile
                    }
                    @Suppress("DEPRECATION")
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DATA, targetDiskFile.absolutePath)
                        put(MediaStore.MediaColumns.TITLE, cleanTitle)
                        put(MediaStore.MediaColumns.SIZE, targetDiskFile.length())
                        put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                        put(MediaStore.Audio.Media.IS_RINGTONE, isRing)
                        put(MediaStore.Audio.Media.IS_ALARM, isAlarm)
                        put(MediaStore.Audio.Media.IS_NOTIFICATION, isNotif)
                    }
                    @Suppress("DEPRECATION")
                    val contentUri = MediaStore.Audio.Media.getContentUriForPath(targetDiskFile.absolutePath)
                        ?: MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                    @Suppress("DEPRECATION")
                    resolver.delete(contentUri, "${MediaStore.MediaColumns.DATA}=?", arrayOf(targetDiskFile.absolutePath))
                    resolver.insert(contentUri, values)
                }

                if (toneUri == null) {
                    return Result.failure(Exception("Ses dosyası telefonun zil sesi deposuna kaydedilemedi."))
                }

                // Sistem okuyucularına URI okuma izni tanımla (MIUI / HyperOS / OneUI uyumu)
                for (pkg in listOf("com.android.providers.media", "com.android.soundpicker", "com.miui.rom", "com.samsung.android.secsoundpicker")) {
                    try {
                        context.grantUriPermission(pkg, toneUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    } catch (_: Exception) {}
                }

                // 1) Standart Android sistem zil/alarm/bildirim sesi ataması
                RingtoneManager.setActualDefaultRingtoneUri(context, toneType, toneUri)

                // 2) Çift SIM kartlı (SIM 1 + SIM 2) Xiaomi, Redmi, Samsung, Oppo, Realme ve Vivo telefonlar için ek yuva ataması
                if (isRing) {
                    val uriStr = toneUri.toString()
                    for (simKey in listOf("ringtone_2", "ringtone_sim2", "ringtone_sound_slot_1", "ringtone_sound_slot_2")) {
                        try {
                            Settings.System.putString(resolver, simKey, uriStr)
                        } catch (_: Exception) {}
                    }
                } else if (isNotif) {
                    val uriStr = toneUri.toString()
                    for (notifKey in listOf("notification_sound_2", "notification_sim2")) {
                        try {
                            Settings.System.putString(resolver, notifKey, uriStr)
                        } catch (_: Exception) {}
                    }
                }

                // orijinal dosya yolunu işaretle ki Kütüphane'de "Aktif Zil Sesi" rozeti görünsün
                when (toneType) {
                    RingtoneManager.TYPE_RINGTONE -> prefs.setActiveRingtonePath(file.absolutePath)
                    RingtoneManager.TYPE_ALARM -> prefs.setActiveAlarmPath(file.absolutePath)
                    RingtoneManager.TYPE_NOTIFICATION -> prefs.setActiveNotificationSoundPath(file.absolutePath)
                }

                AppLogger.log("TONE_SET", "$cleanTitle -> $label olarak ayarlandı ($toneUri)")
                Result.success("$cleanTitle $label olarak başarıyla ayarlandı.")
            } finally {
                try { tempExtractedAudio?.delete() } catch (_: Exception) {}
            }
        } catch (e: Exception) {
            AppLogger.log("TONE_ERR", "$label ayarlanamadı", e)
            Result.failure(Exception("Ayarlanamadı: ${e.localizedMessage ?: "Bilinmeyen hata"}"))
        }
    }

    fun removeCustomRingtone(context: Context, prefs: PreferencesManager): Result<String> {
        return removeSystemTone(context, RingtoneManager.TYPE_RINGTONE, prefs)
    }

    fun removeCustomAlarm(context: Context, prefs: PreferencesManager): Result<String> {
        return removeSystemTone(context, RingtoneManager.TYPE_ALARM, prefs)
    }

    fun removeCustomNotificationSound(context: Context, prefs: PreferencesManager): Result<String> {
        return removeSystemTone(context, RingtoneManager.TYPE_NOTIFICATION, prefs)
    }

    private fun removeSystemTone(
        context: Context,
        toneType: Int,
        prefs: PreferencesManager
    ): Result<String> {
        val label = when (toneType) {
            RingtoneManager.TYPE_ALARM -> "alarm sesi"
            RingtoneManager.TYPE_NOTIFICATION -> "bildirim sesi"
            else -> "zil sesi"
        }

        return try {
            if (!canWriteSettings(context)) {
                requestWriteSettingsPermission(context)
                return Result.failure(
                    Exception("Sesi sıfırlamak için lütfen açılan ekranda 'Sistem ayarlarını değiştirmeye izin ver' seçeneğini açıp geri gelin.")
                )
            }

            val prevUriStr = when (toneType) {
                RingtoneManager.TYPE_ALARM -> prefs.getPreviousAlarmUri()
                RingtoneManager.TYPE_NOTIFICATION -> prefs.getPreviousNotificationSoundUri()
                else -> prefs.getPreviousRingtoneUri()
            }
            val defaultFallback = when (toneType) {
                RingtoneManager.TYPE_ALARM -> Settings.System.DEFAULT_ALARM_ALERT_URI
                RingtoneManager.TYPE_NOTIFICATION -> Settings.System.DEFAULT_NOTIFICATION_URI
                else -> Settings.System.DEFAULT_RINGTONE_URI
            }
            val restoreUri = if (!prevUriStr.isNullOrBlank()) Uri.parse(prevUriStr) else defaultFallback

            RingtoneManager.setActualDefaultRingtoneUri(context, toneType, restoreUri)
            if (toneType == RingtoneManager.TYPE_RINGTONE) {
                for (simKey in listOf("ringtone_2", "ringtone_sim2", "ringtone_sound_slot_1", "ringtone_sound_slot_2")) {
                    try {
                        Settings.System.putString(context.contentResolver, simKey, restoreUri.toString())
                    } catch (_: Exception) {}
                }
            }

            when (toneType) {
                RingtoneManager.TYPE_RINGTONE -> prefs.setActiveRingtonePath(null)
                RingtoneManager.TYPE_ALARM -> prefs.setActiveAlarmPath(null)
                RingtoneManager.TYPE_NOTIFICATION -> prefs.setActiveNotificationSoundPath(null)
            }

            Result.success("Özel $label kaldırıldı ve önceki varsayılan sese dönüldü.")
        } catch (e: Exception) {
            Result.failure(Exception("Kaldırılamadı: ${e.localizedMessage ?: "Bilinmeyen hata"}"))
        }
    }

    /**
     * Şarkının veya videonun oynatıcıdaki mevcut saniyesinden (startMs) itibaren
     * 30 saniyelik nakarat/bölümünü saf ses olarak keser, Kütüphane'ye kaydeder ve doğrudan Zil Sesi yapar.
     */
    fun trim30SecAndSetRingtone(
        context: Context,
        sourceFile: File,
        startMs: Int,
        totalDurationMs: Int,
        prefs: PreferencesManager
    ): Result<String> {
        if (!canWriteSettings(context)) {
            pendingAction = PendingToneAction.Trim30SecRingtone(sourceFile, startMs, totalDurationMs)
            requestWriteSettingsPermission(context)
            return Result.failure(
                Exception("Zil sesi kesip ayarlamak için açılan ekranda 'Sistem ayarlarını değiştirmeye izin ver' anahtarını açıp Geri tuşuna basın; döndüğünüzde otomatik kesilip ayarlanacaktır.")
            )
        }

        val cleanName = MediaFileManager.cleanDisplayName(sourceFile.nameWithoutExtension)
            .replace(" (30sn Zil Sesi)", "")
            .take(45)
        val startSec = (startMs / 1000).coerceAtLeast(0)
        val clipDurationMs = 30_000
        val ext = sourceFile.extension.lowercase()
        val outExt = if (ext == "mp3") "mp3" else "m4a"

        val targetDir = MediaFileManager.getAccessGrabDirectory().apply { mkdirs() }
        val fallbackDir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir, "AccessGrab").apply { mkdirs() }

        val outFileName = "${cleanName}_${startSec}sn_ZilSesi.$outExt"
        val outFile = if (targetDir.canWrite()) File(targetDir, outFileName) else File(fallbackDir, outFileName)

        return try {
            val clippedOk = if (ext == "mp3") {
                sliceMp3AlignedToFrameSync(sourceFile, outFile, startMs, clipDurationMs, totalDurationMs)
            } else {
                extractPureAudioSegment(sourceFile, outFile, startMs, clipDurationMs)
            }

            val finalToneFile = if (clippedOk && outFile.exists() && outFile.length() > 1024L) outFile else sourceFile
            val setRes = setAsRingtone(context, finalToneFile, prefs)
            if (setRes.isSuccess) {
                val mins = startSec / 60
                val secs = startSec % 60
                val timeFormatted = String.format("%02d:%02d", mins, secs)
                Result.success("$cleanName ($timeFormatted saniyesinden itibaren 30 saniye) kesilerek telefon zil sesi yapıldı.")
            } else {
                setRes
            }
        } catch (e: Exception) {
            Result.failure(Exception("Bölüm kesilemedi: ${e.localizedMessage}"))
        }
    }

    /**
     * ID3v2 etiketini atlayıp gerçek MPEG ses karesi (Frame Sync: 0xFF 0xE0) sınırından kesim yapar;
     * böylece kesilen MP3 tüm Samsung, Xiaomi ve diğer telefonlarda hatasız çalar.
     */
    private fun sliceMp3AlignedToFrameSync(
        source: File,
        dest: File,
        startMs: Int,
        clipDurationMs: Int,
        totalDurationMs: Int
    ): Boolean {
        return try {
            val totalLen = source.length()
            if (totalLen <= 2048L || totalDurationMs <= 0) return false

            RandomAccessFile(source, "r").use { raf ->
                // ID3v2 başlığını tespit edip ses verisi başlangıcını bul
                var audioDataStart = 0L
                val hdr = ByteArray(10)
                if (raf.read(hdr) == 10 && hdr[0] == 'I'.code.toByte() && hdr[1] == 'D'.code.toByte() && hdr[2] == '3'.code.toByte()) {
                    val tagSize = ((hdr[6].toInt() and 0x7F) shl 21) or
                        ((hdr[7].toInt() and 0x7F) shl 14) or
                        ((hdr[8].toInt() and 0x7F) shl 7) or
                        (hdr[9].toInt() and 0x7F)
                    audioDataStart = (10L + tagSize).coerceAtMost(totalLen / 2)
                }

                val audioLen = (totalLen - audioDataStart).coerceAtLeast(4096L)
                val startRatio = (startMs.toDouble() / totalDurationMs.toDouble()).coerceIn(0.0, 0.95)
                val endRatio = ((startMs + clipDurationMs).toDouble() / totalDurationMs.toDouble()).coerceIn(startRatio + 0.02, 1.0)

                var startByte = audioDataStart + (audioLen * startRatio).toLong()
                val endByte = (audioDataStart + (audioLen * endRatio).toLong()).coerceAtMost(totalLen)

                // Geçerli ilk MP3 Frame Sync (0xFF ve üst 3 bit 111) sınırına hizala
                raf.seek(startByte)
                val probe = ByteArray(4096)
                val probeRead = raf.read(probe)
                if (probeRead > 4) {
                    for (i in 0 until probeRead - 2) {
                        val b0 = probe[i].toInt() and 0xFF
                        val b1 = probe[i + 1].toInt() and 0xFF
                        if (b0 == 0xFF && (b1 and 0xE0) == 0xE0 && (b1 and 0x18) != 0x08 && (b1 and 0x06) != 0x00) {
                            startByte += i
                            break
                        }
                    }
                }

                val bytesToCopy = (endByte - startByte).coerceAtLeast(4096L)
                raf.seek(startByte)
                FileOutputStream(dest).use { out ->
                    val buf = ByteArray(32768)
                    var remaining = bytesToCopy
                    while (remaining > 0) {
                        val toRead = minOf(buf.size.toLong(), remaining).toInt()
                        val read = raf.read(buf, 0, toRead)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        remaining -= read
                    }
                    out.flush()
                }
            }
            dest.exists() && dest.length() > 1024L
        } catch (_: Exception) {
            false
        }
    }

    /**
     * MP4/M4A dosyasından görüntü kanalını tamamen çıkarıp yalnızca saf ses (AAC / M4A) kanalını
     * kayıpsız olarak hedef dosyaya aktarır. clipDurationMs == null ise videonun tamamını sese çevirir (#4).
     */
    fun extractPureAudioSegment(
        source: File,
        dest: File,
        startMs: Int = 0,
        clipDurationMs: Int? = null
    ): Boolean {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            extractor.setDataSource(source.absolutePath)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null

            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = format
                    break
                }
            }

            if (audioTrackIndex < 0 || audioFormat == null) return false
            extractor.selectTrack(audioTrackIndex)

            val startUs = startMs.coerceAtLeast(0).toLong() * 1000L
            val endUs = if (clipDurationMs != null) (startMs + clipDurationMs).toLong() * 1000L else Long.MAX_VALUE
            if (startUs > 0L) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }

            if (dest.exists()) dest.delete()
            muxer = MediaMuxer(dest.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val muxTrack = muxer.addTrack(audioFormat)
            muxer.start()

            val buffer = ByteBuffer.allocate(256 * 1024)
            val bufferInfo = MediaCodec.BufferInfo()
            var wroteAny = false

            while (true) {
                bufferInfo.offset = 0
                bufferInfo.size = extractor.readSampleData(buffer, 0)
                if (bufferInfo.size < 0) break
                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs > endUs) break
                if (sampleTimeUs >= startUs) {
                    bufferInfo.presentationTimeUs = (sampleTimeUs - startUs).coerceAtLeast(0L)
                    bufferInfo.flags = extractor.sampleFlags
                    muxer.writeSampleData(muxTrack, buffer, bufferInfo)
                    wroteAny = true
                }
                extractor.advance()
            }

            if (wroteAny) {
                muxer.stop()
            }
            wroteAny && dest.exists() && dest.length() > 1024L
        } catch (_: Exception) {
            false
        } finally {
            try { muxer?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
        }
    }
}
