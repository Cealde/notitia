package com.notitia.app.domain.reminder

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.notitia.app.MainActivity
import com.notitia.app.R
import com.notitia.app.data.local.NotitiaDatabase
import com.notitia.app.data.preferences.LiveProgressDisplayMode
import com.notitia.app.data.preferences.UserPreferences
import com.notitia.app.data.timetable.TimetableDocumentJson
import com.notitia.app.data.timetable.TimetableHeaderMetadata
import com.notitia.app.domain.timetable.ElectiveCatalog
import com.notitia.app.domain.timetable.HallEventParser
import com.notitia.app.domain.timetable.LiveScheduleProgress
import com.notitia.app.domain.timetable.TimetableCancellationEngine
import com.notitia.app.domain.timetable.TimetableClockHelper
import com.notitia.app.domain.timetable.TimetableOverrideResolver
import com.notitia.app.service.LiveClassProgressService
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToInt

object LiveProgressNotifier {

    const val LIVE_NOTIFICATION_ID = 80_001
    private val json = Json { ignoreUnknownKeys = true }

    fun canPost(context: Context): Boolean {
        val hasPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        return hasPermission && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun canPostPromoted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 36) return false
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager ?: return false
        return runCatching {
            nm.javaClass.getMethod("canPostPromotedNotifications").invoke(nm) as? Boolean ?: false
        }.getOrDefault(false)
    }

    fun needsPromotedPermission(context: Context, mode: LiveProgressDisplayMode): Boolean {
        return Build.VERSION.SDK_INT >= 36 &&
            (mode == LiveProgressDisplayMode.NOW_BAR || mode == LiveProgressDisplayMode.DYNAMIC_ISLAND) &&
            !canPostPromoted(context)
    }

    fun openPromotedNotificationSettings(context: Context) {
        val promotedIntent = Intent("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS").apply {
            putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val fallbackIntent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = runCatching { context.startActivity(promotedIntent) }.isSuccess
        if (!launched) {
            runCatching { context.startActivity(fallbackIntent) }
        }
    }

    suspend fun areAllClassesOverForToday(context: Context): Boolean {
        val prefs = UserPreferences(context)
        val batch = prefs.selectedBatch.first()
        val elective = ElectiveCatalog.findById(prefs.selectedElectiveId.first())
        val userRoll = prefs.userRollNumber.first()
        val db = NotitiaDatabase.getInstance(context)

        val metadata = prefs.timetableMetadataJsonForBatch(batch.id).first()?.let { raw ->
            runCatching { json.decodeFromString<TimetableHeaderMetadata>(raw) }.getOrNull()
        } ?: TimetableHeaderMetadata(
            className = batch.className,
            defaultRoom = batch.defaultRoom,
            periods = TimetableHeaderMetadata.defaultPeriods()
        )

        val today = LocalDate.now()
        val todayIso = today.toString()
        val nowTime = LocalTime.now()

        val holidayOverrides = db.holidayOverrideDao().getAllSnapshot().filter { it.batchId == batch.id }
        val workingOverrides = holidayOverrides.filter { !it.isHoliday }
        val overriddenDates = workingOverrides.map { it.dateIso }.toSet()
        val addedHolidays = holidayOverrides.filter { it.isHoliday }.associate { it.dateIso to (it.title ?: "Holiday") }
        if (com.notitia.app.domain.timetable.AcademicCalendar.getHoliday(today, overriddenDates, addedHolidays) != null) {
            return true
        }

        val effectiveDayKey = if (todayIso in overriddenDates) {
            workingOverrides.firstOrNull { it.dateIso == todayIso }?.timetableTemplateDayKey
                ?: TimetableCancellationEngine.dayOfWeekKey(today.dayOfWeek)
                ?: "FRI"
        } else {
            TimetableCancellationEngine.dayOfWeekKey(today.dayOfWeek)
        } ?: return true

        val allSlots = db.timetableDao().getAllSnapshot().filter { it.batchId == batch.id }
        val baseSlots = allSlots.filter { it.dayOfWeek == effectiveDayKey }.sortedBy { it.startPeriod }
        val slotOverrides = db.dateSlotOverrideDao().getForDate(todayIso).filter { it.batchId == batch.id }
        val todaySlots = TimetableOverrideResolver.resolveDaySlots(baseSlots, slotOverrides, effectiveDayKey).map { it.slot }

        val todayCancels = db.classCancellationDao().getActiveForDate(todayIso).filter { it.batchId == batch.id }
        val activeCancelledPeriods = todayCancels.mapNotNull { it.periodNumber }.toSet()
        val msgIds = (todayCancels.mapNotNull { it.sourceMessageId } +
            slotOverrides.mapNotNull { it.sourceMessageId }).distinct()
        val hasRemainingHallEvent = msgIds.mapNotNull { id -> db.messageDao().getById(id) }
            .filter { it.batchId == batch.id }
            .mapNotNull { msg ->
                val msgTime = java.time.Instant.ofEpochMilli(msg.timestamp).atZone(ZoneId.systemDefault()).toLocalTime()
                HallEventParser.parseHallSession(
                    text = msg.text,
                    selectedElective = elective,
                    activeBatchId = batch.id,
                    periodDefinitions = metadata.periods,
                    userRollNumber = userRoll,
                    referenceTime = msgTime
                )?.takeIf { !it.isVenueChange }
            }
            .any { ev -> ev.endTime.isAfter(nowTime) }
        if (hasRemainingHallEvent) return false

        val periodBounds = metadata.periods.mapNotNull { p ->
            TimetableClockHelper.parsePeriodRange(p.time)?.let { (s, e) -> p.period to (s to e) }
        }.toMap()

        return todaySlots.none { slot ->
            if (slot.isBreak) return@none false
            val endPeriod = (slot.startPeriod + slot.span - 1).coerceAtMost(9)
            val endTime = periodBounds[endPeriod]?.second ?: return@none false
            if (!endTime.isAfter(nowTime)) return@none false
            if (slot.subjectCode == "SELF_LEARNING" && !(slot.id < 0L && slot.room.isNotBlank())) return@none false
            if (slot.subjectCode == "ADVISORY" && slot.id > 0L) return@none false
            if (slot.subjectCode == "TUTORIAL" && slot.id > 0L) return@none false
            if (slot.subjectCode == "FREE_ELECTIVE" && elective != null && slot.id >= 0L && !elective.hasSlot(effectiveDayKey, slot.startPeriod)) {
                return@none false
            }
            val periods = (slot.startPeriod until (slot.startPeriod + slot.span))
            val allCancelled = slot.subjectCode != "HALL" && periods.all { it in activeCancelledPeriods }
            !allCancelled
        }
    }

    suspend fun computeCurrentLiveProgress(context: Context): Pair<LiveProgressDisplayMode, LiveScheduleProgress?> {
        val prefs = UserPreferences(context)
        val mode = prefs.liveProgressDisplayMode.first()
        if (mode == LiveProgressDisplayMode.OFF) return mode to null

        val batch = prefs.selectedBatch.first()
        val elective = ElectiveCatalog.findById(prefs.selectedElectiveId.first())
        val userRoll = prefs.userRollNumber.first()
        val db = NotitiaDatabase.getInstance(context)

        val metadata = prefs.timetableMetadataJsonForBatch(batch.id).first()?.let { raw ->
            runCatching { json.decodeFromString<TimetableHeaderMetadata>(raw) }.getOrNull()
        } ?: TimetableHeaderMetadata(
            className = batch.className,
            defaultRoom = batch.defaultRoom,
            periods = TimetableHeaderMetadata.defaultPeriods()
        )

        val today = LocalDate.now()
        val todayIso = today.toString()
        val nowTime = LocalTime.now()

        val holidayOverrides = db.holidayOverrideDao().getAllSnapshot().filter { it.batchId == batch.id }
        val workingOverrides = holidayOverrides.filter { !it.isHoliday }
        val overriddenDates = workingOverrides.map { it.dateIso }.toSet()
        val addedHolidays = holidayOverrides.filter { it.isHoliday }.associate { it.dateIso to (it.title ?: "Holiday") }
        val effectiveDayKey = if (todayIso in overriddenDates) {
            workingOverrides.firstOrNull { it.dateIso == todayIso }?.timetableTemplateDayKey
                ?: TimetableCancellationEngine.dayOfWeekKey(today.dayOfWeek)
                ?: "FRI"
        } else {
            TimetableCancellationEngine.dayOfWeekKey(today.dayOfWeek)
        }

        val allSlots = db.timetableDao().getAllSnapshot().filter { it.batchId == batch.id }
        val baseSlots = if (effectiveDayKey != null) {
            allSlots.filter { it.dayOfWeek == effectiveDayKey }.sortedBy { it.startPeriod }
        } else {
            emptyList()
        }
        val slotOverrides = db.dateSlotOverrideDao().getForDate(todayIso).filter { it.batchId == batch.id }
        val todaySlots = if (effectiveDayKey != null) {
            TimetableOverrideResolver.resolveDaySlots(baseSlots, slotOverrides, effectiveDayKey).map { it.slot }
        } else {
            emptyList()
        }

        val todayCancels = db.classCancellationDao().getActiveForDate(todayIso).filter { it.batchId == batch.id }
        val activeCancelledPeriods = todayCancels.mapNotNull { it.periodNumber }.toSet()
        val msgIds = (todayCancels.mapNotNull { it.sourceMessageId } +
            slotOverrides.mapNotNull { it.sourceMessageId }).distinct()
        val hallEventsToday = msgIds.mapNotNull { id -> db.messageDao().getById(id) }
            .filter { it.batchId == batch.id }
            .sortedByDescending { it.timestamp }
            .mapNotNull { msg ->
                val msgTime = java.time.Instant.ofEpochMilli(msg.timestamp).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
                HallEventParser.parseHallSession(
                    text = msg.text,
                    selectedElective = elective,
                    activeBatchId = batch.id,
                    periodDefinitions = metadata.periods,
                    userRollNumber = userRoll,
                    referenceTime = msgTime
                )?.takeIf { !it.isVenueChange }
            }

        val progress = TimetableClockHelper.computeLiveProgress(
            todayDate = today,
            nowTime = nowTime,
            periods = metadata.periods,
            todaySlots = todaySlots,
            selectedElective = elective,
            todayDayKey = effectiveDayKey,
            overriddenDates = overriddenDates,
            addedHolidays = addedHolidays,
            defaultRoom = metadata.defaultRoom,
            activeCancelledPeriods = activeCancelledPeriods,
            activeHallEventsToday = hallEventsToday
        )
        return mode to progress
    }

    fun buildLiveNotification(
        context: Context,
        mode: LiveProgressDisplayMode,
        progress: LiveScheduleProgress
    ): Notification {
        val pct = (progress.progressFraction * 100f).roundToInt().coerceIn(0, 100)
        val minsLeft = progress.minutesRemaining.coerceAtLeast(1)
        val cleanTitle = progress.headline
            .removePrefix("Now: ")
            .replace(Regex("""\s*\([^)]*\)$"""), "")
            .trim()
            .ifBlank { "Live Class" }

        val title = "$cleanTitle · ${minsLeft}m left"
        val body = buildString {
            progress.currentRoom?.takeIf { it.isNotBlank() }?.let { append("$it · ") }
            append("$pct%")
            if (progress.nextHourLabel.isNotBlank()) {
                append(" · ${progress.nextHourLabel}")
            }
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("open_tab", "timetable")
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            LIVE_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val endMillis = progress.windowEndTime?.let {
            LocalDate.now().atTime(it).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        } ?: (System.currentTimeMillis() + minsLeft * 60_000L)

        val isPromotedMode = mode == LiveProgressDisplayMode.NOW_BAR || mode == LiveProgressDisplayMode.DYNAMIC_ISLAND

        // On Android 16+ (API 36, including Samsung One UI 8 Now Bar), build a native
        // Notification.ProgressStyle Live Update with setRequestPromotedOngoing(true) +
        // shortCriticalText so the system promotes it into the Now Bar / status-bar chip.
        if (Build.VERSION.SDK_INT >= 36 && isPromotedMode) {
            val promoted: Notification? = runCatching {
                val fillColor = if (progress.isShortBreak) 0xFF0F766E.toInt() else 0xFFE11D48.toInt()
                val trackColor = 0xFF334155.toInt()
                val pillBaseColor = 0xFF111827.toInt()
                val segments = buildList {
                    if (pct > 0) add(Notification.ProgressStyle.Segment(pct).setColor(fillColor))
                    if (pct < 100) add(Notification.ProgressStyle.Segment(100 - pct).setColor(trackColor))
                }.ifEmpty { listOf(Notification.ProgressStyle.Segment(100).setColor(trackColor)) }

                val style = Notification.ProgressStyle()
                    .setStyledByProgress(false)
                    .setProgressSegments(segments)
                    .setProgress(pct)

                val nativeBuilder = Notification.Builder(context, DeadlineReminderScheduler.LIVE_PROGRESS_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setColor(pillBaseColor)
                    .setStyle(style)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setColorized(false)
                    .setCategory(Notification.CATEGORY_PROGRESS)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setWhen(endMillis)
                    .setShowWhen(true)
                    .setUsesChronometer(true)
                    .setChronometerCountDown(true)
                    .setShortCriticalText("${minsLeft}m")
                    .setContentIntent(contentIntent)

                val extras = android.os.Bundle().apply {
                    putBoolean("android.extra.CHRONOMETER_COUNT_DOWN", true)
                    putBoolean("android.requestPromotedOngoing", true)
                    putString("notitia.live_mode", mode.name)
                    putInt("notitia.minutes_remaining", minsLeft)
                }
                nativeBuilder.addExtras(extras)
                runCatching {
                    nativeBuilder.javaClass.getMethod("setRequestPromotedOngoing", Boolean::class.javaPrimitiveType)
                        .invoke(nativeBuilder, true)
                }
                nativeBuilder.build()
            }.getOrNull()
            if (promoted != null) return promoted
        }

        val builder = NotificationCompat.Builder(context, DeadlineReminderScheduler.LIVE_PROGRESS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setSubText("${minsLeft}m left · $pct%")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(if (isPromotedMode) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setProgress(100, pct, false)
            .setContentIntent(contentIntent)

        if (isPromotedMode) {
            builder
                .setWhen(endMillis)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
            builder.extras.apply {
                putBoolean("android.extra.CHRONOMETER_COUNT_DOWN", true)
                putString("notitia.live_mode", mode.name)
                putInt("notitia.minutes_remaining", minsLeft)
            }
        }

        return builder.build()
    }

    fun isActiveSchoolWindow(progress: LiveScheduleProgress?): Boolean {
        return progress != null && !progress.isHoliday && progress.windowEndTime != null && progress.minutesRemaining > 0
    }

    suspend fun syncLiveProgressNotification(context: Context) {
        if (!canPost(context)) {
            cancel(context)
            return
        }
        val (mode, progress) = computeCurrentLiveProgress(context)
        if (mode == LiveProgressDisplayMode.OFF || !isActiveSchoolWindow(progress) || progress == null) {
            cancel(context)
            runCatching { context.stopService(Intent(context, LiveClassProgressService::class.java)) }
            return
        }
        NotificationManagerCompat.from(context).notify(
            LIVE_NOTIFICATION_ID,
            buildLiveNotification(context, mode, progress)
        )
    }

    fun refreshServiceState(context: Context, mode: LiveProgressDisplayMode) {
        if (mode == LiveProgressDisplayMode.OFF || !canPost(context)) {
            cancel(context)
            runCatching { context.stopService(Intent(context, LiveClassProgressService::class.java)) }
            return
        }
        val intent = Intent(context, LiveClassProgressService::class.java)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
        }
    }

    fun cancel(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(LIVE_NOTIFICATION_ID)
        }
    }
}
