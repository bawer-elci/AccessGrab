package com.baverelci.accessgrab.audio

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

object MusicRecognizerHelper {

    @Volatile
    private var activeRecorder: MediaRecorder? = null

    @Volatile
    private var activeOutputFile: File? = null

    /**
     * Mikrofondan 5.5 saniyelik net ortam müziği kaydedip Base64 M4A verisi olarak döndürür.
     * TalkBack sesinin kayda girmemesi için kısa bir başlangıç beklemesi uygular.
     */
    suspend fun recordAmbientSampleBase64(
        context: Context,
        durationSeconds: Int = 6,
        onTickSecond: ((remainingSeconds: Int) -> Unit)? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val tempFile = File(context.cacheDir, "music_assist_${System.currentTimeMillis()}.m4a")
        activeOutputFile = tempFile
        var recorder: MediaRecorder? = null

        try {
            if (tempFile.exists()) tempFile.delete()

            recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context.applicationContext)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            activeRecorder = recorder

            recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            recorder.setAudioSamplingRate(44100)
            recorder.setAudioEncodingBitRate(96000)
            recorder.setAudioChannels(1)
            recorder.setOutputFile(tempFile.absolutePath)

            recorder.prepare()
            recorder.start()

            for (remaining in durationSeconds downTo 1) {
                coroutineContext.ensureActive()
                withContext(Dispatchers.Main) {
                    onTickSecond?.invoke(remaining)
                }
                delay(1000L)
            }

            stopAndReleaseRecorder(recorder)
            activeRecorder = null

            if (!tempFile.exists() || tempFile.length() < 1024L) {
                return@withContext Result.failure(Exception("Mikrofondan yeterli ses alınamadı. Lütfen mikrofon iznini ve müziğin sesini kontrol edin."))
            }

            val bytes = tempFile.readBytes()
            val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
            Result.success(encoded)
        } catch (ce: CancellationException) {
            stopAndReleaseRecorder(recorder)
            activeRecorder = null
            throw ce
        } catch (e: Exception) {
            stopAndReleaseRecorder(recorder)
            activeRecorder = null
            Result.failure(Exception("Mikrofon başlatılamadı: ${e.localizedMessage ?: "Bilinmeyen hata"}"))
        } finally {
            try {
                if (tempFile.exists()) tempFile.delete()
            } catch (_: Exception) {}
            activeOutputFile = null
        }
    }

    fun cancelActiveRecording() {
        val rec = activeRecorder
        activeRecorder = null
        stopAndReleaseRecorder(rec)
        try {
            activeOutputFile?.let { if (it.exists()) it.delete() }
        } catch (_: Exception) {}
        activeOutputFile = null
    }

    private fun stopAndReleaseRecorder(recorder: MediaRecorder?) {
        if (recorder == null) return
        try {
            recorder.stop()
        } catch (_: Exception) {}
        try {
            recorder.release()
        } catch (_: Exception) {}
    }
}
