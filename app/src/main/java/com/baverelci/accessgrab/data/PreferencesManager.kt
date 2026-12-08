package com.baverelci.accessgrab.data

import android.content.Context
import android.content.SharedPreferences
import com.baverelci.accessgrab.network.RadioStationItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class HistoryEntry(
    val title: String,
    val url: String,
    val actionType: String,
    val timestamp: String
)

data class BookmarkEntry(
    val positionMs: Int,
    val formattedTime: String,
    val label: String
)

class PreferencesManager(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("accessgrab_prefs", Context.MODE_PRIVATE)

    private val _isHapticEnabled = MutableStateFlow(prefs.getBoolean(KEY_HAPTIC, true))
    val isHapticEnabled: StateFlow<Boolean> = _isHapticEnabled.asStateFlow()

    private val _isClipboardEnabled = MutableStateFlow(prefs.getBoolean(KEY_CLIPBOARD, true))
    val isClipboardEnabled: StateFlow<Boolean> = _isClipboardEnabled.asStateFlow()

    private val _defaultFormat = MutableStateFlow(prefs.getString(KEY_DEFAULT_FORMAT, "ask") ?: "ask")
    val defaultFormat: StateFlow<String> = _defaultFormat.asStateFlow()

    // Yeni sürüm çıktığında arka planda ve uygulama açılışında otomatik bildirim (Varsayılan: AÇIK)
    private val _isAutoUpdateEnabled = MutableStateFlow(prefs.getBoolean(KEY_AUTO_UPDATE, true))
    val isAutoUpdateEnabled: StateFlow<Boolean> = _isAutoUpdateEnabled.asStateFlow()

    // Telefonu sallayarak oynatıcıyı duraklat/başlat (Varsayılan: Açık)
    private val _isShakeToPlayPauseEnabled = MutableStateFlow(prefs.getBoolean(KEY_SHAKE_PLAY_PAUSE, true))
    val isShakeToPlayPauseEnabled: StateFlow<Boolean> = _isShakeToPlayPauseEnabled.asStateFlow()

    // İndirme tamamlandığında özel onay sesi (Varsayılan: Açık)
    private val _isCompletionSoundEnabled = MutableStateFlow(prefs.getBoolean(KEY_COMPLETION_SOUND, true))
    val isCompletionSoundEnabled: StateFlow<Boolean> = _isCompletionSoundEnabled.asStateFlow()

    // Aktif özel zil sesi, alarm sesi ve bildirim sesi dosya yolları (Varsa)
    private val _activeRingtonePath = MutableStateFlow(prefs.getString(KEY_ACTIVE_RINGTONE_PATH, null))
    val activeRingtonePath: StateFlow<String?> = _activeRingtonePath.asStateFlow()

    private val _activeAlarmPath = MutableStateFlow(prefs.getString(KEY_ACTIVE_ALARM_PATH, null))
    val activeAlarmPath: StateFlow<String?> = _activeAlarmPath.asStateFlow()

    private val _activeNotificationSoundPath = MutableStateFlow(prefs.getString(KEY_ACTIVE_NOTIF_SOUND_PATH, null))
    val activeNotificationSoundPath: StateFlow<String?> = _activeNotificationSoundPath.asStateFlow()

    // Az Görenler İçin Ultra Yüksek Kontrast ve Dev Yazı Modu
    private val _isHighContrastLargeText = MutableStateFlow(prefs.getBoolean(KEY_HIGH_CONTRAST_LARGE, false))
    val isHighContrastLargeText: StateFlow<Boolean> = _isHighContrastLargeText.asStateFlow()

    // Video Bittiğinde 5 Saniyede Sıradaki Videoya Otomatik Geçiş (Varsayılan: Açık)
    private val _isAutoNextEnabled = MutableStateFlow(prefs.getBoolean(KEY_AUTO_NEXT_VIDEO, true))
    val isAutoNextEnabled: StateFlow<Boolean> = _isAutoNextEnabled.asStateFlow()

    // Videoları Varsayılan Olarak HD (720p) Kalitede Aç (Varsayılan: Açık)
    private val _isHdPreviewEnabled = MutableStateFlow(prefs.getBoolean(KEY_HD_PREVIEW, true))
    val isHdPreviewEnabled: StateFlow<Boolean> = _isHdPreviewEnabled.asStateFlow()

    // #6 — Diğer Uygulamalardan 'Paylaş -> AccessGrab' Seçildiğinde Hiç Beklemeden Otomatik İndir ("ask", "mp3", "mp4")
    private val _shareQuickFormat = MutableStateFlow(prefs.getString(KEY_SHARE_QUICK_FORMAT, "ask") ?: "ask")
    val shareQuickFormat: StateFlow<String> = _shareQuickFormat.asStateFlow()

    // #12 — Favori Radyolarım Listesi
    private val _favoriteRadios = MutableStateFlow(loadFavoriteRadios())
    val favoriteRadios: StateFlow<List<RadioStationItem>> = _favoriteRadios.asStateFlow()

    // #71 — İndirme ve İzleme Geçmişim Listesi
    private val _historyItems = MutableStateFlow(loadHistoryFromPrefs())
    val historyItems: StateFlow<List<HistoryEntry>> = _historyItems.asStateFlow()

    private fun loadHistoryFromPrefs(): List<HistoryEntry> {
        val raw = prefs.getString(KEY_WATCH_DOWNLOAD_HISTORY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<HistoryEntry>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val title = obj.optString("title", "")
                val url = obj.optString("url", "")
                if (title.isNotBlank() && url.isNotBlank()) {
                    list.add(
                        HistoryEntry(
                            title = title,
                            url = url,
                            actionType = obj.optString("actionType", "İzlendi"),
                            timestamp = obj.optString("timestamp", "")
                        )
                    )
                }
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addWatchOrDownloadHistory(title: String, url: String, actionType: String) {
        if (title.isBlank() || url.isBlank()) return
        try {
            val dateStr = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date())
            val current = loadHistoryFromPrefs().filterNot { it.url == url && it.title == title }.toMutableList()
            current.add(0, HistoryEntry(title = title, url = url, actionType = actionType, timestamp = dateStr))
            val trimmed = current.take(40)
            val arr = JSONArray()
            for (item in trimmed) {
                val obj = JSONObject().apply {
                    put("title", item.title)
                    put("url", item.url)
                    put("actionType", item.actionType)
                    put("timestamp", item.timestamp)
                }
                arr.put(obj)
            }
            prefs.edit().putString(KEY_WATCH_DOWNLOAD_HISTORY, arr.toString()).apply()
            _historyItems.value = trimmed
        } catch (_: Exception) {}
    }

    fun clearWatchOrDownloadHistory() {
        prefs.edit().remove(KEY_WATCH_DOWNLOAD_HISTORY).apply()
        _historyItems.value = emptyList()
    }

    fun setHapticEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HAPTIC, enabled).apply()
        _isHapticEnabled.value = enabled
    }

    fun setClipboardEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CLIPBOARD, enabled).apply()
        _isClipboardEnabled.value = enabled
    }

    fun setDefaultFormat(format: String) {
        prefs.edit().putString(KEY_DEFAULT_FORMAT, format).apply()
        _defaultFormat.value = format
    }

    fun setAutoUpdateEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_UPDATE, enabled).commit()
        _isAutoUpdateEnabled.value = enabled
    }

    fun hasPromptedBatteryOptimization(): Boolean {
        return prefs.getBoolean(KEY_BATTERY_OPT_PROMPTED, false)
    }

    fun setPromptedBatteryOptimization(prompted: Boolean) {
        prefs.edit().putBoolean(KEY_BATTERY_OPT_PROMPTED, prompted).apply()
    }


    fun setShakeToPlayPauseEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHAKE_PLAY_PAUSE, enabled).apply()
        _isShakeToPlayPauseEnabled.value = enabled
    }

    fun setCompletionSoundEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_COMPLETION_SOUND, enabled).apply()
        _isCompletionSoundEnabled.value = enabled
    }

    fun setHighContrastLargeText(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HIGH_CONTRAST_LARGE, enabled).apply()
        _isHighContrastLargeText.value = enabled
    }

    fun setAutoNextEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_NEXT_VIDEO, enabled).apply()
        _isAutoNextEnabled.value = enabled
    }

    fun setHdPreviewEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HD_PREVIEW, enabled).apply()
        _isHdPreviewEnabled.value = enabled
    }

    fun setShareQuickFormat(format: String) {
        prefs.edit().putString(KEY_SHARE_QUICK_FORMAT, format).apply()
        _shareQuickFormat.value = format
    }

    // #10 — Uzun Kayıtlarda Sesli Yer İmi (Saniye İşaretleme) Yönetimi
    fun getBookmarksForMedia(mediaKey: String): List<BookmarkEntry> {
        val raw = prefs.getString("bm_$mediaKey", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<BookmarkEntry>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    BookmarkEntry(
                        positionMs = obj.optInt("pos", 0),
                        formattedTime = obj.optString("time", "00:00"),
                        label = obj.optString("label", "İşaret")
                    )
                )
            }
            list.sortedBy { it.positionMs }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addBookmarkForMedia(mediaKey: String, positionMs: Int, formattedTime: String): List<BookmarkEntry> {
        val existing = getBookmarksForMedia(mediaKey).filterNot { kotlin.math.abs(it.positionMs - positionMs) < 1500 }.toMutableList()
        val label = "${existing.size + 1}. İşaret ($formattedTime)"
        existing.add(BookmarkEntry(positionMs = positionMs, formattedTime = formattedTime, label = label))
        val sorted = existing.sortedBy { it.positionMs }
        saveBookmarksInternal(mediaKey, sorted)
        return sorted
    }

    fun removeBookmarkForMedia(mediaKey: String, positionMs: Int): List<BookmarkEntry> {
        val updated = getBookmarksForMedia(mediaKey).filterNot { it.positionMs == positionMs }
        saveBookmarksInternal(mediaKey, updated)
        return updated
    }

    private fun saveBookmarksInternal(mediaKey: String, list: List<BookmarkEntry>) {
        try {
            val arr = JSONArray()
            for (b in list) {
                arr.put(
                    JSONObject().apply {
                        put("pos", b.positionMs)
                        put("time", b.formattedTime)
                        put("label", b.label)
                    }
                )
            }
            prefs.edit().putString("bm_$mediaKey", arr.toString()).apply()
        } catch (_: Exception) {}
    }

    // #12 — Favori Radyolarım Kayıt / Silme
    private fun loadFavoriteRadios(): List<RadioStationItem> {
        val raw = prefs.getString(KEY_FAVORITE_RADIOS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<RadioStationItem>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val u = o.optString("stream_url", "")
                val n = o.optString("name", "")
                if (u.isNotBlank() && n.isNotBlank()) {
                    list.add(
                        RadioStationItem(
                            id = o.optString("id", u.hashCode().toString()),
                            name = n,
                            category = o.optString("category", "radio"),
                            genre = o.optString("genre", "Canlı Radyo"),
                            city = o.optString("city", "Türkiye"),
                            streamUrl = u
                        )
                    )
                }
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun toggleFavoriteRadio(station: RadioStationItem): Boolean {
        val current = _favoriteRadios.value.toMutableList()
        val existingIdx = current.indexOfFirst { it.streamUrl == station.streamUrl }
        val added = if (existingIdx >= 0) {
            current.removeAt(existingIdx)
            false
        } else {
            current.add(0, station)
            true
        }
        try {
            val arr = JSONArray()
            for (s in current) {
                arr.put(
                    JSONObject().apply {
                        put("id", s.id)
                        put("name", s.name)
                        put("category", s.category)
                        put("genre", s.genre)
                        put("city", s.city)
                        put("stream_url", s.streamUrl)
                    }
                )
            }
            prefs.edit().putString(KEY_FAVORITE_RADIOS, arr.toString()).apply()
        } catch (_: Exception) {}
        _favoriteRadios.value = current
        return added
    }

    fun getLastDismissedAnnouncementId(): String {
        return prefs.getString(KEY_DISMISSED_ANNOUNCEMENT_ID, "") ?: ""
    }

    fun setLastDismissedAnnouncementId(id: String) {
        prefs.edit().putString(KEY_DISMISSED_ANNOUNCEMENT_ID, id).apply()
    }

    fun getLastNotifiedAnnouncementId(): String {
        return prefs.getString(KEY_NOTIFIED_ANNOUNCEMENT_ID, "") ?: ""
    }

    fun setLastNotifiedAnnouncementId(id: String) {
        prefs.edit().putString(KEY_NOTIFIED_ANNOUNCEMENT_ID, id).commit()
    }

    fun getLastNotifiedVersionCode(): Int {
        return prefs.getInt(KEY_LAST_NOTIFIED_VERSION, 0)
    }

    fun setLastNotifiedVersionCode(versionCode: Int) {
        prefs.edit().putInt(KEY_LAST_NOTIFIED_VERSION, versionCode).commit()
    }

    /**
     * "Kaldığım Yerden Devam Et" için dosya adına göre son oynatma konumunu (ms) kaydeder.
     */
    fun savePlaybackPosition(fileKey: String, positionMs: Int) {
        prefs.edit().putInt("pos_$fileKey", positionMs).apply()
    }

    fun getSavedPlaybackPosition(fileKey: String): Int {
        return prefs.getInt("pos_$fileKey", 0)
    }

    fun clearSavedPlaybackPosition(fileKey: String) {
        prefs.edit().remove("pos_$fileKey").apply()
    }

    /**
     * Zil sesi yap/kaldır durumu ve önceki varsayılan zil sesi yedeği
     */
    fun setActiveRingtonePath(path: String?) {
        if (path == null) {
            prefs.edit().remove(KEY_ACTIVE_RINGTONE_PATH).apply()
        } else {
            prefs.edit().putString(KEY_ACTIVE_RINGTONE_PATH, path).apply()
        }
        _activeRingtonePath.value = path
    }

    fun getPreviousRingtoneUri(): String? {
        return prefs.getString(KEY_PREV_RINGTONE_URI, null)
    }

    fun setPreviousRingtoneUri(uriStr: String?) {
        if (uriStr == null) {
            prefs.edit().remove(KEY_PREV_RINGTONE_URI).apply()
        } else {
            prefs.edit().putString(KEY_PREV_RINGTONE_URI, uriStr).apply()
        }
    }

    fun setActiveAlarmPath(path: String?) {
        if (path == null) {
            prefs.edit().remove(KEY_ACTIVE_ALARM_PATH).apply()
        } else {
            prefs.edit().putString(KEY_ACTIVE_ALARM_PATH, path).apply()
        }
        _activeAlarmPath.value = path
    }

    fun getPreviousAlarmUri(): String? = prefs.getString(KEY_PREV_ALARM_URI, null)

    fun setPreviousAlarmUri(uriStr: String?) {
        if (uriStr == null) prefs.edit().remove(KEY_PREV_ALARM_URI).apply()
        else prefs.edit().putString(KEY_PREV_ALARM_URI, uriStr).apply()
    }

    fun setActiveNotificationSoundPath(path: String?) {
        if (path == null) {
            prefs.edit().remove(KEY_ACTIVE_NOTIF_SOUND_PATH).apply()
        } else {
            prefs.edit().putString(KEY_ACTIVE_NOTIF_SOUND_PATH, path).apply()
        }
        _activeNotificationSoundPath.value = path
    }

    fun getPreviousNotificationSoundUri(): String? = prefs.getString(KEY_PREV_NOTIF_SOUND_URI, null)

    fun setPreviousNotificationSoundUri(uriStr: String?) {
        if (uriStr == null) prefs.edit().remove(KEY_PREV_NOTIF_SOUND_URI).apply()
        else prefs.edit().putString(KEY_PREV_NOTIF_SOUND_URI, uriStr).apply()
    }

    companion object {
        private const val KEY_HAPTIC = "pref_haptic"
        private const val KEY_CLIPBOARD = "pref_clipboard"
        private const val KEY_DEFAULT_FORMAT = "pref_default_format"
        private const val KEY_AUTO_UPDATE = "pref_auto_update_v2"
        private const val KEY_BATTERY_OPT_PROMPTED = "pref_battery_opt_prompted"
        private const val KEY_LAST_NOTIFIED_VERSION = "pref_last_notified_version"
        private const val KEY_SHAKE_PLAY_PAUSE = "pref_shake_play_pause"
        private const val KEY_COMPLETION_SOUND = "pref_completion_sound"
        private const val KEY_ACTIVE_RINGTONE_PATH = "pref_active_ringtone_path"
        private const val KEY_PREV_RINGTONE_URI = "pref_prev_ringtone_uri"
        private const val KEY_ACTIVE_ALARM_PATH = "pref_active_alarm_path"
        private const val KEY_PREV_ALARM_URI = "pref_prev_alarm_uri"
        private const val KEY_ACTIVE_NOTIF_SOUND_PATH = "pref_active_notif_sound_path"
        private const val KEY_PREV_NOTIF_SOUND_URI = "pref_prev_notif_sound_uri"
        private const val KEY_HIGH_CONTRAST_LARGE = "pref_high_contrast_large"
        private const val KEY_DISMISSED_ANNOUNCEMENT_ID = "pref_dismissed_announcement_id"
        private const val KEY_NOTIFIED_ANNOUNCEMENT_ID = "pref_notified_announcement_id"
        private const val KEY_WATCH_DOWNLOAD_HISTORY = "pref_watch_download_history"
        private const val KEY_AUTO_NEXT_VIDEO = "pref_auto_next_video"
        private const val KEY_HD_PREVIEW = "pref_hd_preview"
        private const val KEY_SHARE_QUICK_FORMAT = "pref_share_quick_format"
        private const val KEY_FAVORITE_RADIOS = "pref_favorite_radios"
    }
}
