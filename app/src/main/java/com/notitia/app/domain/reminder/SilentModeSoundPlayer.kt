package com.notitia.app.domain.reminder

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.annotation.RawRes
import com.notitia.app.R
import com.notitia.app.data.preferences.UserPreferences
import com.notitia.app.data.preferences.VibrationStyle
import kotlinx.coroutines.flow.first

data class DeviceSoundOption(
    val title: String,
    val uriString: String
)

object SilentModeSoundPlayer {

    fun resolveNormalSoundUri(context: Context, selection: String): Uri? {
        return when {
            selection.isBlank() || selection == UserPreferences.SOUND_DUO_BLIP -> {
                // Explicitly reference R.raw.duo_blip so R8 resource shrinking never removes it
                val entryName = runCatching {
                    context.resources.getResourceEntryName(R.raw.duo_blip)
                }.getOrDefault("duo_blip")
                Uri.parse("android.resource://${context.packageName}/raw/$entryName")
            }
            selection == UserPreferences.SOUND_NONE -> null
            else -> runCatching { Uri.parse(selection) }.getOrNull()
        }
    }

    fun resolveNormalSoundLabel(selection: String, availableSounds: List<DeviceSoundOption>): String {
        if (selection.isBlank() || selection == UserPreferences.SOUND_DUO_BLIP) {
            return "Duo Blip (Default)"
        }
        return availableSounds.firstOrNull { it.uriString == selection }?.title
            ?: "Custom Phone Sound"
    }

    private fun rawResourceUri(context: Context, @RawRes resId: Int, fallbackName: String): Uri {
        val entryName = runCatching {
            context.resources.getResourceEntryName(resId)
        }.getOrDefault(fallbackName)
        return Uri.parse("android.resource://${context.packageName}/raw/$entryName")
    }

    fun resolveClassEndSoundUri(context: Context, selection: String): Uri? {
        return when {
            selection.isBlank() ||
                selection == UserPreferences.SOUND_REVECHO_DEFAULT ||
                selection == UserPreferences.SOUND_CLASS_END_DEFAULT -> {
                // Explicitly reference R.raw.revecho so R8 resource shrinking never removes it
                rawResourceUri(context, R.raw.revecho, "revecho")
            }
            selection == UserPreferences.SOUND_REVERBERCHO_DEFAULT -> {
                // Explicitly reference R.raw.reverbercho so R8 resource shrinking never removes it
                rawResourceUri(context, R.raw.reverbercho, "reverbercho")
            }
            selection == UserPreferences.SOUND_NONE -> null
            else -> runCatching { Uri.parse(selection) }.getOrNull()
        }
    }

    fun resolveClassEndSoundLabel(selection: String, availableSounds: List<DeviceSoundOption>): String {
        return when {
            selection.isBlank() ||
                selection == UserPreferences.SOUND_REVECHO_DEFAULT ||
                selection == UserPreferences.SOUND_CLASS_END_DEFAULT -> "Revecho (Default)"
            selection == UserPreferences.SOUND_REVERBERCHO_DEFAULT -> "Reverbercho"
            selection == UserPreferences.SOUND_NONE -> "None"
            else -> availableSounds.firstOrNull { it.uriString == selection }?.title
                ?: "Custom Phone Sound"
        }
    }

    fun resolveFinalClassEndSoundUri(context: Context, selection: String): Uri? {
        return when {
            selection.isBlank() || selection == UserPreferences.SOUND_REVERBERCHO_DEFAULT -> {
                rawResourceUri(context, R.raw.reverbercho, "reverbercho")
            }
            selection == UserPreferences.SOUND_REVECHO_DEFAULT ||
                selection == UserPreferences.SOUND_CLASS_END_DEFAULT -> {
                rawResourceUri(context, R.raw.revecho, "revecho")
            }
            selection == UserPreferences.SOUND_NONE -> null
            else -> runCatching { Uri.parse(selection) }.getOrNull()
        }
    }

    fun resolveFinalClassEndSoundLabel(selection: String, availableSounds: List<DeviceSoundOption>): String {
        return when {
            selection.isBlank() || selection == UserPreferences.SOUND_REVERBERCHO_DEFAULT -> "Reverbercho (Default)"
            selection == UserPreferences.SOUND_REVECHO_DEFAULT ||
                selection == UserPreferences.SOUND_CLASS_END_DEFAULT -> "Revecho"
            selection == UserPreferences.SOUND_NONE -> "None"
            else -> availableSounds.firstOrNull { it.uriString == selection }?.title
                ?: "Custom Phone Sound"
        }
    }

    fun queryClassEndSoundOptions(context: Context): List<DeviceSoundOption> {
        val base = queryDeviceNotificationSounds(context)
        return buildList {
            add(DeviceSoundOption("Revecho (Default)", UserPreferences.SOUND_REVECHO_DEFAULT))
            add(DeviceSoundOption("Reverbercho", UserPreferences.SOUND_REVERBERCHO_DEFAULT))
            addAll(base)
        }
    }

    fun queryFinalClassEndSoundOptions(context: Context): List<DeviceSoundOption> {
        val base = queryDeviceNotificationSounds(context)
        return buildList {
            add(DeviceSoundOption("Reverbercho (Default)", UserPreferences.SOUND_REVERBERCHO_DEFAULT))
            add(DeviceSoundOption("Revecho", UserPreferences.SOUND_REVECHO_DEFAULT))
            addAll(base)
        }
    }

    fun queryDeviceNotificationSounds(context: Context): List<DeviceSoundOption> {
        val result = mutableListOf(
            DeviceSoundOption("Duo Blip (Default)", UserPreferences.SOUND_DUO_BLIP)
        )
        val seenUris = mutableSetOf(UserPreferences.SOUND_DUO_BLIP)

        runCatching {
            val defaultUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            if (defaultUri != null && seenUris.add(defaultUri.toString())) {
                result += DeviceSoundOption("Phone Default Notification", defaultUri.toString())
            }
        }

        runCatching {
            val rm = RingtoneManager(context).apply {
                setType(RingtoneManager.TYPE_NOTIFICATION)
            }
            val cursor = rm.cursor
            cursor?.use { c ->
                val seenTitles = mutableSetOf<String>()
                while (c.moveToNext()) {
                    val title = runCatching { c.getString(RingtoneManager.TITLE_COLUMN_INDEX) }.getOrNull()
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?: continue
                    val uri = runCatching { rm.getRingtoneUri(c.position) }.getOrNull()?.toString() ?: continue
                    if (seenUris.add(uri) && seenTitles.add(title.lowercase())) {
                        result += DeviceSoundOption(title, uri)
                    }
                }
            }
        }

        return result
    }

    suspend fun playIfEnabledAndSilentOrVibrate(
        context: Context,
        @RawRes rawResId: Int?,
        enabledOverride: Boolean? = null
    ) {
        val enabled = enabledOverride ?: runCatching {
            UserPreferences(context).emergencySoundInSilentEnabled.first()
        }.getOrDefault(false)
        if (!enabled) return
        val uri = if (rawResId != null) {
            Uri.parse("android.resource://${context.packageName}/$rawResId")
        } else {
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        }
        playUriOnStreamIfSilentOrVibrate(context, uri, forceNormalMode = false)
    }

    suspend fun playUriIfEnabledAndSilentOrVibrate(
        context: Context,
        soundUri: Uri?,
        enabledOverride: Boolean? = null
    ) {
        if (soundUri == null) return
        val enabled = enabledOverride ?: runCatching {
            UserPreferences(context).normalSoundInSilentEnabled.first()
        }.getOrDefault(false)
        if (!enabled) return
        playUriOnStreamIfSilentOrVibrate(context, soundUri, forceNormalMode = false)
    }

    fun playOnAlarmStreamIfSilentOrVibrate(
        context: Context,
        @RawRes rawResId: Int?
    ) {
        val uri: Uri? = if (rawResId != null) {
            Uri.parse("android.resource://${context.packageName}/$rawResId")
        } else {
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        }
        playUriOnStreamIfSilentOrVibrate(context, uri, forceNormalMode = false)
    }

    private var lastPlayedSoundKey: String? = null
    private var lastPlayedAtMs: Long = 0L

    fun playUriIfEnabledAndSilentOrVibrateSync(
        context: Context,
        soundUri: Uri?,
        enabled: Boolean
    ) {
        if (!enabled || soundUri == null) return
        playUriOnStreamIfSilentOrVibrate(context, soundUri, forceNormalMode = false)
    }

    fun previewSoundUri(context: Context, soundUri: Uri?) {
        if (soundUri == null) return
        playUriOnStreamIfSilentOrVibrate(context, soundUri, forceNormalMode = true)
    }

    fun playClassEndSoundUri(
        context: Context,
        soundUri: Uri?,
        playInSilentOrVibrate: Boolean
    ) {
        val uri = soundUri ?: return
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val ringerMode = audioManager.ringerMode
        val isSilentOrVibrate = ringerMode != AudioManager.RINGER_MODE_NORMAL
        if (isSilentOrVibrate && !playInSilentOrVibrate) return
        if (!shouldPlayNow("class_end_$uri")) return
        playUriWithUsage(
            context = context,
            soundUri = uri,
            usage = if (isSilentOrVibrate) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION
        )
    }

    @Synchronized
    private fun shouldPlayNow(key: String): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        if (key == lastPlayedSoundKey && (now - lastPlayedAtMs) < 1800L) {
            return false
        }
        lastPlayedSoundKey = key
        lastPlayedAtMs = now
        return true
    }

    private fun playUriOnStreamIfSilentOrVibrate(
        context: Context,
        soundUri: Uri?,
        forceNormalMode: Boolean
    ) {
        val uri = soundUri ?: return
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val ringerMode = audioManager.ringerMode
        if (!forceNormalMode && ringerMode == AudioManager.RINGER_MODE_NORMAL) return
        if (!shouldPlayNow("${uri}_$forceNormalMode")) return

        val usage = if (forceNormalMode) {
            AudioAttributes.USAGE_NOTIFICATION
        } else {
            AudioAttributes.USAGE_ALARM
        }
        playUriWithUsage(context, uri, usage)
    }

    private fun playUriWithUsage(
        context: Context,
        soundUri: Uri,
        usage: Int
    ) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val attrs = AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs)
            .build()

        runCatching {
            audioManager.requestAudioFocus(focusRequest)
            val player = MediaPlayer().apply {
                setAudioAttributes(attrs)
                setDataSource(context.applicationContext, soundUri)
                setOnCompletionListener { mp ->
                    runCatching { mp.release() }
                    runCatching { audioManager.abandonAudioFocusRequest(focusRequest) }
                }
                setOnErrorListener { mp, _, _ ->
                    runCatching { mp.release() }
                    runCatching { audioManager.abandonAudioFocusRequest(focusRequest) }
                    true
                }
                setOnPreparedListener { mp -> mp.start() }
                prepareAsync()
            }
            player.isLooping = false
        }
    }

    fun vibrateWithStyle(
        context: Context,
        style: VibrationStyle,
        isEmergency: Boolean = false,
        forcePreview: Boolean = false
    ) {
        if (style == VibrationStyle.NONE) return
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (!forcePreview && audioManager.ringerMode == AudioManager.RINGER_MODE_SILENT) return

        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return
            if (!vibrator.hasVibrator()) return

            val effect = buildVibrationEffect(style, vibrator.hasAmplitudeControl()) ?: return

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val usage = if (isEmergency) VibrationAttributes.USAGE_ALARM else VibrationAttributes.USAGE_NOTIFICATION
                val attrs = VibrationAttributes.Builder()
                    .setUsage(usage)
                    .build()
                vibrator.vibrate(effect, attrs)
            } else {
                val usage = if (isEmergency) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION
                @Suppress("DEPRECATION")
                val audioAttrs = AudioAttributes.Builder()
                    .setUsage(usage)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect, audioAttrs)
            }
        }
    }

    private fun buildVibrationEffect(style: VibrationStyle, hasAmplitude: Boolean): VibrationEffect? {
        return when (style) {
            VibrationStyle.NONE -> null
            VibrationStyle.SHORT_TAP -> {
                if (hasAmplitude) {
                    VibrationEffect.createOneShot(75L, 210)
                } else {
                    VibrationEffect.createOneShot(80L, VibrationEffect.DEFAULT_AMPLITUDE)
                }
            }
            VibrationStyle.TIP_TAP -> {
                val timings = longArrayOf(0L, 65L, 85L, 75L)
                if (hasAmplitude) {
                    VibrationEffect.createWaveform(timings, intArrayOf(0, 225, 0, 255), -1)
                } else {
                    VibrationEffect.createWaveform(timings, -1)
                }
            }
            VibrationStyle.THREE_TAP -> {
                val timings = longArrayOf(0L, 55L, 75L, 55L, 75L, 55L)
                if (hasAmplitude) {
                    VibrationEffect.createWaveform(timings, intArrayOf(0, 220, 0, 235, 0, 255), -1)
                } else {
                    VibrationEffect.createWaveform(timings, -1)
                }
            }
            VibrationStyle.CLICK_DRAG -> {
                val timings = longArrayOf(0L, 42L, 125L, 140L, 200L, 180L)
                if (hasAmplitude) {
                    VibrationEffect.createWaveform(timings, intArrayOf(0, 255, 0, 140, 215, 255), -1)
                } else {
                    VibrationEffect.createWaveform(longArrayOf(0L, 45L, 125L, 480L), -1)
                }
            }
            VibrationStyle.LONG_DRAG -> {
                if (hasAmplitude) {
                    VibrationEffect.createWaveform(
                        longArrayOf(0L, 140L, 220L, 200L),
                        intArrayOf(0, 125, 210, 255),
                        -1
                    )
                } else {
                    VibrationEffect.createOneShot(560L, VibrationEffect.DEFAULT_AMPLITUDE)
                }
            }
            VibrationStyle.STRONG_PULSE -> {
                val timings = longArrayOf(0L, 240L, 110L, 240L, 110L, 380L)
                if (hasAmplitude) {
                    VibrationEffect.createWaveform(timings, intArrayOf(0, 255, 0, 255, 0, 255), -1)
                } else {
                    VibrationEffect.createWaveform(timings, -1)
                }
            }
        }
    }

    fun vibrateStronglyIfNotSilent(context: Context) {
        vibrateWithStyle(context, VibrationStyle.STRONG_PULSE, isEmergency = true)
    }

    fun vibrateButtonTap(context: Context): Boolean {
        return runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return@runCatching false
            if (!vibrator.hasVibrator()) return@runCatching false
            val effect = if (vibrator.hasAmplitudeControl()) {
                VibrationEffect.createOneShot(24L, 110)
            } else {
                // Standard ERM motors need DEFAULT_AMPLITUDE and ~42ms to spin up crisply
                VibrationEffect.createOneShot(42L, VibrationEffect.DEFAULT_AMPLITUDE)
            }
            vibrator.vibrate(effect)
            true
        }.getOrDefault(false)
    }
}
