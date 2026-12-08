package com.baverelci.accessgrab

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.baverelci.accessgrab.accessibility.AccessibilityHelper
import com.baverelci.accessgrab.accessibility.ShakeDetectorHelper
import com.baverelci.accessgrab.data.RingtoneHelper
import com.baverelci.accessgrab.downloader.ApkInstallHelper
import com.baverelci.accessgrab.notification.BackgroundSyncReceiver
import com.baverelci.accessgrab.notification.UpdateNotificationHelper
import com.baverelci.accessgrab.player.InAppPlayerManager
import com.baverelci.accessgrab.ui.screens.MainScreen
import com.baverelci.accessgrab.ui.theme.AccessGrabTheme
import com.baverelci.accessgrab.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private var shakeDetector: ShakeDetectorHelper? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        UpdateNotificationHelper.createNotificationChannels(this)
        BackgroundSyncReceiver.schedulePeriodicSync(this)
        com.baverelci.accessgrab.notification.NotificationSyncService.startServiceSafely(this)
        com.baverelci.accessgrab.notification.NotificationSyncService.scheduleRestartAlarm(this, 20_000L)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
            } else {
                requestBatteryOptimizationExemptionIfNeeded()
            }
        } else {
            requestBatteryOptimizationExemptionIfNeeded()
        }

        shakeDetector = ShakeDetectorHelper(this) {
            if (viewModel.prefs.isShakeToPlayPauseEnabled.value && InAppPlayerManager.state.value.isActive) {
                val nowPlaying = InAppPlayerManager.togglePlayPause()
                if (viewModel.prefs.isHapticEnabled.value) {
                    AccessibilityHelper.vibrateSuccess(this)
                }
                val msg = if (nowPlaying) "Oynatmaya devam ediliyor" else "Oynatma duraklatıldı"
                window?.decorView?.let { AccessibilityHelper.announce(it, msg) }
            }
        }

        handleIntent(intent)

        setContent {
            val highContrast by viewModel.prefs.isHighContrastLargeText.collectAsState()
            AccessGrabTheme(highContrastLargeText = highContrast) {
                MainScreen(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1001) {
            com.baverelci.accessgrab.notification.NotificationSyncService.startServiceSafely(this)
            requestBatteryOptimizationExemptionIfNeeded()
        }
    }

    private fun requestBatteryOptimizationExemptionIfNeeded() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !viewModel.prefs.hasPromptedBatteryOptimization()) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
                if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                    viewModel.prefs.setPromptedBatteryOptimization(true)
                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    startActivity(intent)
                }
            }
        } catch (_: Exception) {}
    }

    override fun onResume() {
        super.onResume()
        shakeDetector?.start()
        com.baverelci.accessgrab.notification.NotificationSyncService.startServiceSafely(this)
        viewModel.checkClipboard(this)
        viewModel.checkAnnouncement()
        viewModel.checkForUpdates(isManual = false)

        // Kullanıcı 'Sistem ayarlarını değiştir' iznini verip geri döndüyse bekleyen Zil/Alarm/Bildirim sesini otomatik tamamla!
        val pendingToneResult = RingtoneHelper.consumePendingActionIfPermitted(this, viewModel.prefs)
        if (pendingToneResult != null) {
            if (pendingToneResult.isSuccess) {
                if (viewModel.prefs.isHapticEnabled.value) AccessibilityHelper.vibrateSuccess(this)
                val msg = pendingToneResult.getOrNull() ?: "Zil sesi başarıyla ayarlandı."
                window?.decorView?.let { AccessibilityHelper.announce(it, msg) }
                viewModel.postGlobalAnnouncement(msg)
            } else {
                if (viewModel.prefs.isHapticEnabled.value) AccessibilityHelper.vibrateError(this)
                val err = pendingToneResult.exceptionOrNull()?.localizedMessage ?: "Zil sesi ayarlanamadı."
                window?.decorView?.let { AccessibilityHelper.announce(it, err) }
                viewModel.postGlobalAnnouncement(err)
            }
        }

        // Kullanıcı ayarlar ekranından paket yükleme izni verip döndüyse güncellemeyi doğrudan kur
        if (viewModel.isWaitingForInstallPermission && ApkInstallHelper.canInstallPackages(this)) {
            viewModel.isWaitingForInstallPermission = false
            val pendingApk = ApkInstallHelper.getDownloadedUpdateFile(this)
            if (pendingApk != null) {
                ApkInstallHelper.installApk(this, pendingApk)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        shakeDetector?.stop()
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val openTab = intent.getIntExtra("OPEN_TAB", -1)
        if (openTab != -1) {
            viewModel.selectTab(openTab)
        }
        if (intent.getBooleanExtra("AUTO_CHECK_UPDATE", false)) {
            intent.removeExtra("AUTO_CHECK_UPDATE")
            viewModel.checkForUpdates(isManual = true)
        }
        when (intent.action) {
            Intent.ACTION_SEND -> {
                if (intent.type?.startsWith("text/") == true) {
                    val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                    intent.action = Intent.ACTION_MAIN
                    viewModel.handleSharedText(sharedText)
                }
            }
            "com.baverelci.accessgrab.SHORTCUT_FIND_SONG" -> {
                intent.action = Intent.ACTION_MAIN
                viewModel.selectTab(0)
                viewModel.requestShortcutAction("FIND_SONG")
            }
            "com.baverelci.accessgrab.SHORTCUT_RADIO" -> {
                intent.action = Intent.ACTION_MAIN
                viewModel.selectTab(0)
                viewModel.requestShortcutAction("OPEN_RADIO")
            }
            "com.baverelci.accessgrab.SHORTCUT_CLIPBOARD" -> {
                intent.action = Intent.ACTION_MAIN
                viewModel.selectTab(0)
                viewModel.requestShortcutAction("PASTE_CLIPBOARD")
            }
            "com.baverelci.accessgrab.SHORTCUT_LIBRARY" -> {
                intent.action = Intent.ACTION_MAIN
                viewModel.selectTab(1)
            }
        }
    }
}
