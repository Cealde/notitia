package com.notitia.app.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.notitia.app.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class FeedSwipeDefault(val label: String) {
    CATEGORY("Categories"),
    GROUPS("WhatsApp Groups")
}

enum class VibrationStyle(val label: String, val description: String) {
    NONE("None", "No vibration"),
    SHORT_TAP("Single Tap", "One quick tap"),
    TIP_TAP("Tip-Tap", "2 quick vibrations"),
    THREE_TAP("3 Tap", "3 quick small taps"),
    CLICK_DRAG("Click Drag", "One click, brief pause, then a drag"),
    LONG_DRAG("Long Drag", "1 long sustained buzz"),
    STRONG_PULSE("Triple Pulse", "Three strong pulses")
}

enum class TimeFormatMode(val label: String) {
    SYSTEM("Phone Default"),
    TWELVE_HOUR("12h (AM/PM)"),
    TWENTY_FOUR_HOUR("24h")
}

enum class AutoClassRingerMode(val label: String) {
    VIBRATE("Vibrate"),
    SILENT("Silent")
}

enum class LiveProgressDisplayMode(val label: String, val description: String) {
    OFF("Off", "No persistent lock screen or live bar notification"),
    LOCK_SCREEN("Lock Screen", "Progress bar on lock screen & notification shade"),
    NOW_BAR("Samsung Now Bar", "Live countdown pill & bar for One UI Now Bar + lock screen"),
    DYNAMIC_ISLAND("Dynamic Island", "Live capsule pill & bar for Dynamic Island / Live Alerts + lock screen")
}

enum class DetectedPhoneBrand(
    val featureLabel: String,
    val featureDescription: String,
    val preferredMode: LiveProgressDisplayMode
) {
    SAMSUNG(
        featureLabel = "Samsung Now Bar",
        featureDescription = "Live countdown pill & bar for Samsung One UI Now Bar + lock screen",
        preferredMode = LiveProgressDisplayMode.NOW_BAR
    ),
    ONEPLUS(
        featureLabel = "OnePlus Live Alerts",
        featureDescription = "Live capsule pill & bar for OxygenOS Live Alerts + lock screen",
        preferredMode = LiveProgressDisplayMode.DYNAMIC_ISLAND
    ),
    OPPO(
        featureLabel = "Oppo Live Alerts",
        featureDescription = "Live capsule pill & bar for ColorOS Live Alerts + lock screen",
        preferredMode = LiveProgressDisplayMode.DYNAMIC_ISLAND
    ),
    REALME(
        featureLabel = "Realme Mini Capsule",
        featureDescription = "Live capsule pill & bar for realme UI Mini Capsule + lock screen",
        preferredMode = LiveProgressDisplayMode.DYNAMIC_ISLAND
    ),
    HONOR(
        featureLabel = "Honor Magic Capsule",
        featureDescription = "Live capsule pill & bar for MagicOS Magic Capsule + lock screen",
        preferredMode = LiveProgressDisplayMode.DYNAMIC_ISLAND
    ),
    XIAOMI(
        featureLabel = "HyperOS Live Island",
        featureDescription = "Live pill & bar for HyperOS / MIUI Dynamic Island + lock screen",
        preferredMode = LiveProgressDisplayMode.DYNAMIC_ISLAND
    ),
    VIVO(
        featureLabel = "Origin Island",
        featureDescription = "Live capsule pill & bar for OriginOS / iQOO Origin Island + lock screen",
        preferredMode = LiveProgressDisplayMode.DYNAMIC_ISLAND
    ),
    HUAWEI(
        featureLabel = "Huawei Live View",
        featureDescription = "Live capsule pill & bar for HarmonyOS Live View + lock screen",
        preferredMode = LiveProgressDisplayMode.DYNAMIC_ISLAND
    ),
    NOTHING(
        featureLabel = "Nothing Live Capsule",
        featureDescription = "Live countdown bar & capsule pill for Nothing OS + lock screen",
        preferredMode = LiveProgressDisplayMode.DYNAMIC_ISLAND
    ),
    GENERIC(
        featureLabel = "Live Capsule / Island",
        featureDescription = "Live countdown capsule pill & lock screen progress bar",
        preferredMode = LiveProgressDisplayMode.DYNAMIC_ISLAND
    );

    companion object {
        fun detectFromDevice(
            manufacturer: String = android.os.Build.MANUFACTURER.orEmpty(),
            brand: String = android.os.Build.BRAND.orEmpty()
        ): DetectedPhoneBrand {
            val token = "${manufacturer.trim()} ${brand.trim()}".lowercase()
            return when {
                token.contains("samsung") -> SAMSUNG
                token.contains("oneplus") -> ONEPLUS
                token.contains("oppo") -> OPPO
                token.contains("realme") -> REALME
                token.contains("honor") -> HONOR
                token.contains("xiaomi") || token.contains("redmi") || token.contains("poco") -> XIAOMI
                token.contains("vivo") || token.contains("iqoo") -> VIVO
                token.contains("huawei") -> HUAWEI
                token.contains("nothing") -> NOTHING
                else -> GENERIC
            }
        }
    }
}

enum class CseBatch(
    val id: String,
    val label: String,
    val className: String,
    val defaultRoom: String,
    val assetFileName: String
) {
    A("A", "Batch A", "S4 CSE A", "S-102", "timetable_s4_cse_a.json"),
    B("B", "Batch B", "S4 CSE B", "S-102", "default_timetable.json"),
    C("C", "Batch C", "S4 CSE C", "S-103", "timetable_s4_cse_c.json"),
    D("D", "Batch D", "S4 CSE D", "S-103", "timetable_s4_cse_d.json");

    companion object {
        fun fromId(id: String?): CseBatch =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: B
    }
}

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "notitia_prefs")

class UserPreferences(context: Context) {
    private val appContext = context.applicationContext

    companion object {
        const val SOUND_DUO_BLIP = "builtin:duo_blip"
        const val SOUND_CLASS_END_DEFAULT = "builtin:class_end_chime"
        const val SOUND_REVECHO_DEFAULT = "builtin:revecho"
        const val SOUND_REVERBERCHO_DEFAULT = "builtin:reverbercho"
        const val SOUND_NONE = "none"
    }

    private object Keys {
        val TIMETABLE_METADATA_JSON = stringPreferencesKey("timetable_metadata_json")
        val TIMETABLE_INITIALIZED = booleanPreferencesKey("timetable_initialized")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val PIXEL_ART_MODE = booleanPreferencesKey("pixel_art_mode")
        val SELECTED_ELECTIVE_ID = stringPreferencesKey("selected_elective_id")
        val REMINDER_LEAD_HOURS = intPreferencesKey("reminder_lead_hours")
        val REMINDER_LEAD_HOURS_FLOAT = floatPreferencesKey("reminder_lead_hours_float")
        val NORMAL_REMINDER_ENABLED = booleanPreferencesKey("normal_reminder_enabled")
        val NORMAL_NOTIFICATION_SOUND_URI = stringPreferencesKey("normal_notification_sound_uri")
        val NORMAL_VIBRATION_STYLE = stringPreferencesKey("normal_vibration_style")
        val EMERGENCY_ALERT_ENABLED = booleanPreferencesKey("emergency_alert_enabled")
        val EMERGENCY_ALERT_HOURS = intPreferencesKey("emergency_alert_hours")
        val EMERGENCY_ALERT_HOURS_FLOAT = floatPreferencesKey("emergency_alert_hours_float")
        val EMERGENCY_VIBRATION_STYLE = stringPreferencesKey("emergency_vibration_style")
        val CLASS_CANCELLED_ALERT_ENABLED = booleanPreferencesKey("class_cancelled_alert_enabled")
        val TIMETABLE_VIBRATION_STYLE = stringPreferencesKey("timetable_vibration_style")
        val SOUND_IN_SILENT_VIBRATE_ENABLED = booleanPreferencesKey("sound_in_silent_vibrate_enabled")
        val NORMAL_SOUND_IN_SILENT_ENABLED = booleanPreferencesKey("normal_sound_in_silent_enabled")
        val EMERGENCY_SOUND_IN_SILENT_ENABLED = booleanPreferencesKey("emergency_sound_in_silent_enabled")
        val TIMETABLE_SOUND_IN_SILENT_ENABLED = booleanPreferencesKey("timetable_sound_in_silent_enabled")
        val FEED_SWIPE_DEFAULT = stringPreferencesKey("feed_swipe_default")
        val TIME_FORMAT_MODE = stringPreferencesKey("time_format_mode")
        val EDGE_HOLD_NAV_LIFT_ENABLED = booleanPreferencesKey("edge_hold_nav_lift_enabled")
        val SELECTED_BATCH = stringPreferencesKey("selected_batch")
        val HAS_CHOSEN_BATCH = booleanPreferencesKey("has_chosen_batch")
        val USER_ROLL_NUMBER = intPreferencesKey("user_roll_number")
        val USER_ROLL_CODE = stringPreferencesKey("user_roll_code")
        val USER_NAME = stringPreferencesKey("user_name")
        val DETECTED_PHONE_BRAND = stringPreferencesKey("detected_phone_brand")
        val MORNING_BRING_REMINDER_ENABLED = booleanPreferencesKey("morning_bring_reminder_enabled")
        val LIVE_PROGRESS_BAR_MODE = stringPreferencesKey("live_progress_bar_mode")
        val TIMETABLE_TODAY_ONLY = booleanPreferencesKey("timetable_today_only")
        val TIMETABLE_WRAP_PERIODS = booleanPreferencesKey("timetable_wrap_periods")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val LAST_UPDATE_CHECK_MILLIS = longPreferencesKey("last_update_check_millis")
        val DISMISSED_UPDATE_TAG = stringPreferencesKey("dismissed_update_tag")
        val CUT_INTERNET_ACCESS = booleanPreferencesKey("cut_internet_access")
        val LAST_SEEN_VERSION_CODE = intPreferencesKey("last_seen_version_code")
        val PENDING_RELEASE_NOTES_VERSION = stringPreferencesKey("pending_release_notes_version")
        val PENDING_RELEASE_NOTES_TAG = stringPreferencesKey("pending_release_notes_tag")
        val PENDING_RELEASE_NOTES_BODY = stringPreferencesKey("pending_release_notes_body")
        val UPDATE_NOTIFICATIONS_ENABLED = booleanPreferencesKey("update_notifications_enabled")
        val LAST_NOTIFIED_UPDATE_TAG = stringPreferencesKey("last_notified_update_tag")
        val AUTO_CLASS_RINGER_ENABLED = booleanPreferencesKey("auto_class_ringer_enabled")
        val AUTO_CLASS_RINGER_MODE = stringPreferencesKey("auto_class_ringer_mode")
        val AUTO_RINGER_APPLIED = booleanPreferencesKey("auto_ringer_applied")
        val CLASS_END_VIBRATION_ENABLED = booleanPreferencesKey("class_end_vibration_enabled")
        val CLASS_END_VIBRATION_STYLE = stringPreferencesKey("class_end_vibration_style")
        val CLASS_END_NOTIFICATION_ENABLED = booleanPreferencesKey("class_end_notification_enabled")
        val CLASS_END_SOUND_URI = stringPreferencesKey("class_end_sound_uri")
        val CLASS_END_SOUND_IN_SILENT_ENABLED = booleanPreferencesKey("class_end_sound_in_silent_enabled")
        val FINAL_CLASS_END_SOUND_ENABLED = booleanPreferencesKey("final_class_end_sound_enabled")
        val FINAL_CLASS_END_SOUND_URI = stringPreferencesKey("final_class_end_sound_uri")
        val LAST_ACTIVE_CLASS_KEY = stringPreferencesKey("last_active_class_key")
        val LAST_CLASS_END_ALERT_KEY = stringPreferencesKey("last_class_end_alert_key")

        fun metadataKeyForBatch(batchId: String) =
            stringPreferencesKey("timetable_metadata_json_${batchId.uppercase()}")
    }

    val selectedBatch: Flow<CseBatch> = appContext.dataStore.data.map { prefs ->
        CseBatch.fromId(prefs[Keys.SELECTED_BATCH])
    }

    val hasChosenBatch: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.HAS_CHOSEN_BATCH] ?: false
    }

    val userRollNumber: Flow<Int?> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.USER_ROLL_NUMBER]?.takeIf { it in 1..99 }
    }

    val userRollCode: Flow<String?> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.USER_ROLL_CODE]?.takeIf { it.isNotBlank() }
    }

    val userName: Flow<String> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.USER_NAME].orEmpty()
    }

    val detectedPhoneBrand: Flow<DetectedPhoneBrand> = appContext.dataStore.data.map { prefs ->
        val raw = prefs[Keys.DETECTED_PHONE_BRAND]
        if (raw.isNullOrBlank()) {
            DetectedPhoneBrand.detectFromDevice()
        } else {
            runCatching { DetectedPhoneBrand.valueOf(raw) }.getOrDefault(DetectedPhoneBrand.GENERIC)
        }
    }

    val morningBringReminderEnabled: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.MORNING_BRING_REMINDER_ENABLED] ?: true
    }

    val liveProgressDisplayMode: Flow<LiveProgressDisplayMode> = appContext.dataStore.data.map { prefs ->
        val raw = prefs[Keys.LIVE_PROGRESS_BAR_MODE]
        runCatching { LiveProgressDisplayMode.valueOf(raw ?: LiveProgressDisplayMode.OFF.name) }
            .getOrDefault(LiveProgressDisplayMode.OFF)
    }

    val timetableTodayOnly: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.TIMETABLE_TODAY_ONLY] ?: false
    }

    val timetableWrapPeriods: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.TIMETABLE_WRAP_PERIODS] ?: false
    }

    val appLockEnabled: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.APP_LOCK_ENABLED] ?: false
    }

    fun timetableMetadataJsonForBatch(batchId: String): Flow<String?> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.metadataKeyForBatch(batchId)]
            ?: if (batchId.equals(CseBatch.B.id, ignoreCase = true)) prefs[Keys.TIMETABLE_METADATA_JSON] else null
    }

    val timetableMetadataJson: Flow<String?> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.TIMETABLE_METADATA_JSON]
    }

    val timetableInitialized: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.TIMETABLE_INITIALIZED] ?: false
    }

    val themeMode: Flow<ThemeMode> = appContext.dataStore.data.map { prefs ->
        ThemeMode.fromStorage(prefs[Keys.THEME_MODE], systemDark = false)
    }

    val pixelArtMode: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.PIXEL_ART_MODE] ?: false
    }

    val selectedElectiveId: Flow<String?> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.SELECTED_ELECTIVE_ID]?.takeIf { it.isNotBlank() }
    }

    val reminderLeadHours: Flow<Float> = appContext.dataStore.data.map { prefs ->
        val raw = prefs[Keys.REMINDER_LEAD_HOURS_FLOAT] ?: prefs[Keys.REMINDER_LEAD_HOURS]?.toFloat() ?: 12f
        raw.coerceIn(0.02f, 168f)
    }

    val normalReminderEnabled: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.NORMAL_REMINDER_ENABLED] ?: true
    }

    val normalNotificationSoundUri: Flow<String> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.NORMAL_NOTIFICATION_SOUND_URI] ?: SOUND_DUO_BLIP
    }

    val normalVibrationStyle: Flow<VibrationStyle> = appContext.dataStore.data.map { prefs ->
        val raw = prefs[Keys.NORMAL_VIBRATION_STYLE]
        runCatching { VibrationStyle.valueOf(raw ?: VibrationStyle.TIP_TAP.name) }
            .getOrDefault(VibrationStyle.TIP_TAP)
    }

    val emergencyAlertEnabled: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.EMERGENCY_ALERT_ENABLED] ?: false
    }

    val emergencyAlertHours: Flow<Float> = appContext.dataStore.data.map { prefs ->
        val raw = prefs[Keys.EMERGENCY_ALERT_HOURS_FLOAT] ?: prefs[Keys.EMERGENCY_ALERT_HOURS]?.toFloat() ?: 1f
        raw.coerceIn(0.02f, 72f)
    }

    val emergencyVibrationStyle: Flow<VibrationStyle> = appContext.dataStore.data.map { prefs ->
        val raw = prefs[Keys.EMERGENCY_VIBRATION_STYLE]
        runCatching { VibrationStyle.valueOf(raw ?: VibrationStyle.STRONG_PULSE.name) }
            .getOrDefault(VibrationStyle.STRONG_PULSE)
    }

    val classCancelledAlertEnabled: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.CLASS_CANCELLED_ALERT_ENABLED] ?: true
    }

    val timetableVibrationStyle: Flow<VibrationStyle> = appContext.dataStore.data.map { prefs ->
        val raw = prefs[Keys.TIMETABLE_VIBRATION_STYLE]
        runCatching { VibrationStyle.valueOf(raw ?: VibrationStyle.TIP_TAP.name) }
            .getOrDefault(VibrationStyle.TIP_TAP)
    }

    val soundInSilentVibrateEnabled: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.SOUND_IN_SILENT_VIBRATE_ENABLED] ?: false
    }

    val normalSoundInSilentEnabled: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.NORMAL_SOUND_IN_SILENT_ENABLED] ?: (prefs[Keys.SOUND_IN_SILENT_VIBRATE_ENABLED] ?: false)
    }

    val emergencySoundInSilentEnabled: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.EMERGENCY_SOUND_IN_SILENT_ENABLED] ?: (prefs[Keys.SOUND_IN_SILENT_VIBRATE_ENABLED] ?: false)
    }

    val timetableSoundInSilentEnabled: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.TIMETABLE_SOUND_IN_SILENT_ENABLED] ?: (prefs[Keys.SOUND_IN_SILENT_VIBRATE_ENABLED] ?: false)
    }

    val feedSwipeDefault: Flow<FeedSwipeDefault> = appContext.dataStore.data.map { prefs ->
        val raw = prefs[Keys.FEED_SWIPE_DEFAULT]
        runCatching { FeedSwipeDefault.valueOf(raw ?: FeedSwipeDefault.CATEGORY.name) }
            .getOrDefault(FeedSwipeDefault.CATEGORY)
    }

    val timeFormatMode: Flow<TimeFormatMode> = appContext.dataStore.data.map { prefs ->
        val raw = prefs[Keys.TIME_FORMAT_MODE]
        runCatching { TimeFormatMode.valueOf(raw ?: TimeFormatMode.SYSTEM.name) }
            .getOrDefault(TimeFormatMode.SYSTEM)
    }

    val edgeHoldNavLiftEnabled: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.EDGE_HOLD_NAV_LIFT_ENABLED] ?: true
    }

    suspend fun setTimetableInitialized(metadataJson: String) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.TIMETABLE_METADATA_JSON] = metadataJson
            prefs[Keys.TIMETABLE_INITIALIZED] = true
        }
    }

    suspend fun setTimetableMetadataForBatch(batchId: String, metadataJson: String) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.metadataKeyForBatch(batchId)] = metadataJson
            if (batchId.equals(CseBatch.B.id, ignoreCase = true)) {
                prefs[Keys.TIMETABLE_METADATA_JSON] = metadataJson
            }
            prefs[Keys.TIMETABLE_INITIALIZED] = true
        }
    }

    suspend fun setSelectedBatch(batch: CseBatch, markChosen: Boolean = true) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.SELECTED_BATCH] = batch.id
            if (markChosen) {
                prefs[Keys.HAS_CHOSEN_BATCH] = true
            }
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
        }
    }

    suspend fun setPixelArtMode(enabled: Boolean) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.PIXEL_ART_MODE] = enabled
        }
    }

    suspend fun setSelectedElectiveId(electiveId: String?) {
        appContext.dataStore.edit { prefs ->
            if (electiveId.isNullOrBlank()) {
                prefs.remove(Keys.SELECTED_ELECTIVE_ID)
            } else {
                prefs[Keys.SELECTED_ELECTIVE_ID] = electiveId
            }
        }
    }

    suspend fun setReminderLeadHours(hours: Float) {
        val safe = hours.coerceIn(0.02f, 168f)
        appContext.dataStore.edit { prefs ->
            prefs[Keys.REMINDER_LEAD_HOURS_FLOAT] = safe
        }
    }

    suspend fun setNormalReminderEnabled(enabled: Boolean) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.NORMAL_REMINDER_ENABLED] = enabled
        }
    }

    suspend fun setNormalNotificationSoundUri(uri: String) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.NORMAL_NOTIFICATION_SOUND_URI] = uri.ifBlank { SOUND_DUO_BLIP }
        }
    }

    suspend fun setNormalVibrationStyle(style: VibrationStyle) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.NORMAL_VIBRATION_STYLE] = style.name
        }
    }

    suspend fun setEmergencyAlertEnabled(enabled: Boolean) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.EMERGENCY_ALERT_ENABLED] = enabled
        }
    }

    suspend fun setEmergencyAlertHours(hours: Float) {
        val safe = hours.coerceIn(0.02f, 72f)
        appContext.dataStore.edit { prefs ->
            prefs[Keys.EMERGENCY_ALERT_HOURS_FLOAT] = safe
        }
    }

    suspend fun setEmergencyVibrationStyle(style: VibrationStyle) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.EMERGENCY_VIBRATION_STYLE] = style.name
        }
    }

    suspend fun setClassCancelledAlertEnabled(enabled: Boolean) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.CLASS_CANCELLED_ALERT_ENABLED] = enabled
        }
    }

    suspend fun setTimetableVibrationStyle(style: VibrationStyle) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.TIMETABLE_VIBRATION_STYLE] = style.name
        }
    }

    suspend fun setSoundInSilentVibrateEnabled(enabled: Boolean) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.SOUND_IN_SILENT_VIBRATE_ENABLED] = enabled
            prefs[Keys.NORMAL_SOUND_IN_SILENT_ENABLED] = enabled
            prefs[Keys.EMERGENCY_SOUND_IN_SILENT_ENABLED] = enabled
            prefs[Keys.TIMETABLE_SOUND_IN_SILENT_ENABLED] = enabled
        }
    }

    suspend fun setNormalSoundInSilentEnabled(enabled: Boolean) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.NORMAL_SOUND_IN_SILENT_ENABLED] = enabled
        }
    }

    suspend fun setEmergencySoundInSilentEnabled(enabled: Boolean) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.EMERGENCY_SOUND_IN_SILENT_ENABLED] = enabled
        }
    }

    suspend fun setTimetableSoundInSilentEnabled(enabled: Boolean) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.TIMETABLE_SOUND_IN_SILENT_ENABLED] = enabled
        }
    }

    suspend fun setFeedSwipeDefault(mode: FeedSwipeDefault) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.FEED_SWIPE_DEFAULT] = mode.name
        }
    }

    suspend fun setTimeFormatMode(mode: TimeFormatMode) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.TIME_FORMAT_MODE] = mode.name
        }
    }

    suspend fun setEdgeHoldNavLiftEnabled(enabled: Boolean) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.EDGE_HOLD_NAV_LIFT_ENABLED] = enabled
        }
    }

    suspend fun setTimetableTodayOnly(todayOnly: Boolean) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.TIMETABLE_TODAY_ONLY] = todayOnly
        }
    }

    suspend fun setTimetableWrapPeriods(wrap: Boolean) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.TIMETABLE_WRAP_PERIODS] = wrap
        }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.APP_LOCK_ENABLED] = enabled
        }
    }

    suspend fun setUserRollNumber(rollNumber: Int?, rollCode: String? = null) {
        appContext.dataStore.edit { prefs ->
            if (rollNumber == null || rollNumber !in 1..99) {
                prefs.remove(Keys.USER_ROLL_NUMBER)
                prefs.remove(Keys.USER_ROLL_CODE)
            } else {
                prefs[Keys.USER_ROLL_NUMBER] = rollNumber
                if (!rollCode.isNullOrBlank()) {
                    prefs[Keys.USER_ROLL_CODE] = rollCode
                } else {
                    prefs.remove(Keys.USER_ROLL_CODE)
                }
            }
        }
    }

    suspend fun setUserName(name: String) {
        appContext.dataStore.edit { prefs ->
            val clean = name.trim()
            if (clean.isEmpty()) {
                prefs.remove(Keys.USER_NAME)
            } else {
                prefs[Keys.USER_NAME] = clean
            }
        }
    }

    suspend fun ensurePhoneBrandDetectedOnce(): DetectedPhoneBrand {
        var resolved = DetectedPhoneBrand.GENERIC
        appContext.dataStore.edit { prefs ->
            val existing = prefs[Keys.DETECTED_PHONE_BRAND]
            resolved = if (existing.isNullOrBlank()) {
                val detected = DetectedPhoneBrand.detectFromDevice()
                prefs[Keys.DETECTED_PHONE_BRAND] = detected.name
                detected
            } else {
                runCatching { DetectedPhoneBrand.valueOf(existing) }
                    .getOrDefault(DetectedPhoneBrand.GENERIC)
            }
        }
        return resolved
    }

    suspend fun setMorningBringReminderEnabled(enabled: Boolean) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.MORNING_BRING_REMINDER_ENABLED] = enabled
        }
    }

    val lastUpdateCheckMillis: Flow<Long> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.LAST_UPDATE_CHECK_MILLIS] ?: 0L
    }

    val dismissedUpdateTag: Flow<String?> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.DISMISSED_UPDATE_TAG]
    }

    val cutInternetAccess: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.CUT_INTERNET_ACCESS] ?: false
    }

    val lastSeenVersionCode: Flow<Int> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.LAST_SEEN_VERSION_CODE] ?: 0
    }

    val pendingReleaseNotesVersion: Flow<String?> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.PENDING_RELEASE_NOTES_VERSION]
    }

    val pendingReleaseNotesTag: Flow<String?> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.PENDING_RELEASE_NOTES_TAG]
    }

    val pendingReleaseNotesBody: Flow<String?> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.PENDING_RELEASE_NOTES_BODY]
    }

    val updateNotificationsEnabled: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.UPDATE_NOTIFICATIONS_ENABLED] ?: true
    }

    val lastNotifiedUpdateTag: Flow<String?> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.LAST_NOTIFIED_UPDATE_TAG]
    }

    val autoClassRingerEnabled: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.AUTO_CLASS_RINGER_ENABLED] ?: false
    }

    val autoClassRingerMode: Flow<AutoClassRingerMode> = appContext.dataStore.data.map { prefs ->
        val raw = prefs[Keys.AUTO_CLASS_RINGER_MODE]
        runCatching { AutoClassRingerMode.valueOf(raw ?: AutoClassRingerMode.VIBRATE.name) }
            .getOrDefault(AutoClassRingerMode.VIBRATE)
    }

    val autoRingerApplied: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.AUTO_RINGER_APPLIED] ?: false
    }

    val classEndVibrationEnabled: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.CLASS_END_VIBRATION_ENABLED] ?: false
    }

    val classEndVibrationStyle: Flow<VibrationStyle> = appContext.dataStore.data.map { prefs ->
        val raw = prefs[Keys.CLASS_END_VIBRATION_STYLE]
        runCatching { VibrationStyle.valueOf(raw ?: VibrationStyle.THREE_TAP.name) }
            .getOrDefault(VibrationStyle.THREE_TAP)
    }

    val classEndNotificationEnabled: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.CLASS_END_NOTIFICATION_ENABLED] ?: false
    }

    val classEndSoundUri: Flow<String> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.CLASS_END_SOUND_URI] ?: SOUND_REVECHO_DEFAULT
    }

    val finalClassEndSoundEnabled: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.FINAL_CLASS_END_SOUND_ENABLED] ?: true
    }

    val finalClassEndSoundUri: Flow<String> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.FINAL_CLASS_END_SOUND_URI] ?: SOUND_REVERBERCHO_DEFAULT
    }

    val classEndSoundInSilentEnabled: Flow<Boolean> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.CLASS_END_SOUND_IN_SILENT_ENABLED] ?: false
    }

    val lastActiveClassKey: Flow<String?> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.LAST_ACTIVE_CLASS_KEY]
    }

    val lastClassEndAlertKey: Flow<String?> = appContext.dataStore.data.map { prefs ->
        prefs[Keys.LAST_CLASS_END_ALERT_KEY]
    }

    suspend fun setLiveProgressDisplayMode(mode: LiveProgressDisplayMode) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.LIVE_PROGRESS_BAR_MODE] = mode.name
        }
    }

    suspend fun setLastUpdateCheckMillis(timestampMillis: Long) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.LAST_UPDATE_CHECK_MILLIS] = timestampMillis
        }
    }

    suspend fun setDismissedUpdateTag(tag: String?) {
        appContext.dataStore.edit { prefs ->
            if (tag.isNullOrBlank()) {
                prefs.remove(Keys.DISMISSED_UPDATE_TAG)
            } else {
                prefs[Keys.DISMISSED_UPDATE_TAG] = tag
            }
        }
    }

    suspend fun setCutInternetAccess(enabled: Boolean) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.CUT_INTERNET_ACCESS] = enabled
        }
    }

    suspend fun setLastSeenVersionCode(versionCode: Int) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.LAST_SEEN_VERSION_CODE] = versionCode
        }
    }

    suspend fun setPendingReleaseNotes(versionName: String, tagName: String, body: String) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.PENDING_RELEASE_NOTES_VERSION] = versionName
            prefs[Keys.PENDING_RELEASE_NOTES_TAG] = tagName
            prefs[Keys.PENDING_RELEASE_NOTES_BODY] = body
        }
    }

    suspend fun clearPendingReleaseNotes() {
        appContext.dataStore.edit { prefs ->
            prefs.remove(Keys.PENDING_RELEASE_NOTES_VERSION)
            prefs.remove(Keys.PENDING_RELEASE_NOTES_TAG)
            prefs.remove(Keys.PENDING_RELEASE_NOTES_BODY)
        }
    }

    suspend fun setUpdateNotificationsEnabled(enabled: Boolean) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.UPDATE_NOTIFICATIONS_ENABLED] = enabled
        }
    }

    suspend fun setLastNotifiedUpdateTag(tag: String?) {
        appContext.dataStore.edit { prefs ->
            if (tag.isNullOrBlank()) {
                prefs.remove(Keys.LAST_NOTIFIED_UPDATE_TAG)
            } else {
                prefs[Keys.LAST_NOTIFIED_UPDATE_TAG] = tag
            }
        }
    }

    suspend fun setAutoClassRingerEnabled(enabled: Boolean) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.AUTO_CLASS_RINGER_ENABLED] = enabled
        }
    }

    suspend fun setAutoClassRingerMode(mode: AutoClassRingerMode) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.AUTO_CLASS_RINGER_MODE] = mode.name
        }
    }

    suspend fun setAutoRingerApplied(applied: Boolean) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.AUTO_RINGER_APPLIED] = applied
        }
    }

    suspend fun setClassEndVibrationEnabled(enabled: Boolean) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.CLASS_END_VIBRATION_ENABLED] = enabled
        }
    }

    suspend fun setClassEndVibrationStyle(style: VibrationStyle) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.CLASS_END_VIBRATION_STYLE] = style.name
        }
    }

    suspend fun setClassEndNotificationEnabled(enabled: Boolean) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.CLASS_END_NOTIFICATION_ENABLED] = enabled
        }
    }

    suspend fun setClassEndSoundUri(uri: String) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.CLASS_END_SOUND_URI] = uri.ifBlank { SOUND_REVECHO_DEFAULT }
        }
    }

    suspend fun setFinalClassEndSoundEnabled(enabled: Boolean) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.FINAL_CLASS_END_SOUND_ENABLED] = enabled
        }
    }

    suspend fun setFinalClassEndSoundUri(uri: String) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.FINAL_CLASS_END_SOUND_URI] = uri.ifBlank { SOUND_REVERBERCHO_DEFAULT }
        }
    }

    suspend fun setClassEndSoundInSilentEnabled(enabled: Boolean) {
        appContext.dataStore.edit { prefs ->
            prefs[Keys.CLASS_END_SOUND_IN_SILENT_ENABLED] = enabled
        }
    }

    suspend fun setLastActiveClassKey(key: String?) {
        appContext.dataStore.edit { prefs ->
            if (key.isNullOrBlank()) {
                prefs.remove(Keys.LAST_ACTIVE_CLASS_KEY)
            } else {
                prefs[Keys.LAST_ACTIVE_CLASS_KEY] = key
            }
        }
    }

    suspend fun setLastClassEndAlertKey(key: String?) {
        appContext.dataStore.edit { prefs ->
            if (key.isNullOrBlank()) {
                prefs.remove(Keys.LAST_CLASS_END_ALERT_KEY)
            } else {
                prefs[Keys.LAST_CLASS_END_ALERT_KEY] = key
            }
        }
    }
}
