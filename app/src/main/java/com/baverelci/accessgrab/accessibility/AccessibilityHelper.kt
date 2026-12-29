package com.baverelci.accessgrab.accessibility

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.View
import androidx.annotation.RawRes
import com.baverelci.accessgrab.R
import com.baverelci.accessgrab.data.PreferencesManager

object AccessibilityHelper {

    private var activeSfxPlayer: MediaPlayer? = null
    @Volatile
    private var lastErrorSfxAtMs: Long = 0L
    @Volatile
    private var lastSearchSfxAtMs: Long = 0L
    @Volatile
    private var lastDownloadSfxAtMs: Long = 0L

    /**
     * TalkBack veya ekran okuyucuya doğrudan yüksek öncelikli sesli duyuru gönderir.
     */
    fun announce(view: View, message: String) {
        view.announceForAccessibility(message)
    }

    /**
     * İşlem başarılı olduğunda hafif ve tatmin edici bir onay titreşimi üretir.
     */
    fun vibrateSuccess(context: Context) {
        try {
            val vibrator = getVibrator(context) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE)
                vibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(120)
            }
        } catch (_: Exception) {}
    }

    /**
     * Hata durumunda iki kısa uyarı titreşimi üretir ve ses efektleri açıksa uyarı sesini tetikler.
     */
    fun vibrateError(context: Context) {
        try {
            val vibrator = getVibrator(context)
            if (vibrator != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val timings = longArrayOf(0, 80, 80, 120)
                    val amplitudes = intArrayOf(0, 200, 0, 200)
                    val effect = VibrationEffect.createWaveform(timings, amplitudes, -1)
                    vibrator.vibrate(effect)
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(longArrayOf(0, 80, 80, 120), -1)
                }
            }
        } catch (_: Exception) {}

        try {
            if (PreferencesManager(context.applicationContext).isCompletionSoundEnabled.value) {
                playErrorAlertSound(context)
            }
        } catch (_: Exception) {}
    }

    /**
     * 1) İndirme Tamamlandı Sesi (MSN New Message):
     */
    fun playDownloadCompleteSound(context: Context) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastDownloadSfxAtMs < 450L) return
        lastDownloadSfxAtMs = now
        playRawSfx(context, R.raw.sfx_download_complete, fallbackTone = ToneGenerator.TONE_PROP_ACK)
    }

    /**
     * Geriye dönük uyumluluk: Context ile indirme sesini çalar.
     */
    fun playCompletionSound(context: Context) {
        playDownloadCompleteSound(context)
    }

    /**
     * 2) Arama Sonucu Geldi Sesi (MSN Video Clip Finished):
     */
    fun playSearchResultSound(context: Context) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastSearchSfxAtMs < 450L) return
        lastSearchSfxAtMs = now
        playRawSfx(context, R.raw.sfx_search_ready, fallbackTone = ToneGenerator.TONE_PROP_BEEP)
    }

    /**
     * 3) Uyarı ve Hata Sesi (Windows XP Print Complete):
     */
    fun playErrorAlertSound(context: Context) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastErrorSfxAtMs < 500L) return
        lastErrorSfxAtMs = now
        playRawSfx(context, R.raw.sfx_error_alert, fallbackTone = ToneGenerator.TONE_PROP_NACK)
    }

    /**
     * 4) Uygulama Bildirim, Duyuru ve Güncelleme Sesi (MSN Nudge):
     */
    fun playCustomNotificationChime(context: Context) {
        vibrateSuccess(context)
        playRawSfx(context, R.raw.sfx_app_notification, fallbackTone = ToneGenerator.TONE_PROP_BEEP2)
    }

    fun playUpdateMelody(context: Context) {
        playCustomNotificationChime(context)
    }

    @Synchronized
    private fun playRawSfx(context: Context, @RawRes rawResId: Int, fallbackTone: Int) {
        try {
            activeSfxPlayer?.let { old ->
                try {
                    if (old.isPlaying) old.stop()
                } catch (_: Exception) {}
                try {
                    old.release()
                } catch (_: Exception) {}
            }
            activeSfxPlayer = null

            val afd = context.applicationContext.resources.openRawResourceFd(rawResId) ?: return
            val mp = MediaPlayer()
            activeSfxPlayer = mp
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            afd.close()
            mp.setOnCompletionListener { player ->
                try { player.release() } catch (_: Exception) {}
                synchronized(this) {
                    if (activeSfxPlayer === player) activeSfxPlayer = null
                }
            }
            mp.setOnErrorListener { player, _, _ ->
                try { player.release() } catch (_: Exception) {}
                synchronized(this) {
                    if (activeSfxPlayer === player) activeSfxPlayer = null
                }
                true
            }
            mp.prepare()
            mp.start()
            return
        } catch (_: Exception) {}

        try {
            val toneGen = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
            toneGen.startTone(fallbackTone, 280)
        } catch (_: Exception) {}
    }

    private fun getVibrator(context: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vibratorManager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }
}
