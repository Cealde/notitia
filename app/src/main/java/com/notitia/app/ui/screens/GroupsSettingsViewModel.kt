package com.notitia.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import android.content.Context
import com.notitia.app.AppContainer
import com.notitia.app.data.local.TimetableSlotEntity
import com.notitia.app.data.local.WatchedGroupDao
import com.notitia.app.data.local.WatchedGroupEntity
import com.notitia.app.data.preferences.AutoClassRingerMode
import com.notitia.app.data.preferences.CseBatch
import com.notitia.app.data.preferences.DetectedPhoneBrand
import com.notitia.app.data.preferences.FeedSwipeDefault
import com.notitia.app.data.preferences.LiveProgressDisplayMode
import com.notitia.app.data.preferences.TimeFormatMode
import com.notitia.app.data.preferences.UserPreferences
import com.notitia.app.data.preferences.VibrationStyle
import com.notitia.app.data.timetable.TimetableRepository
import com.notitia.app.domain.ingestion.IngestOutcome
import com.notitia.app.domain.ingestion.MessageIngestionCoordinator
import com.notitia.app.domain.reminder.ClassRingerScheduler
import com.notitia.app.domain.reminder.DeadlineReminderScheduler
import com.notitia.app.domain.reminder.LiveProgressNotifier
import com.notitia.app.domain.reminder.SilentModeSoundPlayer
import com.notitia.app.domain.timetable.ElectiveCatalog
import com.notitia.app.domain.timetable.RollNumberMatcher
import com.notitia.app.domain.update.AppUpdateChecker
import com.notitia.app.domain.update.AppUpdateInstaller
import com.notitia.app.domain.update.AppUpdateWorker
import com.notitia.app.service.ListenerHealthTracker
import com.notitia.app.ui.components.InAppNotificationCenter
import com.notitia.app.ui.theme.ThemeMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class GroupsSettingsViewModel(
    private val groupDao: WatchedGroupDao,
    private val timetableRepository: TimetableRepository,
    private val ingestionCoordinator: MessageIngestionCoordinator,
    private val userPreferences: UserPreferences,
    private val reminderScheduler: DeadlineReminderScheduler
) : ViewModel() {

    private val optimisticEnabledMap = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    private val pendingGroupJobs = mutableMapOf<String, Job>()

    val groups: StateFlow<List<WatchedGroupEntity>> = combine(
        groupDao.observeAll(),
        optimisticEnabledMap
    ) { dbGroups, optimistic ->
        dbGroups.map { g ->
            val override = optimistic[g.groupName]
            if (override != null) g.copy(isEnabled = override) else g
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val themeMode: StateFlow<ThemeMode> = userPreferences.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ThemeMode.CRIMSON_MIST)

    val pixelArtMode: StateFlow<Boolean> = userPreferences.pixelArtMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val selectedElectiveId: StateFlow<String?> = userPreferences.selectedElectiveId
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val reminderLeadHours: StateFlow<Float> = userPreferences.reminderLeadHours
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 12f)

    val normalReminderEnabled: StateFlow<Boolean> = userPreferences.normalReminderEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val normalNotificationSoundUri: StateFlow<String> = userPreferences.normalNotificationSoundUri
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences.SOUND_DUO_BLIP)

    val normalVibrationStyle: StateFlow<VibrationStyle> = userPreferences.normalVibrationStyle
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VibrationStyle.TIP_TAP)

    val emergencyAlertEnabled: StateFlow<Boolean> = userPreferences.emergencyAlertEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val emergencyAlertHours: StateFlow<Float> = userPreferences.emergencyAlertHours
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 1f)

    val emergencyVibrationStyle: StateFlow<VibrationStyle> = userPreferences.emergencyVibrationStyle
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VibrationStyle.STRONG_PULSE)

    val classCancelledAlertEnabled: StateFlow<Boolean> = userPreferences.classCancelledAlertEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val timetableVibrationStyle: StateFlow<VibrationStyle> = userPreferences.timetableVibrationStyle
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VibrationStyle.TIP_TAP)

    val soundInSilentVibrateEnabled: StateFlow<Boolean> = userPreferences.soundInSilentVibrateEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val normalSoundInSilentEnabled: StateFlow<Boolean> = userPreferences.normalSoundInSilentEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val emergencySoundInSilentEnabled: StateFlow<Boolean> = userPreferences.emergencySoundInSilentEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val timetableSoundInSilentEnabled: StateFlow<Boolean> = userPreferences.timetableSoundInSilentEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val feedSwipeDefault: StateFlow<FeedSwipeDefault> = userPreferences.feedSwipeDefault
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FeedSwipeDefault.CATEGORY)

    val timeFormatMode: StateFlow<TimeFormatMode> = userPreferences.timeFormatMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TimeFormatMode.SYSTEM)

    val edgeHoldNavLiftEnabled: StateFlow<Boolean> = userPreferences.edgeHoldNavLiftEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val timetableSlots: StateFlow<List<TimetableSlotEntity>> = timetableRepository.slotsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val selectedBatch: StateFlow<CseBatch> = userPreferences.selectedBatch
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CseBatch.B)

    val userRollNumber: StateFlow<Int?> = userPreferences.userRollNumber
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val userRollCode: StateFlow<String?> = userPreferences.userRollCode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val userName: StateFlow<String> = userPreferences.userName
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    val detectedPhoneBrand: StateFlow<DetectedPhoneBrand> = userPreferences.detectedPhoneBrand
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetectedPhoneBrand.detectFromDevice())

    val morningBringReminderEnabled: StateFlow<Boolean> = userPreferences.morningBringReminderEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val liveProgressDisplayMode: StateFlow<LiveProgressDisplayMode> = userPreferences.liveProgressDisplayMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LiveProgressDisplayMode.OFF)

    val appLockEnabled: StateFlow<Boolean> = userPreferences.appLockEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val cutInternetAccess: StateFlow<Boolean> = userPreferences.cutInternetAccess
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val updateNotificationsEnabled: StateFlow<Boolean> = userPreferences.updateNotificationsEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val autoClassRingerEnabled: StateFlow<Boolean> = userPreferences.autoClassRingerEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val autoClassRingerMode: StateFlow<AutoClassRingerMode> = userPreferences.autoClassRingerMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AutoClassRingerMode.VIBRATE)

    val classEndVibrationEnabled: StateFlow<Boolean> = userPreferences.classEndVibrationEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val classEndVibrationStyle: StateFlow<VibrationStyle> = userPreferences.classEndVibrationStyle
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VibrationStyle.THREE_TAP)

    val classEndNotificationEnabled: StateFlow<Boolean> = userPreferences.classEndNotificationEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val classEndSoundUri: StateFlow<String> = userPreferences.classEndSoundUri
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences.SOUND_REVECHO_DEFAULT)

    val finalClassEndSoundEnabled: StateFlow<Boolean> = userPreferences.finalClassEndSoundEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val finalClassEndSoundUri: StateFlow<String> = userPreferences.finalClassEndSoundUri
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences.SOUND_REVERBERCHO_DEFAULT)

    val classEndSoundInSilentEnabled: StateFlow<Boolean> = userPreferences.classEndSoundInSilentEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _exportedJson = MutableStateFlow<String?>(null)
    val exportedJson: StateFlow<String?> = _exportedJson.asStateFlow()

    private fun showBanner(message: String, isAccent: Boolean = true) {
        InAppNotificationCenter.show(
            message = message,
            isAccent = isAccent,
            durationMs = 4_000L
        )
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            userPreferences.setThemeMode(mode)
        }
    }

    fun setPixelArtMode(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setPixelArtMode(enabled)
            showBanner(
                if (enabled) "Pixel Art enabled (icon updates when you leave the app)"
                else "Standard appearance restored (icon updates when you leave the app)"
            )
        }
    }

    fun setAppLockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setAppLockEnabled(enabled)
        }
    }

    fun setCutInternetAccess(context: Context, enabled: Boolean) {
        AppUpdateChecker.internetAccessBlocked = enabled
        if (enabled) {
            AppUpdateInstaller.cancelDownload()
        }
        viewModelScope.launch {
            userPreferences.setCutInternetAccess(enabled)
            if (enabled) {
                AppUpdateWorker.cancelPeriodicCheck(context)
                showBanner("Internet access cut off — all update checks are blocked")
            } else {
                AppUpdateWorker.schedulePeriodicCheck(context)
                showBanner("Internet access restored — GitHub update checks re-enabled")
            }
        }
    }

    fun setUpdateNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setUpdateNotificationsEnabled(enabled)
            showBanner(
                if (enabled) "Update notifications enabled"
                else "Update notifications turned off"
            )
        }
    }

    fun setAutoClassRingerEnabled(context: Context, enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setAutoClassRingerEnabled(enabled)
            ClassRingerScheduler.syncAndScheduleNext(context)
            showBanner(
                if (enabled) "Auto silent/vibrate during classes enabled"
                else "Auto silent/vibrate turned off"
            )
        }
    }

    fun setAutoClassRingerMode(context: Context, mode: AutoClassRingerMode) {
        viewModelScope.launch {
            userPreferences.setAutoClassRingerMode(mode)
            ClassRingerScheduler.syncAndScheduleNext(context)
            showBanner("During classes: ${mode.label}")
        }
    }

    fun setClassEndVibrationEnabled(context: Context, enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setClassEndVibrationEnabled(enabled)
            ClassRingerScheduler.syncAndScheduleNext(context)
            showBanner(
                if (enabled) "Class-end vibration enabled"
                else "Class-end vibration turned off"
            )
        }
    }

    fun setClassEndVibrationStyle(style: VibrationStyle) {
        viewModelScope.launch {
            userPreferences.setClassEndVibrationStyle(style)
        }
    }

    fun setClassEndNotificationEnabled(context: Context, enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setClassEndNotificationEnabled(enabled)
            ClassRingerScheduler.syncAndScheduleNext(context)
            showBanner(
                if (enabled) "Class-end sound enabled"
                else "Class-end sound turned off"
            )
        }
    }

    fun setClassEndSoundUri(context: Context, uriString: String, label: String) {
        viewModelScope.launch {
            userPreferences.setClassEndSoundUri(uriString)
            val resolvedUri = SilentModeSoundPlayer.resolveClassEndSoundUri(context, uriString)
            SilentModeSoundPlayer.previewSoundUri(context, resolvedUri)
            showBanner("Class-end sound: $label")
        }
    }

    fun setFinalClassEndSoundEnabled(context: Context, enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setFinalClassEndSoundEnabled(enabled)
            showBanner(
                if (enabled) "Final class over sound enabled"
                else "Final class over sound turned off"
            )
        }
    }

    fun setFinalClassEndSoundUri(context: Context, uriString: String, label: String) {
        viewModelScope.launch {
            userPreferences.setFinalClassEndSoundUri(uriString)
            val resolvedUri = SilentModeSoundPlayer.resolveFinalClassEndSoundUri(context, uriString)
            SilentModeSoundPlayer.previewSoundUri(context, resolvedUri)
            showBanner("Final class over sound: $label")
        }
    }

    fun setClassEndSoundInSilentEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setClassEndSoundInSilentEnabled(enabled)
        }
    }

    fun selectElective(electiveId: String?) {
        viewModelScope.launch {
            userPreferences.setSelectedElectiveId(electiveId)
            val chosen = ElectiveCatalog.findById(electiveId)
            showBanner(
                if (chosen != null) {
                    "Elective set to ${chosen.code} (${chosen.shortTitle})"
                } else {
                    "Elective cleared — showing default Free Elective slots"
                }
            )
        }
    }

    fun setReminderLeadHours(hours: Float) {
        val safeHours = hours.coerceIn(0.02f, 168f)
        viewModelScope.launch {
            userPreferences.setReminderLeadHours(safeHours)
            reminderScheduler.rescheduleAllPending()
            showBanner("Assignment alert lead time set to ${DeadlineReminderScheduler.formatHoursCompact(safeHours)}")
        }
    }

    fun setNormalReminderEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setNormalReminderEnabled(enabled)
            reminderScheduler.rescheduleAllPending()
            showBanner(
                if (enabled) "Normal deadline reminders enabled"
                else "Normal deadline reminders turned off"
            )
        }
    }

    fun setNormalNotificationSoundUri(context: Context, uriString: String, label: String) {
        viewModelScope.launch {
            userPreferences.setNormalNotificationSoundUri(uriString)
            DeadlineReminderScheduler.ensureNormalDeadlineChannel(context, uriString)
            val resolvedUri = SilentModeSoundPlayer.resolveNormalSoundUri(context, uriString)
            SilentModeSoundPlayer.previewSoundUri(context, resolvedUri)
            showBanner("Normal notification sound: $label")
        }
    }

    fun setNormalVibrationStyle(style: VibrationStyle) {
        viewModelScope.launch {
            userPreferences.setNormalVibrationStyle(style)
        }
    }

    fun setEmergencyVibrationStyle(style: VibrationStyle) {
        viewModelScope.launch {
            userPreferences.setEmergencyVibrationStyle(style)
        }
    }

    fun setTimetableVibrationStyle(style: VibrationStyle) {
        viewModelScope.launch {
            userPreferences.setTimetableVibrationStyle(style)
        }
    }

    fun setEmergencyAlertEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setEmergencyAlertEnabled(enabled)
            reminderScheduler.rescheduleAllPending()
            val hrs = emergencyAlertHours.value
            showBanner(
                if (enabled) {
                    "Emergency ${DeadlineReminderScheduler.formatHoursCompact(hrs)} assignment alert enabled"
                } else {
                    "Emergency assignment alert turned off"
                }
            )
        }
    }

    fun setEmergencyAlertHours(hours: Float) {
        val safeHours = hours.coerceIn(0.02f, 72f)
        viewModelScope.launch {
            userPreferences.setEmergencyAlertHours(safeHours)
            reminderScheduler.rescheduleAllPending()
            showBanner("Emergency alert timing set to ${DeadlineReminderScheduler.formatHoursCompact(safeHours)} before deadline")
        }
    }

    fun setClassCancelledAlertEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setClassCancelledAlertEnabled(enabled)
            showBanner(
                if (enabled) {
                    "Today's timetable change alerts enabled"
                } else {
                    "Today's timetable change alerts turned off"
                }
            )
        }
    }

    fun setSoundInSilentVibrateEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setSoundInSilentVibrateEnabled(enabled)
            showBanner(
                if (enabled) {
                    "Notification chimes will also play in Silent / Vibrate"
                } else {
                    "Notification sounds follow phone ringer mode"
                }
            )
        }
    }

    fun setNormalSoundInSilentEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setNormalSoundInSilentEnabled(enabled)
            showBanner(
                if (enabled) "Normal reminders will play in Silent / Vibrate"
                else "Normal reminders follow phone ringer mode"
            )
        }
    }

    fun setEmergencySoundInSilentEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setEmergencySoundInSilentEnabled(enabled)
            showBanner(
                if (enabled) "Emergency alerts will play in Silent / Vibrate"
                else "Emergency alerts follow phone ringer mode"
            )
        }
    }

    fun setTimetableSoundInSilentEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setTimetableSoundInSilentEnabled(enabled)
            showBanner(
                if (enabled) "Timetable change alerts will play in Silent / Vibrate"
                else "Timetable change alerts follow phone ringer mode"
            )
        }
    }

    fun setFeedSwipeDefault(mode: FeedSwipeDefault) {
        viewModelScope.launch {
            userPreferences.setFeedSwipeDefault(mode)
            showBanner("Feed default swipe set to ${mode.label}")
        }
    }

    fun setTimeFormatMode(mode: TimeFormatMode) {
        viewModelScope.launch {
            userPreferences.setTimeFormatMode(mode)
            showBanner("Time format set to ${mode.label}")
        }
    }

    fun setEdgeHoldNavLiftEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setEdgeHoldNavLiftEnabled(enabled)
            showBanner(
                if (enabled) "Edge hold to lift nav bar enabled"
                else "Edge hold to lift nav bar turned off"
            )
        }
    }

    fun setSelectedBatch(batch: CseBatch) {
        viewModelScope.launch {
            timetableRepository.ensureBatchInitialized(batch)
            userPreferences.setSelectedBatch(batch, markChosen = true)
            reminderScheduler.rescheduleAllPending()
            showBanner("Switched to ${batch.className} (${batch.defaultRoom})")
        }
    }

    fun setUserRollNumberInput(rawInput: String) {
        viewModelScope.launch {
            val clean = rawInput.trim()
            if (clean.isEmpty()) {
                userPreferences.setUserRollNumber(null, null)
                showBanner("Roll number cleared")
                return@launch
            }
            val (parsedBatchId, parsedRoll) = RollNumberMatcher.normalizeUserRollInput(clean)
            if (parsedRoll == null) {
                showBanner("Enter a valid roll number (e.g. 123 or 212)", isAccent = false)
                return@launch
            }
            val formattedCode = if (parsedBatchId != null) {
                RollNumberMatcher.formatThreeDigitCode(parsedBatchId, parsedRoll)
            } else {
                parsedRoll.toString()
            }
            userPreferences.setUserRollNumber(parsedRoll, formattedCode)
            val fullIdNote = if (parsedBatchId != null) " (Batch $parsedBatchId · AM.SC.U4CSE25$formattedCode)" else ""
            showBanner("Saved Roll No. $formattedCode$fullIdNote")
        }
    }

    fun setUserNameInput(rawName: String) {
        viewModelScope.launch {
            val clean = rawName.trim()
            userPreferences.setUserName(clean)
            showBanner(if (clean.isEmpty()) "Your name cleared" else "Saved name: $clean")
        }
    }

    fun setMorningBringReminderEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setMorningBringReminderEnabled(enabled)
            showBanner(
                if (enabled) "Silent 6 AM bring-item reminders enabled"
                else "6 AM bring-item reminders turned off"
            )
        }
    }

    fun setLiveProgressDisplayMode(context: Context, mode: LiveProgressDisplayMode) {
        viewModelScope.launch {
            userPreferences.setLiveProgressDisplayMode(mode)
            LiveProgressNotifier.refreshServiceState(context, mode)
            if (LiveProgressNotifier.needsPromotedPermission(context, mode)) {
                showBanner("Allow Live Notifications for Notitia to show the live bar")
                LiveProgressNotifier.openPromotedNotificationSettings(context)
            } else {
                showBanner(
                    if (mode == LiveProgressDisplayMode.OFF) {
                        "Lock screen / live progress bar turned off"
                    } else {
                        "Live class bar set to ${mode.label}"
                    }
                )
            }
        }
    }

    fun modifyTimetableHour(
        dayOfWeek: String,
        startPeriod: Int,
        span: Int,
        subjectCode: String,
        title: String,
        room: String,
        colorHex: String,
        isBreak: Boolean
    ) {
        viewModelScope.launch {
            timetableRepository.replaceDayHour(
                dayOfWeek = dayOfWeek,
                targetPeriod = startPeriod,
                span = span,
                subjectCode = subjectCode,
                title = title,
                room = room,
                colorHex = colorHex,
                isBreak = isBreak
            )
            showBanner("Updated $dayOfWeek Period $startPeriod")
        }
    }

    fun toggleGroupEnabled(groupName: String, enabled: Boolean) {
        optimisticEnabledMap.update { it + (groupName to enabled) }
        pendingGroupJobs[groupName]?.cancel()
        pendingGroupJobs[groupName] = viewModelScope.launch {
            delay(2_000L)
            groupDao.setEnabled(groupName, enabled)
            optimisticEnabledMap.update { it - groupName }
            pendingGroupJobs.remove(groupName)
            if (enabled) {
                ListenerHealthTracker.clearDisabledGroupPrompt(groupName)
                ListenerHealthTracker.syncActiveNotificationsNow()
            }
        }
    }

    fun setMappedSubject(groupName: String, subjectCode: String?) {
        viewModelScope.launch {
            groupDao.setMappedSubject(groupName, subjectCode)
        }
    }

    fun addManualGroup(groupName: String, mappedSubjectCode: String?) {
        val clean = groupName.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val existing = groupDao.getByName(clean)
            if (existing == null) {
                groupDao.insertIgnore(
                    WatchedGroupEntity(
                        groupName = clean,
                        isEnabled = true,
                        mappedSubjectCode = mappedSubjectCode,
                        lastSeenAt = System.currentTimeMillis()
                    )
                )
            } else {
                groupDao.setEnabled(existing.groupName, true)
                if (mappedSubjectCode != null) {
                    groupDao.setMappedSubject(existing.groupName, mappedSubjectCode)
                }
            }
            showBanner("Watching group \"$clean\"")
            ListenerHealthTracker.clearDisabledGroupPrompt(clean)
            ListenerHealthTracker.syncActiveNotificationsNow()
        }
    }

    fun deleteGroup(groupName: String) {
        pendingGroupJobs.remove(groupName)?.cancel()
        optimisticEnabledMap.update { it - groupName }
        viewModelScope.launch {
            groupDao.deleteByName(groupName)
        }
    }

    fun resetTimetableToDefault() {
        viewModelScope.launch {
            timetableRepository.resetToDefault()
            showBanner("Timetable reset to default S4 CSE B schedule")
        }
    }

    fun loadExportJson() {
        viewModelScope.launch {
            _exportedJson.value = timetableRepository.exportTimetableJson()
        }
    }

    fun dismissExportJson() {
        _exportedJson.value = null
    }

    fun importTimetableJson(rawJson: String) {
        viewModelScope.launch {
            val result = timetableRepository.importTimetableJson(rawJson)
            showBanner(
                if (result.isSuccess) {
                    "Timetable imported successfully"
                } else {
                    "Invalid JSON: ${result.exceptionOrNull()?.message ?: "parse error"}"
                }
            )
        }
    }

    fun simulateIncomingMessage(groupName: String, sender: String, text: String) {
        viewModelScope.launch {
            val outcome = ingestionCoordinator.ingestMessage(
                groupName = groupName.trim().ifEmpty { "S4 CSE B Official" },
                sender = sender.trim().ifEmpty { "CR" },
                text = text,
                timestamp = System.currentTimeMillis(),
                forceEnableGroup = true
            )
            val msg = when (outcome) {
                is IngestOutcome.Stored -> if (outcome.mergedIntoExistingTodo) {
                    "Reminder merged into existing assignment"
                } else {
                    "Processed ${outcome.message.category.name} in \"$groupName\""
                }
                IngestOutcome.IgnoredUnimportant -> "Ignored unimportant message (not added to Feed)"
                IngestOutcome.IgnoredOtherElective -> "Ignored unselected elective message"
                IngestOutcome.IgnoredOtherRoll -> "Ignored message targeted at other roll numbers"
                else -> "Processed message in \"$groupName\""
            }
            showBanner(msg)
        }
    }

    fun rescanWhatsAppNotifications() {
        ListenerHealthTracker.syncActiveNotificationsNow { summary ->
            showBanner(summary)
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return GroupsSettingsViewModel(
                        groupDao = container.database.watchedGroupDao(),
                        timetableRepository = container.timetableRepository,
                        ingestionCoordinator = container.ingestionCoordinator,
                        userPreferences = container.userPreferences,
                        reminderScheduler = container.reminderScheduler
                    ) as T
                }
            }
    }
}
