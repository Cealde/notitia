package com.notitia.app.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import com.notitia.app.ui.components.LocalPixelArtMode
import com.notitia.app.ui.components.ScrollToTopButton
import com.notitia.app.ui.components.pixelNineSliceBackground
import com.notitia.app.ui.components.smoothScrollToTop
import com.notitia.app.ui.theme.MonocraftPixelFont
import com.notitia.app.ui.theme.themeSwatchColors
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.offset
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notitia.app.BuildConfig
import com.notitia.app.MainActivity
import com.notitia.app.R
import com.notitia.app.domain.appearance.AppIconSwitcher
import com.notitia.app.domain.security.AppLockHelper
import com.notitia.app.domain.update.AppUpdateChecker
import com.notitia.app.domain.update.AppUpdateInfo
import com.notitia.app.domain.update.AppUpdateInstaller
import com.notitia.app.domain.update.UpdateCheckResult
import com.notitia.app.domain.update.UpdateInstallState
import kotlinx.coroutines.launch
import androidx.compose.runtime.withFrameNanos
import com.notitia.app.ui.components.InAppNotificationCenter
import com.notitia.app.data.local.TimetableSlotEntity
import com.notitia.app.data.local.WatchedGroupEntity
import com.notitia.app.data.preferences.AutoClassRingerMode
import com.notitia.app.data.preferences.CseBatch
import com.notitia.app.data.preferences.FeedSwipeDefault
import com.notitia.app.data.preferences.LiveProgressDisplayMode
import com.notitia.app.data.preferences.TimeFormatMode
import com.notitia.app.data.preferences.UserPreferences
import com.notitia.app.data.preferences.VibrationStyle
import com.notitia.app.domain.reminder.ClassRingerScheduler
import com.notitia.app.domain.reminder.DeadlineReminderScheduler
import com.notitia.app.domain.reminder.DeviceSoundOption
import com.notitia.app.domain.reminder.LiveProgressNotifier
import com.notitia.app.domain.reminder.SilentModeSoundPlayer
import com.notitia.app.service.ListenerHealthTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.notitia.app.domain.timetable.ElectiveCatalog
import com.notitia.app.domain.timetable.RollNumberMatcher
import com.notitia.app.domain.timetable.SubjectMatcher
import com.notitia.app.service.WhatsAppListenerService
import com.notitia.app.ui.components.MinimalButton
import com.notitia.app.ui.components.MinimalFilterPill
import com.notitia.app.ui.components.MinimalTextButton
import com.notitia.app.ui.components.MinimalTonalButton
import com.notitia.app.ui.components.NotitiaCard
import com.notitia.app.ui.components.NotitiaSwitch
import com.notitia.app.ui.components.NotitiaTextField
import com.notitia.app.ui.components.PixelIcon
import com.notitia.app.ui.components.PixelSlider
import com.notitia.app.ui.components.PixelSwitch
import com.notitia.app.ui.components.SectionHeader
import com.notitia.app.ui.theme.NotitiaColors
import com.notitia.app.ui.theme.ThemeMode
import kotlin.math.abs
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@SuppressLint("BatteryLife")
@Composable
fun GroupsSettingsScreen(
    viewModel: GroupsSettingsViewModel,
    scrollToSection: String? = null,
    onScrollToSectionConsumed: () -> Unit = {},
    onShowChangelog: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = NotitiaColors.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val clipboard = LocalClipboardManager.current

    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val pixelArtMode by viewModel.pixelArtMode.collectAsStateWithLifecycle()
    val selectedElectiveId by viewModel.selectedElectiveId.collectAsStateWithLifecycle()
    val reminderLeadHours by viewModel.reminderLeadHours.collectAsStateWithLifecycle()
    val normalReminderEnabled by viewModel.normalReminderEnabled.collectAsStateWithLifecycle()
    val normalNotificationSoundUri by viewModel.normalNotificationSoundUri.collectAsStateWithLifecycle()
    val normalVibrationStyle by viewModel.normalVibrationStyle.collectAsStateWithLifecycle()
    val emergencyAlertEnabled by viewModel.emergencyAlertEnabled.collectAsStateWithLifecycle()
    val emergencyAlertHours by viewModel.emergencyAlertHours.collectAsStateWithLifecycle()
    val emergencyVibrationStyle by viewModel.emergencyVibrationStyle.collectAsStateWithLifecycle()
    val classCancelledAlertEnabled by viewModel.classCancelledAlertEnabled.collectAsStateWithLifecycle()
    val timetableVibrationStyle by viewModel.timetableVibrationStyle.collectAsStateWithLifecycle()
    val normalSoundInSilentEnabled by viewModel.normalSoundInSilentEnabled.collectAsStateWithLifecycle()
    val emergencySoundInSilentEnabled by viewModel.emergencySoundInSilentEnabled.collectAsStateWithLifecycle()
    val timetableSoundInSilentEnabled by viewModel.timetableSoundInSilentEnabled.collectAsStateWithLifecycle()
    val feedSwipeDefault by viewModel.feedSwipeDefault.collectAsStateWithLifecycle()
    val timeFormatMode by viewModel.timeFormatMode.collectAsStateWithLifecycle()
    val edgeHoldNavLiftEnabled by viewModel.edgeHoldNavLiftEnabled.collectAsStateWithLifecycle()
    val timetableSlots by viewModel.timetableSlots.collectAsStateWithLifecycle()
    val selectedBatch by viewModel.selectedBatch.collectAsStateWithLifecycle()
    val userRollNumber by viewModel.userRollNumber.collectAsStateWithLifecycle()
    val userRollCode by viewModel.userRollCode.collectAsStateWithLifecycle()
    val userName by viewModel.userName.collectAsStateWithLifecycle()
    val detectedPhoneBrand by viewModel.detectedPhoneBrand.collectAsStateWithLifecycle()
    val morningBringReminderEnabled by viewModel.morningBringReminderEnabled.collectAsStateWithLifecycle()
    val liveProgressDisplayMode by viewModel.liveProgressDisplayMode.collectAsStateWithLifecycle()
    val appLockEnabled by viewModel.appLockEnabled.collectAsStateWithLifecycle()
    val cutInternetAccess by viewModel.cutInternetAccess.collectAsStateWithLifecycle()
    val updateNotificationsEnabled by viewModel.updateNotificationsEnabled.collectAsStateWithLifecycle()
    val autoClassRingerEnabled by viewModel.autoClassRingerEnabled.collectAsStateWithLifecycle()
    val autoClassRingerMode by viewModel.autoClassRingerMode.collectAsStateWithLifecycle()
    val classEndVibrationEnabled by viewModel.classEndVibrationEnabled.collectAsStateWithLifecycle()
    val classEndVibrationStyle by viewModel.classEndVibrationStyle.collectAsStateWithLifecycle()
    val classEndNotificationEnabled by viewModel.classEndNotificationEnabled.collectAsStateWithLifecycle()
    val classEndSoundUri by viewModel.classEndSoundUri.collectAsStateWithLifecycle()
    val finalClassEndSoundEnabled by viewModel.finalClassEndSoundEnabled.collectAsStateWithLifecycle()
    val finalClassEndSoundUri by viewModel.finalClassEndSoundUri.collectAsStateWithLifecycle()
    val classEndSoundInSilentEnabled by viewModel.classEndSoundInSilentEnabled.collectAsStateWithLifecycle()
    val listenerHealth by ListenerHealthTracker.state.collectAsStateWithLifecycle()
    val exportedJson by viewModel.exportedJson.collectAsStateWithLifecycle()

    var deviceSoundOptions by remember {
        mutableStateOf(listOf(DeviceSoundOption("Duo Blip (Default)", UserPreferences.SOUND_DUO_BLIP)))
    }
    var classEndSoundOptions by remember {
        mutableStateOf(listOf(DeviceSoundOption("Revecho (Default)", UserPreferences.SOUND_REVECHO_DEFAULT)))
    }
    var finalClassEndSoundOptions by remember {
        mutableStateOf(listOf(DeviceSoundOption("Reverbercho (Default)", UserPreferences.SOUND_REVERBERCHO_DEFAULT)))
    }
    LaunchedEffect(Unit) {
        deviceSoundOptions = withContext(Dispatchers.IO) {
            SilentModeSoundPlayer.queryDeviceNotificationSounds(context)
        }
        classEndSoundOptions = withContext(Dispatchers.IO) {
            SilentModeSoundPlayer.queryClassEndSoundOptions(context)
        }
        finalClassEndSoundOptions = withContext(Dispatchers.IO) {
            SilentModeSoundPlayer.queryFinalClassEndSoundOptions(context)
        }
    }

    var listenerEnabled by remember { mutableStateOf(isNotificationListenerEnabled(context)) }
    var batteryIgnored by remember { mutableStateOf(isIgnoringBatteryOptimizations(context)) }
    var notifPermissionGranted by remember { mutableStateOf(hasPostNotificationPermission(context)) }
    var dndPolicyGranted by remember { mutableStateOf(hasDndPolicyAccess(context)) }
    var promotedAllowed by remember { mutableStateOf(LiveProgressNotifier.canPostPromoted(context)) }
    val listState = rememberLazyListState()

    var showAddGroupDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var showSimulatorDialog by remember { mutableStateOf(false) }
    var showElectiveMenu by remember { mutableStateOf(false) }
    var showSoundMenu by remember { mutableStateOf(false) }
    var showClassEndSoundMenu by remember { mutableStateOf(false) }
    var showFinalClassEndSoundMenu by remember { mutableStateOf(false) }
    var showCustomHoursDialog by remember { mutableStateOf(false) }
    var showCustomEmergencyHoursDialog by remember { mutableStateOf(false) }
    var showModifyHourDialog by remember { mutableStateOf(false) }
    var groupsExpanded by remember { mutableStateOf(false) }
    var highlightedSectionKey by remember { mutableStateOf<String?>(null) }
    val highlightAlpha = remember { Animatable(0f) }
    val settingsScope = rememberCoroutineScope()

    val quickJumpSections = remember {
        listOf(
            "appearance" to "Appearance",
            "preferences" to "Preferences",
            "notifications" to "Notifications",
            "permissions" to "Permissions",
            "timetable_tools" to "Timetable",
            "profile_batch" to "Profile & Batch",
            "cut_internet_access" to "Internet",
            "app_updates" to "Updates"
        )
    }

    val groupItemCount = when {
        groups.isEmpty() -> 1
        groups.size > 2 -> 1 // Single stationary clipped container revealing groups smoothly
        else -> groups.size
    }
    // 0: Header, 1: Groups title, 2..: Groups items, then divider + Jump card + divider
    val firstSectionIndex = 2 + groupItemCount + 3
    val sectionIndexByKey = remember(firstSectionIndex) {
        mapOf(
            "appearance" to firstSectionIndex,
            "preferences" to firstSectionIndex + 2,
            "notifications" to firstSectionIndex + 4,
            "permissions" to firstSectionIndex + 6,
            "timetable_tools" to firstSectionIndex + 8,
            "profile_batch" to firstSectionIndex + 10,
            "cut_internet_access" to firstSectionIndex + 12,
            "app_updates" to firstSectionIndex + 14,
            "pixel_art" to firstSectionIndex + 16
        )
    }

    fun sectionCardColor(key: String): Color {
        if (highlightedSectionKey != key || highlightAlpha.value <= 0f) return palette.surface
        val pulseTarget = if (palette.isDark) Color.White else palette.primarySoft
        val maxStrength = if (palette.isDark) 0.16f else 0.78f
        return lerp(palette.surface, pulseTarget, (highlightAlpha.value * maxStrength).coerceIn(0f, 1f))
    }

    fun jumpToSection(targetKey: String) {
        val idx = sectionIndexByKey[targetKey] ?: return
        settingsScope.launch {
            val viewportH = listState.layoutInfo.viewportSize.height
            val visibleInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == idx }
            val centerOffset = if (viewportH > 0) {
                val estItemH = visibleInfo?.size ?: (viewportH * 0.34f).toInt()
                -((viewportH - estItemH).coerceAtLeast(0) / 2)
            } else {
                0
            }
            listState.animateScrollToItem(index = idx, scrollOffset = centerOffset)
            // Fine-tune once the card is laid out so shorter/taller cards land closer to center
            withFrameNanos { }
            val settledInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == idx }
            if (settledInfo != null && viewportH > 0) {
                val exactOffset = -((viewportH - settledInfo.size).coerceAtLeast(0) / 2)
                if (kotlin.math.abs(settledInfo.offset + exactOffset) > 48) {
                    listState.animateScrollToItem(index = idx, scrollOffset = exactOffset)
                }
            }
            highlightedSectionKey = targetKey
            highlightAlpha.snapTo(0f)
            highlightAlpha.animateTo(1f, animationSpec = tween(durationMillis = 220))
            delay(220L)
            highlightAlpha.animateTo(0f, animationSpec = tween(durationMillis = 650))
            if (highlightedSectionKey == targetKey) {
                highlightedSectionKey = null
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notifPermissionGranted = granted
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                listenerEnabled = isNotificationListenerEnabled(context)
                batteryIgnored = isIgnoringBatteryOptimizations(context)
                notifPermissionGranted = hasPostNotificationPermission(context)
                dndPolicyGranted = hasDndPolicyAccess(context)
                promotedAllowed = LiveProgressNotifier.canPostPromoted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(scrollToSection, firstSectionIndex) {
        val targetKey = scrollToSection
        if (targetKey != null && sectionIndexByKey.containsKey(targetKey)) {
            withFrameNanos { }
            jumpToSection(targetKey)
            onScrollToSectionConsumed()
        }
    }

    val showSettingsScrollTop by remember {
        derivedStateOf { listState.firstVisibleItemIndex >= 3 }
    }

    Box(modifier = modifier.fillMaxSize()) {
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .navigationBarsPadding(),
        contentPadding = PaddingValues(bottom = 112.dp)
    ) {
        item {
            SectionHeader(
                title = "Settings",
                subtitle = "Watched groups, permissions, electives, alerts, and timetable hours"
            )
        }

        // 1. Watched WhatsApp Groups (on top of Permissions)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "Watched WhatsApp Groups", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "New groups appear automatically when they notify; toggle on to inspect contents",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                MinimalTonalButton(
                    text = "+ Add",
                    onClick = { showAddGroupDialog = true },
                    containerColor = palette.primarySoft,
                    contentColor = palette.primaryText
                )
            }
        }

        if (groups.isEmpty()) {
            item {
                NotitiaCard(
                    color = palette.surface,
                    cornerRadius = 14.dp,
                    borderless = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    Text(
                        text = "No groups yet. Turn on Notification Access below so your WhatsApp groups appear here automatically, or tap + Add.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else if (groups.size > 2) {
            // Stationary seamless reveal: groups stay anchored while only the Show more line slides out/in
            item(key = "groups_reveal_container") {
                val density = androidx.compose.ui.platform.LocalDensity.current
                var fullListHeightPx by remember(groups.size) { mutableStateOf(0) }
                var card0HeightPx by remember(groups.getOrNull(0)?.groupName) { mutableStateOf(0) }
                var card1HeightPx by remember(groups.getOrNull(1)?.groupName) { mutableStateOf(0) }
                var card2HeightPx by remember(groups.getOrNull(2)?.groupName) { mutableStateOf(0) }
                var footerHeightPx by remember { mutableStateOf(0) }

                val collapsedHeightPx = if (card0HeightPx > 0 && card1HeightPx > 0 && card2HeightPx > 0) {
                    card0HeightPx + card1HeightPx + (card2HeightPx * 0.56f).toInt()
                } else {
                    with(density) { 216.dp.roundToPx() }
                }
                // fullListHeightPx already includes the "Show less" footer because the Column uses unbounded height
                val targetExpandedPx = fullListHeightPx.coerceAtLeast(collapsedHeightPx)
                val revealFraction by animateFloatAsState(
                    targetValue = if (groupsExpanded) 1f else 0f,
                    animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
                    label = "groups_reveal_fraction"
                )
                val animatedHeightDp = with(density) {
                    (collapsedHeightPx + ((targetExpandedPx - collapsedHeightPx) * revealFraction)).toInt().toDp()
                }
                val showMoreAlpha = (1f - revealFraction * 1.45f).coerceIn(0f, 1f)
                val showMoreSlidePx = (revealFraction * with(density) { 46.dp.toPx() }).toInt()

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(animatedHeightDp)
                        .clipToBounds()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .wrapContentHeight(align = Alignment.Top, unbounded = true)
                            .onSizeChanged { fullListHeightPx = it.height }
                    ) {
                        groups.forEachIndexed { idx, group ->
                            Box(
                                modifier = Modifier.onSizeChanged { sz ->
                                    when (idx) {
                                        0 -> card0HeightPx = sz.height
                                        1 -> card1HeightPx = sz.height
                                        2 -> card2HeightPx = sz.height
                                    }
                                }
                            ) {
                                WatchedGroupCard(
                                    group = group,
                                    onToggle = { enabled -> viewModel.toggleGroupEnabled(group.groupName, enabled) },
                                    onMapSubject = { subject -> viewModel.setMappedSubject(group.groupName, subject) },
                                    onRemove = { viewModel.deleteGroup(group.groupName) }
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onSizeChanged { footerHeightPx = it.height }
                        ) {
                            MinimalTonalButton(
                                text = "Show less",
                                onClick = { groupsExpanded = false },
                                containerColor = palette.primarySoft,
                                contentColor = palette.primaryText,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }
                    }

                    // Only the faded "Show more" bar slides down and fades out while groups reveal seamlessly
                    if (showMoreAlpha > 0.01f) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(64.dp)
                                .offset { IntOffset(0, showMoreSlidePx) }
                                .graphicsLayer { alpha = showMoreAlpha }
                                .background(
                                    Brush.verticalGradient(
                                        0.0f to palette.background.copy(alpha = 0.0f),
                                        0.42f to palette.background.copy(alpha = 0.65f),
                                        0.82f to palette.background.copy(alpha = 0.94f),
                                        1.0f to palette.background
                                    )
                                )
                                .clickable { groupsExpanded = true },
                            contentAlignment = Alignment.Center
                        ) {
                            MinimalTonalButton(
                                text = "Show more (${groups.size - 2} more)",
                                onClick = { groupsExpanded = true },
                                containerColor = palette.primarySoft,
                                contentColor = palette.primaryText
                            )
                        }
                    }
                }
            }
        } else {
            items(groups, key = { it.groupName }) { group ->
                WatchedGroupCard(
                    group = group,
                    onToggle = { enabled -> viewModel.toggleGroupEnabled(group.groupName, enabled) },
                    onMapSubject = { subject -> viewModel.setMappedSubject(group.groupName, subject) },
                    onRemove = { viewModel.deleteGroup(group.groupName) }
                )
            }
        }

        item { SettingsSectionDivider(palette.divider) }

        // Quick-jump bar (stacked wrapping pills — no horizontal scrolling)
        item(key = "jump_to_section") {
            NotitiaCard(
                color = palette.surface,
                borderless = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Jump to Section",
                        style = MaterialTheme.typography.labelLarge.copy(color = palette.textSecondary)
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        quickJumpSections.forEach { (key, label) ->
                            MinimalFilterPill(
                                label = label,
                                selected = highlightedSectionKey == key,
                                onClick = { jumpToSection(key) }
                            )
                        }
                    }
                }
            }
        }

        item { SettingsSectionDivider(palette.divider) }

        // 2a. Appearance (Themes only)
        item(key = "appearance") {
            NotitiaCard(
                color = sectionCardColor("appearance"),
                borderless = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text = "Appearance", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Light Themes",
                        style = MaterialTheme.typography.labelMedium.copy(color = palette.textSecondary)
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ThemeMode.entries.filter { !it.isDark }.forEach { mode ->
                            ThemeSwatchButton(
                                mode = mode,
                                selected = themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode) }
                            )
                        }
                    }
                    Text(
                        text = "Dark Themes",
                        style = MaterialTheme.typography.labelMedium.copy(color = palette.textSecondary)
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ThemeMode.entries.filter { it.isDark }.forEach { mode ->
                            ThemeSwatchButton(
                                mode = mode,
                                selected = themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode) }
                            )
                        }
                    }
                }
            }
        }

        item { SettingsSectionDivider(palette.divider) }

        // 2b. Preferences (Feed Swipe Default, App Lock, Free Elective)
        item(key = "preferences") {
            NotitiaCard(
                color = sectionCardColor("preferences"),
                borderless = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(text = "Preferences", style = MaterialTheme.typography.titleLarge)

                    // Default Feed Swipe Target Selector
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(text = "Default Feed Swipe Mode", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Choose whether swiping in Feed defaults to Categories or WhatsApp Groups (double-tap Feed anytime to toggle).",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FeedSwipeDefault.entries.forEach { mode ->
                                MinimalFilterPill(
                                    label = mode.label,
                                    selected = feedSwipeDefault == mode,
                                    onClick = { viewModel.setFeedSwipeDefault(mode) }
                                )
                            }
                        }
                    }

                    HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))

                    // Time Format Selector (12h / 24h, defaults to phone setting)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(text = "Time Format", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Switch between 24-hour and AM/PM time across the app (defaults to your phone's time setting).",
                            style = MaterialTheme.typography.bodySmall
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TimeFormatMode.entries.forEach { mode ->
                                MinimalFilterPill(
                                    label = mode.label,
                                    selected = timeFormatMode == mode,
                                    onClick = { viewModel.setTimeFormatMode(mode) }
                                )
                            }
                        }
                    }

                    HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))

                    // Edge Long-Hold to Lift Nav Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(text = "Edge Hold to Lift Nav Bar", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Hold on the left or right edge (about 7 cm from the bottom) for 0.35s to bring the navigation bar up.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        NotitiaSwitch(
                            checked = edgeHoldNavLiftEnabled,
                            onCheckedChange = { viewModel.setEdgeHoldNavLiftEnabled(it) },
                            checkedTrackColor = palette.primary
                        )
                    }

                    HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))

                    // Biometric / Device Password App Lock (Google Pay style)
                    val deviceCanLock = remember(context) { AppLockHelper.canAuthenticate(context) }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(text = "Biometric / Password App Lock", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (deviceCanLock) {
                                    "Require fingerprint, face unlock, PIN, or password to open Notitia."
                                } else {
                                    "Set up a fingerprint, PIN, pattern, or password in phone settings first."
                                },
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        NotitiaSwitch(
                            checked = appLockEnabled,
                            onCheckedChange = { wantEnabled ->
                                val activity = AppLockHelper.findFragmentActivity(context)
                                if (activity == null) {
                                    InAppNotificationCenter.show("Unable to launch authentication prompt")
                                    return@NotitiaSwitch
                                }
                                if (wantEnabled && !AppLockHelper.canAuthenticate(context)) {
                                    InAppNotificationCenter.show("Enable a phone PIN, password, or biometric first")
                                    return@NotitiaSwitch
                                }
                                val host = activity as? MainActivity
                                AppLockHelper.authenticate(
                                    activity = activity,
                                    title = if (wantEnabled) "Enable App Lock" else "Disable App Lock",
                                    subtitle = if (wantEnabled) {
                                        "Verify with biometric or device password"
                                    } else {
                                        "Verify to turn off Notitia app lock"
                                    },
                                    onStartPrompt = { host?.setExternalAuthInProgress(true) },
                                    onFinishPrompt = { host?.setExternalAuthInProgress(false) },
                                    onSuccess = {
                                        viewModel.setAppLockEnabled(wantEnabled)
                                        if (wantEnabled) {
                                            host?.markUnlockedFromSettings()
                                        }
                                        InAppNotificationCenter.show(
                                            if (wantEnabled) "App lock enabled" else "App lock disabled"
                                        )
                                    },
                                    onErrorOrCancel = { msg ->
                                        if (!msg.isNullOrBlank()) {
                                            InAppNotificationCenter.show(msg)
                                        }
                                    }
                                )
                            }
                        )
                    }

                    HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))

                    // Free Elective Selector
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(text = "My Free Elective I", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Replaces Free Elective slots with your elective code and fades out unused slots.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        val currentElective = ElectiveCatalog.findById(selectedElectiveId)
                        Box {
                            MinimalTonalButton(
                                text = currentElective?.let {
                                    "${it.code} · ${it.shortTitle} (${it.room})"
                                } ?: "Choose Elective (Default: Free Elective)",
                                onClick = { showElectiveMenu = true },
                                containerColor = palette.primarySoft,
                                contentColor = palette.primaryText,
                                modifier = Modifier.fillMaxWidth()
                            )
                            DropdownMenu(
                                expanded = showElectiveMenu,
                                onDismissRequest = { showElectiveMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("None (Keep Free Elective)") },
                                    onClick = {
                                        viewModel.selectElective(null)
                                        showElectiveMenu = false
                                    }
                                )
                                ElectiveCatalog.options.forEach { opt ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    text = "${opt.code} · ${opt.title}",
                                                    style = MaterialTheme.typography.labelLarge
                                                )
                                                Text(
                                                    text = "${opt.faculty} · Room ${opt.room} · ${opt.slotSummary()}",
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                            }
                                        },
                                        onClick = {
                                            viewModel.selectElective(opt.id)
                                            showElectiveMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                }
            }
        }

        item { SettingsSectionDivider(palette.divider) }

        // 2c. Dedicated Notifications Section
        item(key = "notifications") {
            NotitiaCard(
                color = sectionCardColor("notifications"),
                borderless = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(text = "Notifications", style = MaterialTheme.typography.titleLarge)

                    // Normal Deadline Notification Toggle, Lead Time, Sound & Vibration Selector
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = "Normal Deadline Reminders (${DeadlineReminderScheduler.formatHoursCompact(reminderLeadHours)})",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Notify before assignments are due.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            NotitiaSwitch(
                                checked = normalReminderEnabled,
                                onCheckedChange = { viewModel.setNormalReminderEnabled(it) },
                                checkedTrackColor = palette.primary
                            )
                        }

                        if (normalReminderEnabled) {
                            val presets = listOf(0.5f, 3f, 6f, 12f, 24f, 48f)
                            val isCustom = presets.none { abs(it - reminderLeadHours) < 0.005f }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                presets.forEach { h ->
                                    MinimalFilterPill(
                                        label = DeadlineReminderScheduler.formatHoursCompact(h),
                                        selected = abs(reminderLeadHours - h) < 0.005f,
                                        onClick = { viewModel.setReminderLeadHours(h) }
                                    )
                                }
                                MinimalFilterPill(
                                    label = if (isCustom) "Custom (${DeadlineReminderScheduler.formatHoursCompact(reminderLeadHours)})" else "Custom",
                                    selected = isCustom,
                                    onClick = { showCustomHoursDialog = true }
                                )
                            }

                            // Normal Notification Sound Dropdown (Duo Blip default + phone notification tones)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Normal Notification Sound",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                val soundLabel = SilentModeSoundPlayer.resolveNormalSoundLabel(
                                    normalNotificationSoundUri,
                                    deviceSoundOptions
                                )
                                Box {
                                    MinimalTonalButton(
                                        text = soundLabel,
                                        onClick = { showSoundMenu = true },
                                        containerColor = palette.primarySoft,
                                        contentColor = palette.primaryText,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    DropdownMenu(
                                        expanded = showSoundMenu,
                                        onDismissRequest = { showSoundMenu = false }
                                    ) {
                                        deviceSoundOptions.forEach { opt ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = opt.title,
                                                        style = MaterialTheme.typography.labelLarge.copy(
                                                            color = if (opt.uriString == normalNotificationSoundUri) {
                                                                palette.primaryText
                                                            } else {
                                                                palette.textPrimary
                                                            }
                                                        )
                                                    )
                                                },
                                                onClick = {
                                                    viewModel.setNormalNotificationSoundUri(context, opt.uriString, opt.title)
                                                    showSoundMenu = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            VibrationStyleSelector(
                                title = "Normal Deadline Vibration",
                                selected = normalVibrationStyle,
                                onSelect = { style ->
                                    viewModel.setNormalVibrationStyle(style)
                                    SilentModeSoundPlayer.vibrateWithStyle(context, style, isEmergency = false, forcePreview = true)
                                }
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Play in Silent / Vibrate",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f).padding(end = 10.dp)
                                )
                                NotitiaSwitch(
                                checked = normalSoundInSilentEnabled,
                                onCheckedChange = { viewModel.setNormalSoundInSilentEnabled(it) },
                                checkedTrackColor = palette.primary
                            )
                            }

                            MinimalTonalButton(
                                text = "Test Normal Reminder & Sound",
                                onClick = {
                                    triggerTestNormalNotification(
                                        context = context,
                                        soundSelection = normalNotificationSoundUri,
                                        vibrationStyle = normalVibrationStyle,
                                        soundInSilent = normalSoundInSilentEnabled,
                                        leadHours = reminderLeadHours
                                    )
                                },
                                containerColor = palette.primarySoft,
                                contentColor = palette.primaryText,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))

                    // Emergency Assignment Alert Toggle + Custom Hours + Sound Test
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = "Emergency ${DeadlineReminderScheduler.formatHoursCompact(emergencyAlertHours)} Assignment Alert",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Sends an emergency notification when an assignment is ${DeadlineReminderScheduler.formatDurationPhrase(emergencyAlertHours)} before its submission deadline, and it hasn't been marked as completed.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            NotitiaSwitch(
                                checked = emergencyAlertEnabled,
                                onCheckedChange = { viewModel.setEmergencyAlertEnabled(it) },
                                checkedTrackColor = palette.danger
                            )
                        }
                        if (emergencyAlertEnabled) {
                            val emergencyPresets = listOf(0.5f, 1f, 2f, 3f, 6f)
                            val isEmergencyCustom = emergencyPresets.none { abs(it - emergencyAlertHours) < 0.005f }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                emergencyPresets.forEach { h ->
                                    MinimalFilterPill(
                                        label = DeadlineReminderScheduler.formatHoursCompact(h),
                                        selected = abs(emergencyAlertHours - h) < 0.005f,
                                        onClick = { viewModel.setEmergencyAlertHours(h) }
                                    )
                                }
                                MinimalFilterPill(
                                    label = if (isEmergencyCustom) "Custom (${DeadlineReminderScheduler.formatHoursCompact(emergencyAlertHours)})" else "Custom",
                                    selected = isEmergencyCustom,
                                    onClick = { showCustomEmergencyHoursDialog = true }
                                )
                            }
                            VibrationStyleSelector(
                                title = "Emergency Alert Vibration",
                                selected = emergencyVibrationStyle,
                                onSelect = { style ->
                                    viewModel.setEmergencyVibrationStyle(style)
                                    SilentModeSoundPlayer.vibrateWithStyle(context, style, isEmergency = true, forcePreview = true)
                                }
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Play in Silent / Vibrate",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f).padding(end = 10.dp)
                                )
                                NotitiaSwitch(
                                checked = emergencySoundInSilentEnabled,
                                onCheckedChange = { viewModel.setEmergencySoundInSilentEnabled(it) },
                                checkedTrackColor = palette.danger
                            )
                            }
                            MinimalTonalButton(
                                text = "Test Emergency Notification & Sound",
                                onClick = {
                                    triggerTestEmergencyNotification(
                                        context = context,
                                        soundInSilent = emergencySoundInSilentEnabled,
                                        emergencyHours = emergencyAlertHours,
                                        vibrationStyle = emergencyVibrationStyle
                                    )
                                },
                                containerColor = palette.dangerSoft,
                                contentColor = palette.danger,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))

                    // Class Cancelled (Current Day) Alert Toggle + Sound Test
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = "Timetable Change Alerts (Today)",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Sends a chime alert when classes are cancelled, moved, or added for today.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            NotitiaSwitch(
                                checked = classCancelledAlertEnabled,
                                onCheckedChange = { viewModel.setClassCancelledAlertEnabled(it) },
                                checkedTrackColor = palette.primary
                            )
                        }
                        if (classCancelledAlertEnabled) {
                            VibrationStyleSelector(
                                title = "Timetable Alert Vibration",
                                selected = timetableVibrationStyle,
                                onSelect = { style ->
                                    viewModel.setTimetableVibrationStyle(style)
                                    SilentModeSoundPlayer.vibrateWithStyle(context, style, isEmergency = false, forcePreview = true)
                                }
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Play in Silent / Vibrate",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f).padding(end = 10.dp)
                                )
                                NotitiaSwitch(
                                checked = timetableSoundInSilentEnabled,
                                onCheckedChange = { viewModel.setTimetableSoundInSilentEnabled(it) },
                                checkedTrackColor = palette.primary
                            )
                            }
                            MinimalTonalButton(
                                text = "Test Timetable Alert Chime",
                                onClick = {
                                    triggerTestClassCancelledNotification(
                                        context = context,
                                        soundInSilent = timetableSoundInSilentEnabled,
                                        vibrationStyle = timetableVibrationStyle
                                    )
                                },
                                containerColor = palette.primarySoft,
                                contentColor = palette.primaryText,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))

                    // Silent 6 AM Morning Bring Copies / Laptop Reminders
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                text = "6 AM Necessities Reminder",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Sends a silent notification for viewing before class to check for any items such as lab manuals, records, copies or laptops to bring on that day",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        NotitiaSwitch(
                                checked = morningBringReminderEnabled,
                                onCheckedChange = { viewModel.setMorningBringReminderEnabled(it) },
                                checkedTrackColor = palette.primary
                            )
                    }

                    HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))

                    // Live Lock Screen / Auto-Detected Brand Capsule Progress Bar
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val brandMode = detectedPhoneBrand.preferredMode
                        val isBrandModeActive = liveProgressDisplayMode == LiveProgressDisplayMode.NOW_BAR ||
                            liveProgressDisplayMode == LiveProgressDisplayMode.DYNAMIC_ISLAND
                        val activeDesc = when {
                            liveProgressDisplayMode == LiveProgressDisplayMode.OFF -> LiveProgressDisplayMode.OFF.description
                            liveProgressDisplayMode == LiveProgressDisplayMode.LOCK_SCREEN -> LiveProgressDisplayMode.LOCK_SCREEN.description
                            else -> detectedPhoneBrand.featureDescription
                        }
                        Text(
                            text = "Lock Screen & ${detectedPhoneBrand.featureLabel}",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = activeDesc,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MinimalFilterPill(
                                label = "Off",
                                selected = liveProgressDisplayMode == LiveProgressDisplayMode.OFF,
                                onClick = { viewModel.setLiveProgressDisplayMode(context, LiveProgressDisplayMode.OFF) }
                            )
                            MinimalFilterPill(
                                label = "Lock Screen",
                                selected = liveProgressDisplayMode == LiveProgressDisplayMode.LOCK_SCREEN,
                                onClick = { viewModel.setLiveProgressDisplayMode(context, LiveProgressDisplayMode.LOCK_SCREEN) }
                            )
                            MinimalFilterPill(
                                label = detectedPhoneBrand.featureLabel,
                                selected = isBrandModeActive,
                                onClick = { viewModel.setLiveProgressDisplayMode(context, brandMode) }
                            )
                        }
                        if (isBrandModeActive) {
                            if (android.os.Build.VERSION.SDK_INT >= 36) {
                                Text(
                                    text = if (promotedAllowed) {
                                        "Live Notifications permission granted for ${detectedPhoneBrand.featureLabel}."
                                    } else {
                                        "Allow Live Notifications for Notitia so it can appear in ${detectedPhoneBrand.featureLabel}."
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        color = if (promotedAllowed) palette.success else palette.textSecondary
                                    )
                                )
                            }
                            MinimalTonalButton(
                                text = if (promotedAllowed) "Live Notifications Settings" else "Enable Live Notifications",
                                onClick = {
                                    LiveProgressNotifier.openPromotedNotificationSettings(context)
                                },
                                containerColor = if (promotedAllowed) palette.successSoft else palette.primarySoft,
                                contentColor = if (promotedAllowed) palette.success else palette.primaryText,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))

                    // Auto Silent / Vibrate during classes (restores Sound on breaks & after college)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = "Auto Silent / Vibrate During Classes",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Switches your phone during active classes based on your timetable and returns to Sound on breaks, free/cancelled hours, holidays, and after classes end.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            NotitiaSwitch(
                                checked = autoClassRingerEnabled,
                                onCheckedChange = { viewModel.setAutoClassRingerEnabled(context, it) },
                                checkedTrackColor = palette.primary
                            )
                        }
                        if (autoClassRingerEnabled) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AutoClassRingerMode.entries.forEach { mode ->
                                    MinimalFilterPill(
                                        label = mode.label,
                                        selected = autoClassRingerMode == mode,
                                        borderless = true,
                                        onClick = { viewModel.setAutoClassRingerMode(context, mode) }
                                    )
                                }
                            }
                            if (autoClassRingerMode == AutoClassRingerMode.SILENT && !dndPolicyGranted) {
                                Text(
                                    text = "Do Not Disturb access is needed so Notitia can switch into and out of Silent mode.",
                                    style = MaterialTheme.typography.bodySmall.copy(color = palette.textSecondary)
                                )
                                MinimalTonalButton(
                                    text = "Allow Do Not Disturb Access",
                                    onClick = {
                                        runCatching {
                                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                                        }
                                    },
                                    containerColor = palette.primarySoft,
                                    contentColor = palette.primaryText,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))

                    // Vibrate When Class Ends
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = "Vibrate When Class Ends",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Vibrates once as each class finishes (briefly lifts Silent if another class starts right away, or switches to Sound on breaks).",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            NotitiaSwitch(
                                checked = classEndVibrationEnabled,
                                onCheckedChange = { viewModel.setClassEndVibrationEnabled(context, it) },
                                checkedTrackColor = palette.primary
                            )
                        }
                        if (classEndVibrationEnabled) {
                            VibrationStyleSelector(
                                title = "Class End Vibration",
                                selected = classEndVibrationStyle,
                                onSelect = { style ->
                                    viewModel.setClassEndVibrationStyle(style)
                                    SilentModeSoundPlayer.vibrateWithStyle(context, style, isEmergency = false, forcePreview = true)
                                }
                            )
                        }
                    }

                    HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))

                    // Class End Sound (sound only, no notification) + Final Class Over Sound + Silent/Vibrate Override
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = "Class End Sound",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Play a sound when a class finishes (no notification). Defaults to Revecho, or Reverbercho when all classes are over.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            NotitiaSwitch(
                                checked = classEndNotificationEnabled,
                                onCheckedChange = { viewModel.setClassEndNotificationEnabled(context, it) },
                                checkedTrackColor = palette.primary
                            )
                        }
                        if (classEndNotificationEnabled) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Period Over Sound",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                val endSoundLabel = SilentModeSoundPlayer.resolveClassEndSoundLabel(
                                    classEndSoundUri,
                                    classEndSoundOptions
                                )
                                Box {
                                    MinimalTonalButton(
                                        text = endSoundLabel,
                                        onClick = { showClassEndSoundMenu = true },
                                        containerColor = palette.primarySoft,
                                        contentColor = palette.primaryText,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    DropdownMenu(
                                        expanded = showClassEndSoundMenu,
                                        onDismissRequest = { showClassEndSoundMenu = false }
                                    ) {
                                        classEndSoundOptions.forEach { opt ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = opt.title,
                                                        style = MaterialTheme.typography.labelLarge.copy(
                                                            color = if (opt.uriString == classEndSoundUri) {
                                                                palette.primaryText
                                                            } else {
                                                                palette.textPrimary
                                                            }
                                                        )
                                                    )
                                                },
                                                onClick = {
                                                    viewModel.setClassEndSoundUri(context, opt.uriString, opt.title)
                                                    showClassEndSoundMenu = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                    Text(
                                        text = "Final Class Over Sound",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    Text(
                                        text = "Plays when all classes are over for the day (uses the same Class End settings).",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                NotitiaSwitch(
                                    checked = finalClassEndSoundEnabled,
                                    onCheckedChange = { viewModel.setFinalClassEndSoundEnabled(context, it) },
                                    checkedTrackColor = palette.primary
                                )
                            }
                            if (finalClassEndSoundEnabled) {
                                val finalEndSoundLabel = SilentModeSoundPlayer.resolveFinalClassEndSoundLabel(
                                    finalClassEndSoundUri,
                                    finalClassEndSoundOptions
                                )
                                Box {
                                    MinimalTonalButton(
                                        text = finalEndSoundLabel,
                                        onClick = { showFinalClassEndSoundMenu = true },
                                        containerColor = palette.primarySoft,
                                        contentColor = palette.primaryText,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    DropdownMenu(
                                        expanded = showFinalClassEndSoundMenu,
                                        onDismissRequest = { showFinalClassEndSoundMenu = false }
                                    ) {
                                        finalClassEndSoundOptions.forEach { opt ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = opt.title,
                                                        style = MaterialTheme.typography.labelLarge.copy(
                                                            color = if (opt.uriString == finalClassEndSoundUri) {
                                                                palette.primaryText
                                                            } else {
                                                                palette.textPrimary
                                                            }
                                                        )
                                                    )
                                                },
                                                onClick = {
                                                    viewModel.setFinalClassEndSoundUri(context, opt.uriString, opt.title)
                                                    showFinalClassEndSoundMenu = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Play in Silent / Vibrate",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f).padding(end = 10.dp)
                                )
                                NotitiaSwitch(
                                    checked = classEndSoundInSilentEnabled,
                                    onCheckedChange = { viewModel.setClassEndSoundInSilentEnabled(it) },
                                    checkedTrackColor = palette.primary
                                )
                            }
                            MinimalTonalButton(
                                text = "Test Class End Sound",
                                onClick = {
                                    if (classEndVibrationEnabled) {
                                        SilentModeSoundPlayer.vibrateWithStyle(context, classEndVibrationStyle, isEmergency = false, forcePreview = true)
                                    }
                                    ClassRingerScheduler.playClassEndSound(
                                        context = context,
                                        soundSelection = classEndSoundUri,
                                        soundInSilent = classEndSoundInSilentEnabled,
                                        isFinalClassOver = false
                                    )
                                },
                                containerColor = palette.primarySoft,
                                contentColor = palette.primaryText,
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (finalClassEndSoundEnabled) {
                                MinimalTonalButton(
                                    text = "Test Final Class Over Sound",
                                    onClick = {
                                        if (classEndVibrationEnabled) {
                                            SilentModeSoundPlayer.vibrateWithStyle(context, classEndVibrationStyle, isEmergency = false, forcePreview = true)
                                        }
                                        ClassRingerScheduler.playClassEndSound(
                                            context = context,
                                            soundSelection = finalClassEndSoundUri,
                                            soundInSilent = classEndSoundInSilentEnabled,
                                            isFinalClassOver = true
                                        )
                                    },
                                    containerColor = palette.primarySoft,
                                    contentColor = palette.primaryText,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        }

        item { SettingsSectionDivider(palette.divider) }

        // 3. Permissions Card (below Appearance)
        item(key = "permissions") {
            NotitiaCard(
                color = sectionCardColor("permissions"),
                borderless = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(text = "Permissions", style = MaterialTheme.typography.titleMedium)

                    PermissionRow(
                        title = "WhatsApp Notification Access",
                        subtitle = when {
                            !listenerEnabled -> "Required to read WhatsApp group notifications"
                            !listenerHealth.isConnected -> "Permission granted, but Android paused the listener — toggle access off & on, then tap Rescan below"
                            !listenerHealth.lastStatusNote.isNullOrBlank() -> "Connected · ${listenerHealth.lastStatusNote}"
                            else -> "Connected — listening for watched groups"
                        },
                        isGranted = listenerEnabled && listenerHealth.isConnected,
                        actionLabel = if (listenerEnabled) "Open" else "Enable",
                        onAction = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                            }
                        }
                    )

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))
                        PermissionRow(
                            title = "Assignment Deadline Alerts",
                            subtitle = if (notifPermissionGranted) "Allowed" else "Allow notifications for deadline reminders",
                            isGranted = notifPermissionGranted,
                            actionLabel = if (notifPermissionGranted) "Allowed" else "Allow",
                            onAction = {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        )
                    }

                    HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))
                    PermissionRow(
                        title = "Background Battery Exemption",
                        subtitle = if (batteryIgnored) "Unrestricted background execution" else "Recommended so listener & reminders stay reliable",
                        isGranted = batteryIgnored,
                        actionLabel = if (batteryIgnored) "Done" else "Allow",
                        onAction = {
                            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                            runCatching { context.startActivity(intent) }
                        }
                    )

                    HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))
                    PermissionRow(
                        title = "Do Not Disturb Bypass Access",
                        subtitle = if (dndPolicyGranted) "Allowed for urgent/silent-mode sound overrides" else "Optional: helps alerts ring during Do Not Disturb",
                        isGranted = dndPolicyGranted,
                        actionLabel = if (dndPolicyGranted) "Allowed" else "Allow",
                        onAction = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                            }
                        }
                    )

                    HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))
                    MinimalTonalButton(
                        text = "Rescan Stored WhatsApp Notifications",
                        onClick = { viewModel.rescanWhatsAppNotifications() },
                        containerColor = palette.primarySoft,
                        contentColor = palette.primaryText,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        item { SettingsSectionDivider(palette.divider) }

        // 4. Timetable Hours Editor (ONLY in Settings) & Tools
        item(key = "timetable_tools") {
            NotitiaCard(
                color = sectionCardColor("timetable_tools"),
                borderless = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(text = "Timetable Hours & Tools", style = MaterialTheme.typography.titleMedium)

                    MinimalButton(
                        text = "Modify Timetable Hours",
                        onClick = { showModifyHourDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MinimalTonalButton(
                            text = "Export JSON",
                            onClick = { viewModel.loadExportJson() },
                            modifier = Modifier.weight(1f)
                        )
                        MinimalTonalButton(
                            text = "Import JSON",
                            onClick = { showImportDialog = true },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MinimalTonalButton(
                            text = "Reset Default",
                            onClick = { viewModel.resetTimetableToDefault() },
                            containerColor = palette.dangerSoft,
                            contentColor = palette.danger,
                            modifier = Modifier.weight(1f)
                        )
                        MinimalTonalButton(
                            text = "Test Classifier",
                            onClick = { showSimulatorDialog = true },
                            containerColor = palette.primarySoft,
                            contentColor = palette.primaryText,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        item { SettingsSectionDivider(palette.divider) }

        // 5. Class Batch Selector at the bottom of Settings (isolated timetable + messages per batch)
        item(key = "profile_batch") {
            NotitiaCard(
                color = sectionCardColor("profile_batch"),
                borderless = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Class Batch · ${selectedBatch.className} (${selectedBatch.defaultRoom})",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Each batch keeps its own fresh timetable, messages, and deadlines.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CseBatch.entries.forEach { batch ->
                            MinimalFilterPill(
                                label = batch.label,
                                selected = selectedBatch == batch,
                                onClick = { viewModel.setSelectedBatch(batch) }
                            )
                        }
                    }

                    HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))

                    var nameDraft by remember(userName) { mutableStateOf(userName) }
                    Text(
                        text = "Your Name",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = if (userName.isNotBlank()) {
                            "Active: $userName · Messages tagging or mentioning your name appear in Important to You"
                        } else {
                            "Enter your name so @tags or messages mentioning you stand out"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NotitiaTextField(
                            value = nameDraft,
                            onValueChange = { nameDraft = it },
                            label = { Text("Name (e.g. Karan)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        MinimalTonalButton(
                            text = "Save Name",
                            onClick = { viewModel.setUserNameInput(nameDraft) },
                            containerColor = palette.primarySoft,
                            contentColor = palette.primaryText
                        )
                    }

                    HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))

                    var rollDraft by remember(userRollCode, userRollNumber) {
                        mutableStateOf(userRollCode ?: userRollNumber?.toString().orEmpty())
                    }
                    val (personalBatchFromRoll, parsedPersonalRoll) = remember(userRollCode, userRollNumber) {
                        RollNumberMatcher.normalizeUserRollInput(userRollCode ?: userRollNumber?.toString().orEmpty())
                    }
                    Text(
                        text = "Roll Number",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = when {
                            userRollCode != null && personalBatchFromRoll != null ->
                                "Active: $userRollCode (Batch $personalBatchFromRoll · AM.SC.U4CSE25$userRollCode)"
                            userRollNumber != null ->
                                "Active: Roll $userRollNumber (enter 3-digit code e.g. 123 / 212 to include your personal batch digit)"
                            else -> "Enter your roll no (e.g. 123 or 212)"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NotitiaTextField(
                            value = rollDraft,
                            onValueChange = { raw ->
                                if (raw.length <= 5 && raw.all { it.isDigit() }) {
                                    rollDraft = raw
                                }
                            },
                            label = { Text("Roll No. (e.g. 123)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        MinimalTonalButton(
                            text = "Save Roll",
                            onClick = { viewModel.setUserRollNumberInput(rollDraft) },
                            containerColor = palette.primarySoft,
                            contentColor = palette.primaryText
                        )
                    }
                }
            }
        }

        item { SettingsSectionDivider(palette.divider) }

        // Privacy & Internet Access (blocks all internet connections, including GitHub update checks)
        item(key = "cut_internet_access") {
            NotitiaCard(
                color = sectionCardColor("cut_internet_access"),
                borderless = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "Cut Internet Access",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (cutInternetAccess) {
                                    "Offline mode active — all internet access is blocked, including automatic and manual GitHub update checks."
                                } else {
                                    "All message processing already happens locally on your phone. Turn this on to block even GitHub update checks (turn it off temporarily to update)."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (cutInternetAccess) palette.primaryText else palette.textSecondary
                            )
                        }
                        NotitiaSwitch(
                            checked = cutInternetAccess,
                            onCheckedChange = { enabled ->
                                viewModel.setCutInternetAccess(context, enabled)
                            }
                        )
                    }
                }
            }
        }

        item { SettingsSectionDivider(palette.divider) }

        // App Updates (checks GitHub Releases for Cealde/notitia and installs in-app)
        item(key = "app_updates") {
            val updateScope = rememberCoroutineScope()
            val installState by AppUpdateInstaller.state.collectAsStateWithLifecycle()
            var isCheckingUpdate by remember { mutableStateOf(false) }
            var updateStatus by remember { mutableStateOf("Checks GitHub (${AppUpdateChecker.REPO_OWNER}/${AppUpdateChecker.REPO_NAME}) automatically.") }
            var foundUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }

            val isDownloading = installState is UpdateInstallState.Downloading
            val isNeedsPerm = installState is UpdateInstallState.NeedsInstallPermission
            val isReadyToInstall = installState is UpdateInstallState.ReadyToInstall
            val isFailedInstall = installState is UpdateInstallState.Failed

            NotitiaCard(
                color = sectionCardColor("app_updates"),
                borderless = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "App Updates · v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                text = "Update Notifications",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Notify when a new Notitia release is detected (uses default notification behavior; stays quiet in silent/vibrate).",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        NotitiaSwitch(
                            checked = updateNotificationsEnabled,
                            onCheckedChange = { viewModel.setUpdateNotificationsEnabled(it) }
                        )
                    }
                    HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))
                    Text(
                        text = when {
                            cutInternetAccess -> "Internet access is cut off above. Turn off Cut Internet Access to check for or download updates."
                            installState is UpdateInstallState.Downloading -> {
                                val dl = installState as UpdateInstallState.Downloading
                                val sizeText = if (dl.totalBytes > 0L) {
                                    "${AppUpdateInstaller.formatBytesMb(dl.bytesRead)} / ${AppUpdateInstaller.formatBytesMb(dl.totalBytes)}"
                                } else {
                                    AppUpdateInstaller.formatBytesMb(dl.bytesRead)
                                }
                                "Downloading ${dl.tagName}… ${dl.progressPercent?.let { "$it% · " }.orEmpty()}$sizeText"
                            }
                            installState is UpdateInstallState.NeedsInstallPermission ->
                                "Allow \"Install unknown apps\" for Notitia to finish installing ${(installState as UpdateInstallState.NeedsInstallPermission).tagName}."
                            installState is UpdateInstallState.ReadyToInstall ->
                                "${(installState as UpdateInstallState.ReadyToInstall).tagName} downloaded and verified. Tap Install Update to finish."
                            installState is UpdateInstallState.Failed ->
                                (installState as UpdateInstallState.Failed).message
                            else -> updateStatus
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                    if (installState is UpdateInstallState.Downloading) {
                        val pct = (installState as UpdateInstallState.Downloading).progressPercent
                        if (pct != null) {
                            LinearProgressIndicator(
                                progress = { pct / 100f },
                                color = palette.primary,
                                trackColor = palette.primarySoft,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            LinearProgressIndicator(
                                color = palette.primary,
                                trackColor = palette.primarySoft,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MinimalButton(
                            text = when {
                                cutInternetAccess -> "Internet Off"
                                isDownloading -> "Cancel"
                                isNeedsPerm -> "Allow Install"
                                isReadyToInstall -> "Install Update"
                                isCheckingUpdate -> "Checking…"
                                foundUpdate != null && foundUpdate!!.apkDownloadUrl != null -> "Install ${foundUpdate!!.tagName}"
                                foundUpdate != null -> "Open ${foundUpdate!!.tagName}"
                                else -> "Check for Updates"
                            },
                            enabled = !cutInternetAccess && !isCheckingUpdate,
                            onClick = {
                                when {
                                    isDownloading -> AppUpdateInstaller.cancelDownload()
                                    isNeedsPerm -> AppUpdateInstaller.openInstallPermissionSettings(context)
                                    isReadyToInstall -> AppUpdateInstaller.installExistingApk(context)
                                    foundUpdate != null -> {
                                        val existing = foundUpdate!!
                                        if (existing.apkDownloadUrl != null) {
                                            AppUpdateInstaller.startDownloadAndInstall(context, existing)
                                        } else {
                                            AppUpdateChecker.openUpdateUrl(context, existing)
                                        }
                                    }
                                    else -> {
                                        AppUpdateInstaller.resetState()
                                        isCheckingUpdate = true
                                        updateStatus = "Checking GitHub for updates…"
                                        updateScope.launch {
                                            when (val res = AppUpdateChecker.checkForUpdate()) {
                                                is UpdateCheckResult.UpdateAvailable -> {
                                                    foundUpdate = res.info
                                                    updateStatus = "Update ${res.info.tagName} is available!"
                                                }
                                                is UpdateCheckResult.UpToDate -> {
                                                    foundUpdate = null
                                                    updateStatus = "You're up to date (v${res.currentVersion})."
                                                }
                                                is UpdateCheckResult.NoReleasesYet -> {
                                                    foundUpdate = null
                                                    updateStatus = "No releases published on GitHub yet."
                                                }
                                                is UpdateCheckResult.InternetBlocked -> {
                                                    foundUpdate = null
                                                    updateStatus = "Internet access is cut off. Turn off Cut Internet Access to check for updates."
                                                }
                                                is UpdateCheckResult.Error -> {
                                                    foundUpdate = null
                                                    updateStatus = res.message
                                                }
                                            }
                                            isCheckingUpdate = false
                                        }
                                    }
                                }
                            }
                        )
                        MinimalTonalButton(
                            text = if (isFailedInstall && foundUpdate != null) "Browser" else "Releases",
                            enabled = !cutInternetAccess,
                            onClick = {
                                val existing = foundUpdate
                                if (isFailedInstall && existing != null) {
                                    AppUpdateInstaller.resetState()
                                    AppUpdateChecker.openUpdateUrl(context, existing)
                                } else {
                                    AppUpdateChecker.openReleasesPage(context)
                                }
                            }
                        )
                    }
                    MinimalTonalButton(
                        text = "What's New / Changelog (v${BuildConfig.VERSION_NAME})",
                        onClick = onShowChangelog,
                        containerColor = palette.primarySoft,
                        contentColor = palette.primaryText,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        item { SettingsSectionDivider(palette.divider) }

        // Complete Bottom: Separate Pixel Art Appearance section (pixel font + icons preview)
        item(key = "pixel_art") {
            NotitiaCard(
                color = sectionCardColor("pixel_art"),
                borderless = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                text = "Pixel Art Appearance",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = MonocraftPixelFont
                                )
                            )
                            Text(
                                text = "Switches the entire app to a hand drawn pixel art style, with variants for every icon, buttons and more!",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = MonocraftPixelFont
                                )
                            )
                        }
                        PixelSwitch(
                            checked = pixelArtMode,
                            onCheckedChange = { enabled ->
                                viewModel.setPixelArtMode(enabled)
                                AppIconSwitcher.scheduleLauncherIconSync(context, enabled)
                            },
                            checkedTrackColor = palette.primary,
                            uncheckedTrackColor = palette.surfaceMuted,
                            checkedThumbColor = palette.onPrimary,
                            uncheckedThumbColor = palette.textSecondary
                        )
                    }

                    // Live theme-recolored sprite sheet preview (always crisp nearest-neighbor)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(
                            R.drawable.pixel_icon_timetable to "Timetable",
                            R.drawable.pixel_icon_feed to "Feed",
                            R.drawable.pixel_icon_tasks to "Tasks",
                            R.drawable.pixel_icon_calendar to "Calendar",
                            R.drawable.pixel_icon_settings to "Settings"
                        ).forEach { (resId, desc) ->
                            PixelIcon(
                                resId = resId,
                                contentDescription = desc,
                                tint = palette.primaryText,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    ScrollToTopButton(
        visible = showSettingsScrollTop,
        onClick = {
            settingsScope.launch { listState.smoothScrollToTop() }
        },
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(bottom = 92.dp)
    )
    }

    if (showCustomHoursDialog) {
        CustomReminderHoursDialog(
            initialHours = reminderLeadHours,
            onDismiss = { showCustomHoursDialog = false },
            onConfirm = { h ->
                viewModel.setReminderLeadHours(h)
                showCustomHoursDialog = false
            }
        )
    }

    if (showCustomEmergencyHoursDialog) {
        CustomReminderHoursDialog(
            initialHours = emergencyAlertHours,
            titleText = "Custom Emergency Alert Timing",
            maxHours = 72,
            onDismiss = { showCustomEmergencyHoursDialog = false },
            onConfirm = { h ->
                viewModel.setEmergencyAlertHours(h)
                showCustomEmergencyHoursDialog = false
            }
        )
    }

    if (showModifyHourDialog) {
        ModifyTimetableHourDialog(
            slots = timetableSlots,
            onDismiss = { showModifyHourDialog = false },
            onSave = { day, period, span, code, title, room, color, isBreak ->
                viewModel.modifyTimetableHour(day, period, span, code, title, room, color, isBreak)
                showModifyHourDialog = false
            }
        )
    }

    if (showAddGroupDialog) {
        AddGroupDialog(
            onDismiss = { showAddGroupDialog = false },
            onAdd = { name, subject ->
                viewModel.addManualGroup(name, subject)
                showAddGroupDialog = false
            }
        )
    }

    val currentExport = exportedJson
    if (currentExport != null) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissExportJson() },
            containerColor = palette.surface,
            title = { Text("Timetable JSON", style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    text = currentExport,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .height(260.dp)
                        .verticalScroll(rememberScrollState())
                )
            },
            confirmButton = {
                MinimalButton(
                    text = "Copy JSON",
                    onClick = {
                        clipboard.setText(AnnotatedString(currentExport))
                        viewModel.dismissExportJson()
                    }
                )
            },
            dismissButton = {
                MinimalTextButton(
                    text = "Close",
                    onClick = { viewModel.dismissExportJson() },
                    contentColor = palette.textSecondary
                )
            }
        )
    }

    if (showImportDialog) {
        var jsonInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            containerColor = palette.surface,
            title = { Text("Import Timetable JSON", style = MaterialTheme.typography.titleMedium) },
            text = {
                NotitiaTextField(
                    value = jsonInput,
                    onValueChange = { jsonInput = it },
                    label = { Text("Paste JSON") },
                    minLines = 5,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                MinimalButton(
                    text = "Import",
                    enabled = jsonInput.isNotBlank(),
                    onClick = {
                        viewModel.importTimetableJson(jsonInput)
                        showImportDialog = false
                    }
                )
            },
            dismissButton = {
                MinimalTextButton(
                    text = "Cancel",
                    onClick = { showImportDialog = false },
                    contentColor = palette.textSecondary
                )
            }
        )
    }

    if (showSimulatorDialog) {
        SimulateMessageDialog(
            onDismiss = { showSimulatorDialog = false },
            onSend = { group, sender, text ->
                viewModel.simulateIncomingMessage(group, sender, text)
                showSimulatorDialog = false
            }
        )
    }
}

@Composable
private fun SettingsSectionDivider(color: androidx.compose.ui.graphics.Color) {
    HorizontalDivider(
        thickness = 0.8.dp,
        color = color.copy(alpha = 0.55f),
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp)
    )
}

@Composable
private fun CustomReminderHoursDialog(
    initialHours: Float,
    titleText: String = "Custom Reminder Lead Time",
    maxHours: Int = 168,
    onDismiss: () -> Unit,
    onConfirm: (Float) -> Unit
) {
    val palette = NotitiaColors.current
    var text by remember { mutableStateOf(DeadlineReminderScheduler.formatHoursNumber(initialHours)) }
    val parsed = text.toFloatOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text(titleText, style = MaterialTheme.typography.titleMedium) },
        text = {
            NotitiaTextField(
                value = text,
                onValueChange = { input -> text = filterSettingsDecimalInput(input) },
                label = { Text("Hours before deadline (e.g. 0.5 = 30m, max $maxHours)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            MinimalButton(
                text = "Save",
                enabled = parsed != null && parsed >= 0.02f && parsed <= maxHours.toFloat(),
                onClick = { parsed?.let(onConfirm) }
            )
        },
        dismissButton = {
            MinimalTextButton(
                text = "Cancel",
                onClick = onDismiss,
                contentColor = palette.textSecondary
            )
        }
    )
}

@Composable
private fun ModifyTimetableHourDialog(
    slots: List<TimetableSlotEntity>,
    onDismiss: () -> Unit,
    onSave: (
        dayOfWeek: String,
        startPeriod: Int,
        span: Int,
        subjectCode: String,
        title: String,
        room: String,
        colorHex: String,
        isBreak: Boolean
    ) -> Unit
) {
    val palette = NotitiaColors.current
    val days = listOf("MON", "TUE", "WED", "THU", "FRI")
    var selectedDay by remember { mutableStateOf("MON") }
    var selectedPeriod by remember { mutableIntStateOf(1) }

    val matchingSlot = remember(slots, selectedDay, selectedPeriod) {
        slots.firstOrNull {
            it.dayOfWeek == selectedDay &&
                selectedPeriod >= it.startPeriod &&
                selectedPeriod < it.startPeriod + it.span
        }
    }

    var span by remember(selectedDay, selectedPeriod, matchingSlot?.id) {
        mutableIntStateOf(matchingSlot?.span ?: 1)
    }
    var subjectCode by remember(selectedDay, selectedPeriod, matchingSlot?.id) {
        mutableStateOf(matchingSlot?.subjectCode ?: "")
    }
    var title by remember(selectedDay, selectedPeriod, matchingSlot?.id) {
        mutableStateOf(matchingSlot?.title ?: "")
    }
    var room by remember(selectedDay, selectedPeriod, matchingSlot?.id) {
        mutableStateOf(matchingSlot?.room ?: "")
    }
    var colorHex by remember(selectedDay, selectedPeriod, matchingSlot?.id) {
        mutableStateOf(matchingSlot?.colorHex ?: "#9799CA")
    }
    var isBreak by remember(selectedDay, selectedPeriod, matchingSlot?.id) {
        mutableStateOf(matchingSlot?.isBreak ?: false)
    }

    val colorChoices = listOf(
        "#7ED932", "#C7F0C7", "#A3E4FA", "#2DF5F5",
        "#EBE87D", "#EDE600", "#9799CA", "#E15554", "#E1BC29"
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("Modify Timetable Hours", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Day", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    days.forEach { d ->
                        MinimalFilterPill(
                            label = d,
                            selected = selectedDay == d,
                            onClick = { selectedDay = d }
                        )
                    }
                }

                Text("Period", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    (1..9).forEach { p ->
                        MinimalFilterPill(
                            label = "P$p",
                            selected = selectedPeriod == p,
                            onClick = { selectedPeriod = p }
                        )
                    }
                }

                Text("Duration (Hours / Span)", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1, 2, 3).forEach { s ->
                        if (selectedPeriod + s - 1 <= 9) {
                            MinimalFilterPill(
                                label = "${s}h",
                                selected = span == s,
                                onClick = { span = s }
                            )
                        }
                    }
                }

                NotitiaTextField(
                    value = subjectCode,
                    onValueChange = { subjectCode = it },
                    label = { Text("Subject Code (e.g. 23CSE214)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                NotitiaTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Subject Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                NotitiaTextField(
                    value = room,
                    onValueChange = { room = it },
                    label = { Text("Room") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = isBreak, onCheckedChange = { isBreak = it })
                    Text("Mark as Break (LB)", style = MaterialTheme.typography.bodySmall)
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    colorChoices.forEach { hex ->
                        val parsed = parseHexColor(hex, palette.surfaceSubtle)
                        val selected = colorHex.equals(hex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(parsed)
                                .clickable { colorHex = hex },
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(palette.textPrimary)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            MinimalButton(
                text = "Save Hour",
                enabled = subjectCode.isNotBlank() || title.isNotBlank(),
                onClick = {
                    onSave(selectedDay, selectedPeriod, span, subjectCode, title, room, colorHex, isBreak)
                }
            )
        },
        dismissButton = {
            MinimalTextButton(
                text = "Cancel",
                onClick = onDismiss,
                contentColor = palette.textSecondary
            )
        }
    )
}

@Composable
private fun ThemeSwatchButton(
    mode: ThemeMode,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = NotitiaColors.current
    val isPixel = LocalPixelArtMode.current
    val (colorA, colorB) = themeSwatchColors(mode)
    val shape = RoundedCornerShape(if (isPixel) 0.dp else 14.dp)
    val borderColor = if (selected) palette.primaryText else palette.divider.copy(alpha = 0.7f)
    val borderWidth = if (selected) 2.dp else 1.dp

    val diagModifier = Modifier
        .drawBehind {
            val w = size.width
            val h = size.height
            if (isPixel) {
                // Draw stepped 2.dp pixel blocks along the diagonal for a crisp retro pixel edge
                val px = 2.dp.toPx().coerceAtLeast(2f)
                var y = 0f
                while (y < h) {
                    val rowHeight = minOf(px, h - y)
                    val t = ((y + rowHeight * 0.5f) / h).coerceIn(0f, 1f)
                    val rawSplitX = w * (1f - t)
                    val splitX = (kotlin.math.round(rawSplitX / px) * px).coerceIn(0f, w)
                    if (splitX > 0f) {
                        drawRect(
                            color = colorA,
                            topLeft = androidx.compose.ui.geometry.Offset(0f, y),
                            size = androidx.compose.ui.geometry.Size(splitX, rowHeight)
                        )
                    }
                    if (splitX < w) {
                        drawRect(
                            color = colorB,
                            topLeft = androidx.compose.ui.geometry.Offset(splitX, y),
                            size = androidx.compose.ui.geometry.Size(w - splitX, rowHeight)
                        )
                    }
                    y += px
                }
            } else {
                val pathA = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(w, 0f)
                    lineTo(0f, h)
                    close()
                }
                val pathB = Path().apply {
                    moveTo(w, 0f)
                    lineTo(w, h)
                    lineTo(0f, h)
                    close()
                }
                drawPath(pathA, color = colorA)
                drawPath(pathB, color = colorB)
            }
        }

    val labelBg = if (selected) Color.Black.copy(alpha = 0.68f) else Color.Black.copy(alpha = 0.50f)

    Box(
        modifier = Modifier
            .clip(shape)
            .then(diagModifier)
            .border(width = borderWidth, color = borderColor, shape = shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = mode.label,
            style = MaterialTheme.typography.labelMedium.copy(
                color = Color.White,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            modifier = Modifier
                .clip(RoundedCornerShape(if (isPixel) 0.dp else 8.dp))
                .background(labelBg)
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
internal fun PermissionRow(
    title: String,
    subtitle: String,
    isGranted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    val palette = NotitiaColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall)
        }
        MinimalTonalButton(
            text = actionLabel,
            onClick = onAction,
            containerColor = if (isGranted) palette.successSoft else palette.primarySoft,
            contentColor = if (isGranted) palette.success else palette.primaryText
        )
    }
}

@Composable
private fun WatchedGroupCard(
    group: WatchedGroupEntity,
    onToggle: (Boolean) -> Unit,
    onMapSubject: (String?) -> Unit,
    onRemove: () -> Unit
) {
    val palette = NotitiaColors.current
    var menuExpanded by remember { mutableStateOf(false) }
    val seenText = remember(group.lastSeenAt) {
        DateTimeFormatter.ofPattern("d MMM, h:mm a")
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(group.lastSeenAt))
    }

    NotitiaCard(
        color = palette.surface,
        cornerRadius = 14.dp,
        borderless = true,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = group.groupName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium)
                    )
                    Text(
                        text = "Last seen: $seenText",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                NotitiaSwitch(
                    checked = group.isEnabled,
                    onCheckedChange = onToggle
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    val subjectLabel = group.mappedSubjectCode?.let {
                        "Subject: $it"
                    } ?: "Subject: Auto-detect (Shared)"
                    MinimalTonalButton(
                        text = subjectLabel,
                        onClick = { menuExpanded = true }
                    )
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Auto-detect (Shared Class Group)") },
                            onClick = {
                                onMapSubject(null)
                                menuExpanded = false
                            }
                        )
                        SubjectMatcher.subjectDisplayNames.forEach { (code, name) ->
                            DropdownMenuItem(
                                text = { Text("$code · $name") },
                                onClick = {
                                    onMapSubject(code)
                                    menuExpanded = false
                                }
                            )
                        }
                    }
                }

                MinimalTextButton(
                    text = "Remove",
                    onClick = onRemove,
                    contentColor = palette.textSecondary
                )
            }
        }
    }
}

@Composable
private fun AddGroupDialog(
    onDismiss: () -> Unit,
    onAdd: (String, String?) -> Unit
) {
    val palette = NotitiaColors.current
    var groupName by remember { mutableStateOf("") }
    var mappedSubject by remember { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("Add WhatsApp Group", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NotitiaTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    label = { Text("Exact WhatsApp Group Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Box {
                    MinimalTonalButton(
                        text = mappedSubject?.let { "Mapped: $it" } ?: "Subject: Auto-detect",
                        onClick = { expanded = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                    DropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Auto-detect (Shared Group)") },
                            onClick = {
                                mappedSubject = null
                                expanded = false
                            }
                        )
                        SubjectMatcher.subjectDisplayNames.forEach { (code, name) ->
                            DropdownMenuItem(
                                text = { Text("$code · $name") },
                                onClick = {
                                    mappedSubject = code
                                    expanded = false
                                }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            MinimalButton(
                text = "Add & Watch",
                enabled = groupName.isNotBlank(),
                onClick = { onAdd(groupName, mappedSubject) }
            )
        },
        dismissButton = {
            MinimalTextButton(
                text = "Cancel",
                onClick = onDismiss,
                contentColor = palette.textSecondary
            )
        }
    )
}

@Composable
private fun SimulateMessageDialog(
    onDismiss: () -> Unit,
    onSend: (group: String, sender: String, text: String) -> Unit
) {
    val palette = NotitiaColors.current
    var group by remember { mutableStateOf("S4 CSE B Official") }
    var sender by remember { mutableStateOf("Class Rep") }
    var text by remember { mutableStateOf("") }

    val presets = listOf(
        "1st, 2nd & 3rd hr cancelled today",
        "COA on 6th hour tomorrow",
        "Probability theory on 3rd hour",
        "Classes cancelled after 10:40",
        "OS lab class till 10:40"
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("Simulate WhatsApp Message", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NotitiaTextField(
                    value = group,
                    onValueChange = { group = it },
                    label = { Text("Group Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                NotitiaTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Message Text") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(text = "Quick Presets", style = MaterialTheme.typography.labelSmall)
                presets.forEach { sample ->
                    MinimalTonalButton(
                        text = sample,
                        onClick = { text = sample },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            MinimalButton(
                text = "Process",
                enabled = text.isNotBlank(),
                onClick = { onSend(group, sender, text) }
            )
        },
        dismissButton = {
            MinimalTextButton(
                text = "Cancel",
                onClick = onDismiss,
                contentColor = palette.textSecondary
            )
        }
    )
}

internal fun isNotificationListenerEnabled(context: Context): Boolean {
    val cn = ComponentName(context, WhatsAppListenerService::class.java).flattenToString()
    val enabledListeners = Settings.Secure.getString(
        context.contentResolver,
        "enabled_notification_listeners"
    ) ?: return false
    return enabledListeners.split(':').any { it.equals(cn, ignoreCase = true) }
}

internal fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

internal fun hasPostNotificationPermission(context: Context): Boolean {
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
}

internal fun hasDndPolicyAccess(context: Context): Boolean {
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
    return nm.isNotificationPolicyAccessGranted
}

private fun filterSettingsDecimalInput(input: String): String {
    val sb = StringBuilder()
    var seenDot = false
    for (ch in input) {
        if (ch.isDigit()) {
            sb.append(ch)
        } else if (ch == '.' && !seenDot) {
            seenDot = true
            sb.append(ch)
        }
        if (sb.length >= 6) break
    }
    return sb.toString()
}

@Composable
private fun VibrationStyleSelector(
    title: String,
    selected: VibrationStyle,
    onSelect: (VibrationStyle) -> Unit
) {
    val palette = NotitiaColors.current
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            text = "$title · ${selected.label}",
            style = MaterialTheme.typography.labelLarge
        )
        Text(
            text = selected.description,
            style = MaterialTheme.typography.bodySmall.copy(color = palette.textSecondary)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            VibrationStyle.entries.forEach { style ->
                MinimalFilterPill(
                    label = style.label,
                    selected = selected == style,
                    onClick = { onSelect(style) }
                )
            }
        }
    }
}

private fun triggerTestNormalNotification(
    context: Context,
    soundSelection: String,
    vibrationStyle: VibrationStyle,
    soundInSilent: Boolean,
    leadHours: Float
) {
    SilentModeSoundPlayer.vibrateWithStyle(context, vibrationStyle, isEmergency = false, forcePreview = true)
    val soundUri = SilentModeSoundPlayer.resolveNormalSoundUri(context, soundSelection)
    if (!hasPostNotificationPermission(context)) {
        if (soundInSilent) {
            SilentModeSoundPlayer.playUriIfEnabledAndSilentOrVibrateSync(context, soundUri, enabled = true)
        }
        return
    }
    if (soundInSilent) {
        SilentModeSoundPlayer.playUriIfEnabledAndSilentOrVibrateSync(context, soundUri, enabled = true)
    }
    val channelId = DeadlineReminderScheduler.ensureNormalDeadlineChannel(context, soundSelection)
    val leadLabel = if (leadHours < 1f) {
        DeadlineReminderScheduler.formatDurationPhrase(leadHours)
    } else {
        DeadlineReminderScheduler.formatHoursCompact(leadHours)
    }
    val body = "23CSE211 · DAA Assignment Submission"
    val contentIntent = DeadlineReminderScheduler.openTabPendingIntent(
        context = context,
        requestCode = 99_000,
        tab = "tasks",
        subTab = "ASSIGNMENTS"
    )
    val notification = NotificationCompat.Builder(context, channelId)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle("Assignment due within $leadLabel · S4 CSE B")
        .setContentText(body)
        .setStyle(NotificationCompat.BigTextStyle().bigText(body))
        .apply { if (soundUri == null) setSilent(true) }
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setAutoCancel(true)
        .setContentIntent(contentIntent)
        .build()

    NotificationManagerCompat.from(context).notify(99_000, notification)
}

private fun triggerTestEmergencyNotification(
    context: Context,
    soundInSilent: Boolean,
    emergencyHours: Float,
    vibrationStyle: VibrationStyle
) {
    SilentModeSoundPlayer.vibrateWithStyle(context, vibrationStyle, isEmergency = true, forcePreview = true)
    if (soundInSilent) {
        SilentModeSoundPlayer.playOnAlarmStreamIfSilentOrVibrate(context, R.raw.emergency_alarm)
    }
    if (!hasPostNotificationPermission(context)) return
    val soundUri = Uri.parse("android.resource://${context.packageName}/raw/emergency_alarm")
    val durationUpper = DeadlineReminderScheduler.formatDurationPhrase(emergencyHours, uppercase = true)
    val body = "OS LAB RECORD SUBMISSION"
    val contentIntent = DeadlineReminderScheduler.openTabPendingIntent(
        context = context,
        requestCode = 99_001,
        tab = "tasks",
        subTab = "ASSIGNMENTS"
    )
    val notification = NotificationCompat.Builder(
        context,
        DeadlineReminderScheduler.EMERGENCY_CHANNEL_ID
    )
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle("ASSIGNMENT DUE IN $durationUpper")
        .setContentText(body)
        .setStyle(NotificationCompat.BigTextStyle().bigText(body))
        .setSound(soundUri)
        .setPriority(NotificationCompat.PRIORITY_MAX)
        .setCategory(NotificationCompat.CATEGORY_ALARM)
        .setAutoCancel(true)
        .setContentIntent(contentIntent)
        .build()

    NotificationManagerCompat.from(context).notify(99_001, notification)
}

private fun triggerTestClassCancelledNotification(
    context: Context,
    soundInSilent: Boolean,
    vibrationStyle: VibrationStyle
) {
    SilentModeSoundPlayer.vibrateWithStyle(context, vibrationStyle, isEmergency = false, forcePreview = true)
    if (soundInSilent) {
        SilentModeSoundPlayer.playOnAlarmStreamIfSilentOrVibrate(context, R.raw.class_cancelled_chime)
    }
    if (!hasPostNotificationPermission(context)) return
    val soundUri = Uri.parse("android.resource://${context.packageName}/raw/class_cancelled_chime")
    val body = "Operating Systems, Probability — 2nd & 4th hr cancelled today"
    val contentIntent = DeadlineReminderScheduler.openTabPendingIntent(
        context = context,
        requestCode = 99_002,
        tab = "timetable"
    )
    val notification = NotificationCompat.Builder(
        context,
        DeadlineReminderScheduler.CLASS_CANCELLED_CHANNEL_ID
    )
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle("Class Cancelled Today · P2, P4")
        .setContentText(body)
        .setStyle(NotificationCompat.BigTextStyle().bigText(body))
        .setSound(soundUri)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setCategory(NotificationCompat.CATEGORY_EVENT)
        .setAutoCancel(true)
        .setContentIntent(contentIntent)
        .build()

    NotificationManagerCompat.from(context).notify(99_002, notification)
}
