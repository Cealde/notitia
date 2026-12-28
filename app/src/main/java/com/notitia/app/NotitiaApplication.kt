package com.notitia.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.net.Uri
import com.notitia.app.data.local.NotitiaDatabase
import com.notitia.app.data.preferences.UserPreferences
import com.notitia.app.data.timetable.TimetableRepository
import com.notitia.app.domain.classifier.HybridMessageClassifier
import com.notitia.app.domain.classifier.LightweightMlIntentClassifier
import com.notitia.app.domain.classifier.MessageClassifierEngine
import com.notitia.app.domain.classifier.RuleBasedMessageClassifier
import com.notitia.app.domain.ingestion.MessageIngestionCoordinator
import com.notitia.app.domain.reminder.ClassCancelledNotifier
import com.notitia.app.domain.reminder.ClassRingerScheduler
import com.notitia.app.domain.reminder.DeadlineReminderScheduler
import com.notitia.app.domain.reminder.LiveProgressNotifier
import com.notitia.app.domain.timetable.HolidayOverrideEngine
import com.notitia.app.domain.timetable.TimetableCancellationEngine
import com.notitia.app.domain.timetable.TimetableReplacementEngine
import com.notitia.app.domain.appearance.AppIconSwitcher
import com.notitia.app.domain.update.AppUpdateChecker
import com.notitia.app.domain.update.AppUpdateInstaller
import com.notitia.app.domain.update.AppUpdateNotifier
import com.notitia.app.domain.update.AppUpdateWorker
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    val database: NotitiaDatabase = NotitiaDatabase.getInstance(context)
    val userPreferences: UserPreferences = UserPreferences(context)

    val timetableRepository: TimetableRepository = TimetableRepository(
        context = context,
        database = database,
        timetableDao = database.timetableDao(),
        cancellationDao = database.classCancellationDao(),
        userPreferences = userPreferences
    )

    private val ruleClassifier: RuleBasedMessageClassifier = RuleBasedMessageClassifier()
    val mlIntentModel: LightweightMlIntentClassifier? = LightweightMlIntentClassifier.loadFromAssets(context)
    val classifier: MessageClassifierEngine = HybridMessageClassifier(
        ruleEngine = ruleClassifier,
        mlModel = mlIntentModel
    )

    val cancellationEngine: TimetableCancellationEngine = TimetableCancellationEngine(
        timetableDao = database.timetableDao(),
        cancellationDao = database.classCancellationDao(),
        dateSlotOverrideDao = database.dateSlotOverrideDao()
    )

    val replacementEngine: TimetableReplacementEngine = TimetableReplacementEngine(
        timetableDao = database.timetableDao(),
        dateSlotOverrideDao = database.dateSlotOverrideDao(),
        cancellationDao = database.classCancellationDao()
    )

    val holidayOverrideEngine: HolidayOverrideEngine = HolidayOverrideEngine(
        holidayOverrideDao = database.holidayOverrideDao()
    )

    val reminderScheduler: DeadlineReminderScheduler = DeadlineReminderScheduler(
        context = context,
        todoDao = database.todoDao(),
        userPreferences = userPreferences
    )

    val ingestionCoordinator: MessageIngestionCoordinator = MessageIngestionCoordinator(
        watchedGroupDao = database.watchedGroupDao(),
        messageDao = database.messageDao(),
        todoDao = database.todoDao(),
        timetableDao = database.timetableDao(),
        cancellationDao = database.classCancellationDao(),
        holidayOverrideDao = database.holidayOverrideDao(),
        dateSlotOverrideDao = database.dateSlotOverrideDao(),
        userPreferences = userPreferences,
        classifier = classifier,
        cancellationEngine = cancellationEngine,
        replacementEngine = replacementEngine,
        holidayOverrideEngine = holidayOverrideEngine,
        reminderScheduler = reminderScheduler,
        bringReminderDao = database.bringReminderDao(),
        onTodayCancellationAlert = { message, cancellations, soundInSilent ->
            ClassCancelledNotifier.notifyTodayCancellations(
                context = context,
                message = message,
                cancellations = cancellations,
                soundInSilentOrVibrate = soundInSilent
            )
        },
        onTodayScheduleChangeAlert = { message, overrides, cancellations, soundInSilent, replacedFromByPeriod ->
            ClassCancelledNotifier.notifyTodayScheduleChanges(
                context = context,
                message = message,
                overrides = overrides,
                cancellations = cancellations,
                soundInSilentOrVibrate = soundInSilent,
                replacedFromByPeriod = replacedFromByPeriod
            )
        },
        onTodayTeacherAlert = { todo, soundInSilent ->
            ClassCancelledNotifier.notifyTeacherAlert(
                context = context,
                todo = todo,
                soundInSilentOrVibrate = soundInSilent
            )
            reminderScheduler.scheduleTeacherAlertExpiry(todo)
        }
    )
}

class NotitiaApplication : Application() {
    lateinit var container: AppContainer
        private set

    private val appExceptionHandler = CoroutineExceptionHandler { _, _ -> }
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + appExceptionHandler)

    override fun onCreate() {
        super.onCreate()
        runCatching { createNotificationChannels() }
        container = AppContainer(this)
        appScope.launch {
            runCatching { container.userPreferences.ensurePhoneBrandDetectedOnce() }
            runCatching {
                val selectedSound = container.userPreferences.normalNotificationSoundUri.first()
                DeadlineReminderScheduler.ensureNormalDeadlineChannel(this@NotitiaApplication, selectedSound)
                val classEndSound = container.userPreferences.classEndSoundUri.first()
                DeadlineReminderScheduler.ensureClassEndChannel(this@NotitiaApplication, classEndSound)
                val finalClassEndSound = if (container.userPreferences.finalClassEndSoundEnabled.first()) {
                    container.userPreferences.finalClassEndSoundUri.first()
                } else {
                    UserPreferences.SOUND_NONE
                }
                DeadlineReminderScheduler.ensureFinalClassEndChannel(this@NotitiaApplication, finalClassEndSound)
            }
            runCatching { container.timetableRepository.ensureInitialized() }
            runCatching { container.database.todoDao().deleteExpiredAlerts(System.currentTimeMillis()) }
            runCatching { container.ingestionCoordinator.pruneExpiredFeedMessages() }
            runCatching { container.reminderScheduler.rescheduleAllPending() }
            runCatching { container.reminderScheduler.ensurePeriodicSweep() }
            runCatching {
                AppUpdateInstaller.cleanupCachedApks(this@NotitiaApplication)
                val cutInternet = container.userPreferences.cutInternetAccess.first()
                AppUpdateChecker.internetAccessBlocked = cutInternet
                AppUpdateNotifier.ensureChannel(this@NotitiaApplication)
                if (cutInternet) {
                    AppUpdateWorker.cancelPeriodicCheck(this@NotitiaApplication)
                } else {
                    AppUpdateWorker.schedulePeriodicCheck(this@NotitiaApplication)
                }
            }
            launch {
                runCatching {
                    container.userPreferences.cutInternetAccess.collect { blocked ->
                        AppUpdateChecker.internetAccessBlocked = blocked
                        if (blocked) {
                            AppUpdateWorker.cancelPeriodicCheck(this@NotitiaApplication)
                        } else {
                            AppUpdateWorker.schedulePeriodicCheck(this@NotitiaApplication)
                        }
                    }
                }
            }
            runCatching {
                val pixelMode = container.userPreferences.pixelArtMode.first()
                if (AppIconSwitcher.needsSync(this@NotitiaApplication, pixelMode)) {
                    AppIconSwitcher.scheduleLauncherIconSync(pixelMode)
                }
            }
            runCatching {
                val liveMode = container.userPreferences.liveProgressDisplayMode.first()
                LiveProgressNotifier.refreshServiceState(this@NotitiaApplication, liveMode)
            }
            runCatching {
                ClassRingerScheduler.syncAndScheduleNext(this@NotitiaApplication)
            }
        }
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Remove legacy channel IDs whose numeric R.raw URI could have been cached across APK builds
        listOf(
            "notitia_emergency_deadlines_v1",
            "notitia_emergency_deadlines_v2",
            "notitia_emergency_deadlines_v3",
            "notitia_class_cancelled_v1",
            "notitia_timetable_alerts_v2",
            "notitia_timetable_alerts_v3",
            "notitia_timetable_alerts_v4",
            DeadlineReminderScheduler.LEGACY_LIVE_PROGRESS_CHANNEL_ID
        ).forEach { oldId ->
            runCatching { manager.deleteNotificationChannel(oldId) }
        }

        // Default normal channel initialized with Duo Blip sound (recreated per sound selection when changed)
        DeadlineReminderScheduler.ensureNormalDeadlineChannel(this, UserPreferences.SOUND_DUO_BLIP)
        DeadlineReminderScheduler.ensureClassEndChannel(this, UserPreferences.SOUND_REVECHO_DEFAULT)
        DeadlineReminderScheduler.ensureFinalClassEndChannel(this, UserPreferences.SOUND_REVERBERCHO_DEFAULT)

        // Use stable resource-name URIs (raw/...) instead of numeric R.raw IDs so resource reordering never swaps sounds
        val emergencySound = Uri.parse("android.resource://$packageName/raw/emergency_alarm")
        val audioAttrs = AudioAttributes.Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setUsage(AudioAttributes.USAGE_ALARM)
            .build()
        val emergencyChannel = NotificationChannel(
            DeadlineReminderScheduler.EMERGENCY_CHANNEL_ID,
            getString(R.string.emergency_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = getString(R.string.emergency_channel_desc)
            setSound(emergencySound, audioAttrs)
            enableVibration(false)
        }
        manager.createNotificationChannel(emergencyChannel)

        val cancelledSound = Uri.parse("android.resource://$packageName/raw/class_cancelled_chime")
        val cancelledAttrs = AudioAttributes.Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .build()
        val classCancelledChannel = NotificationChannel(
            DeadlineReminderScheduler.CLASS_CANCELLED_CHANNEL_ID,
            getString(R.string.class_cancelled_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = getString(R.string.class_cancelled_channel_desc)
            setSound(cancelledSound, cancelledAttrs)
            enableVibration(false)
        }
        manager.createNotificationChannel(classCancelledChannel)

        // Silent 6:00 AM morning reminders to bring lab manuals, records, laptops, or copies
        val bringChannel = NotificationChannel(
            DeadlineReminderScheduler.MORNING_BRING_CHANNEL_ID,
            "Morning Bring Items (6 AM)",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Silent morning reminders for lab manuals, laptops, and copies"
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(bringChannel)

        // Silent public progress bar for Lock Screen / Now Bar / Dynamic Island.
        // Android 16+ / One UI 8 Live Updates require IMPORTANCE_DEFAULT (not LOW) to promote into the Now Bar / status chip.
        val liveChannel = NotificationChannel(
            DeadlineReminderScheduler.LIVE_PROGRESS_CHANNEL_ID,
            "Live Class Progress",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Silent ongoing class countdown for Lock Screen, Now Bar, and Live Alerts"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(liveChannel)
    }
}
