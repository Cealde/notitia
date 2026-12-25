package com.notitia.app.ui.navigation

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.notitia.app.domain.reminder.LiveProgressNotifier
import com.notitia.app.ui.screens.PermissionRow
import com.notitia.app.ui.screens.hasDndPolicyAccess
import com.notitia.app.ui.screens.hasPostNotificationPermission
import com.notitia.app.ui.screens.isIgnoringBatteryOptimizations
import com.notitia.app.ui.screens.isNotificationListenerEnabled
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.mutableFloatStateOf
import kotlin.math.roundToInt
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DynamicFeed
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.material3.AlertDialog
import com.notitia.app.domain.reminder.NotitiaNotificationRouter
import com.notitia.app.domain.update.AppUpdateChecker
import com.notitia.app.domain.update.AppUpdateInfo
import com.notitia.app.domain.update.UpdateCheckResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.notitia.app.AppContainer
import com.notitia.app.R
import com.notitia.app.data.preferences.CseBatch
import com.notitia.app.domain.timetable.RollNumberMatcher
import com.notitia.app.ui.components.LocalPixelArtMode
import com.notitia.app.ui.components.PixelIcon
import com.notitia.app.ui.components.pixelNineSliceBackground
import kotlinx.coroutines.launch
import com.notitia.app.ui.components.InAppNotificationCenter
import com.notitia.app.ui.components.MinimalButton
import com.notitia.app.ui.components.NotitiaTextField
import com.notitia.app.ui.components.MinimalFilterPill
import com.notitia.app.ui.components.MinimalTextButton
import com.notitia.app.ui.components.MinimalTonalButton
import com.notitia.app.ui.screens.CalendarScreen
import com.notitia.app.ui.screens.CalendarViewModel
import com.notitia.app.ui.screens.FeedScreen
import com.notitia.app.ui.screens.FeedViewModel
import com.notitia.app.ui.screens.GroupsSettingsScreen
import com.notitia.app.ui.screens.GroupsSettingsViewModel
import com.notitia.app.ui.screens.TasksScreen
import com.notitia.app.ui.screens.TasksViewModel
import com.notitia.app.ui.screens.TimetableScreen
import com.notitia.app.ui.screens.TimetableViewModel
import com.notitia.app.ui.theme.NotitiaColors

sealed class NotitiaRoute(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val pixelIconRes: Int,
    val index: Int
) {
    data object Timetable : NotitiaRoute("timetable", "Time Table", Icons.Outlined.TableChart, R.drawable.pixel_icon_timetable, 0)
    data object Feed : NotitiaRoute("feed", "Feed", Icons.Outlined.DynamicFeed, R.drawable.pixel_icon_feed, 1)
    data object Tasks : NotitiaRoute("tasks", "Tasks", Icons.Outlined.CheckCircle, R.drawable.pixel_icon_tasks, 2)
    data object Calendar : NotitiaRoute("calendar", "Calendar", Icons.Outlined.CalendarMonth, R.drawable.pixel_icon_calendar, 3)
    data object Settings : NotitiaRoute("settings", "Settings", Icons.Outlined.Settings, R.drawable.pixel_icon_settings, 4)
}

@Composable
fun NotitiaAppRoot(
    container: AppContainer,
    initialTab: String? = null,
    tabTrigger: Int = 0
) {
    val palette = NotitiaColors.current
    val navController = rememberNavController()
    val routes = listOf(
        NotitiaRoute.Timetable,
        NotitiaRoute.Feed,
        NotitiaRoute.Tasks,
        NotitiaRoute.Calendar,
        NotitiaRoute.Settings
    )
    val indexByRoute = routes.associate { it.route to it.index }

    fun resolveRouteForTab(tab: String?): NotitiaRoute? = when (tab?.lowercase()) {
        "tasks" -> NotitiaRoute.Tasks
        "calendar" -> NotitiaRoute.Calendar
        "feed" -> NotitiaRoute.Feed
        "groups", "settings" -> NotitiaRoute.Settings
        "timetable" -> NotitiaRoute.Timetable
        else -> null
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val selectedIndex = indexByRoute[currentRoute] ?: 0
    val pendingNav by NotitiaNotificationRouter.pendingNav.collectAsStateWithLifecycle()
    val overlayNotification by InAppNotificationCenter.current.collectAsStateWithLifecycle()
    val hasChosenBatch by container.userPreferences.hasChosenBatch.collectAsStateWithLifecycle(initialValue = null)
    val cutInternetAccess by container.userPreferences.cutInternetAccess.collectAsStateWithLifecycle(initialValue = false)
    val detectedPhoneBrand by container.userPreferences.detectedPhoneBrand.collectAsStateWithLifecycle(
        initialValue = com.notitia.app.data.preferences.DetectedPhoneBrand.detectFromDevice()
    )
    val coroutineScope = rememberCoroutineScope()
    val appContext = LocalContext.current
    var availableUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var showLivePermDialog by remember { mutableStateOf(false) }
    var hasPromptedLivePermOnLaunch by remember { mutableStateOf(false) }
    var settingsScrollTarget by remember { mutableStateOf<String?>(null) }
    var onboardingPausedForSettings by remember { mutableStateOf(false) }
    var onboardingStep by remember { mutableIntStateOf(0) }
    var pendingBatch by remember { mutableStateOf(CseBatch.B) }
    var batchManuallyPicked by remember { mutableStateOf(false) }
    var rollInput by remember { mutableStateOf("") }
    var nameInput by remember { mutableStateOf("") }

    // Silent GitHub Releases auto-check on launch (throttled to once every 6 hours, blocked when Cut Internet Access is ON)
    LaunchedEffect(hasChosenBatch, cutInternetAccess) {
        if (hasChosenBatch != true) return@LaunchedEffect
        val blocked = container.userPreferences.cutInternetAccess.first()
        AppUpdateChecker.internetAccessBlocked = blocked
        if (blocked || cutInternetAccess) {
            availableUpdate = null
            return@LaunchedEffect
        }
        val now = System.currentTimeMillis()
        val lastCheck = container.userPreferences.lastUpdateCheckMillis.first()
        if (now - lastCheck < AppUpdateChecker.AUTO_CHECK_INTERVAL_MILLIS) return@LaunchedEffect
        val result = AppUpdateChecker.checkForUpdate()
        if (result !is UpdateCheckResult.Error && result !is UpdateCheckResult.InternetBlocked) {
            container.userPreferences.setLastUpdateCheckMillis(now)
        }
        if (result is UpdateCheckResult.UpdateAvailable) {
            val dismissed = container.userPreferences.dismissedUpdateTag.first()
            if (result.info.tagName != dismissed) {
                availableUpdate = result.info
            }
        }
    }

    // Auto-ask for Live Notifications permission on launch when a live mode is enabled but permission isn't granted
    LaunchedEffect(hasChosenBatch) {
        if (hasChosenBatch != true || hasPromptedLivePermOnLaunch) return@LaunchedEffect
        val mode = container.userPreferences.liveProgressDisplayMode.first()
        if (LiveProgressNotifier.needsPromotedPermission(appContext, mode)) {
            hasPromptedLivePermOnLaunch = true
            showLivePermDialog = true
        }
    }

    fun navigateTo(dest: NotitiaRoute) {
        val activeRoute = navController.currentBackStackEntry?.destination?.route
        if (activeRoute == dest.route) return
        navController.navigate(dest.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(initialTab, tabTrigger, pendingNav) {
        val requested = pendingNav?.tab ?: initialTab
        val target = resolveRouteForTab(requested)
        if (target != null) {
            if (navController.currentBackStackEntry?.destination?.route != target.route) {
                navigateTo(target)
            }
            NotitiaNotificationRouter.consumeNav()
        }
    }

    val navEase = FastOutSlowInEasing

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = palette.background
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = NotitiaRoute.Timetable.route,
                modifier = Modifier.padding(top = innerPadding.calculateTopPadding()),
                enterTransition = {
                    val from = indexByRoute[initialState.destination.route] ?: 0
                    val to = indexByRoute[targetState.destination.route] ?: 0
                    val dir = if (to >= from) 1 else -1
                    slideInHorizontally(animationSpec = tween(300, easing = navEase)) { fullWidth -> dir * fullWidth } +
                        fadeIn(animationSpec = tween(250))
                },
                exitTransition = {
                    val from = indexByRoute[initialState.destination.route] ?: 0
                    val to = indexByRoute[targetState.destination.route] ?: 0
                    val dir = if (to >= from) -1 else 1
                    slideOutHorizontally(animationSpec = tween(300, easing = navEase)) { fullWidth -> dir * fullWidth } +
                        fadeOut(animationSpec = tween(220))
                },
                popEnterTransition = {
                    val from = indexByRoute[initialState.destination.route] ?: 0
                    val to = indexByRoute[targetState.destination.route] ?: 0
                    val dir = if (to >= from) 1 else -1
                    slideInHorizontally(animationSpec = tween(300, easing = navEase)) { fullWidth -> dir * fullWidth } +
                        fadeIn(animationSpec = tween(250))
                },
                popExitTransition = {
                    val from = indexByRoute[initialState.destination.route] ?: 0
                    val to = indexByRoute[targetState.destination.route] ?: 0
                    val dir = if (to >= from) -1 else 1
                    slideOutHorizontally(animationSpec = tween(300, easing = navEase)) { fullWidth -> dir * fullWidth } +
                        fadeOut(animationSpec = tween(220))
                }
            ) {
                composable(NotitiaRoute.Timetable.route) {
                    val vm: TimetableViewModel = viewModel(factory = TimetableViewModel.factory(container))
                    TimetableScreen(viewModel = vm)
                }
                composable(NotitiaRoute.Feed.route) {
                    val vm: FeedViewModel = viewModel(factory = FeedViewModel.factory(container))
                    FeedScreen(viewModel = vm)
                }
                composable(NotitiaRoute.Tasks.route) {
                    val vm: TasksViewModel = viewModel(factory = TasksViewModel.factory(container))
                    TasksScreen(viewModel = vm)
                }
                composable(NotitiaRoute.Calendar.route) {
                    val vm: CalendarViewModel = viewModel(factory = CalendarViewModel.factory(container))
                    CalendarScreen(viewModel = vm)
                }
                composable(NotitiaRoute.Settings.route) {
                    val vm: GroupsSettingsViewModel = viewModel(factory = GroupsSettingsViewModel.factory(container))
                    GroupsSettingsScreen(
                        viewModel = vm,
                        scrollToSection = settingsScrollTarget,
                        onScrollToSectionConsumed = { settingsScrollTarget = null }
                    )
                }
            }
        }

        // Soft vertical gradient fade behind the floating bottom navigation bar
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.25f to palette.background.copy(alpha = 0.24f),
                        0.52f to palette.background.copy(alpha = 0.62f),
                        0.78f to palette.background.copy(alpha = 0.88f),
                        1.0f to palette.background.copy(alpha = 0.98f)
                    )
                )
                .padding(top = 42.dp)
                .zIndex(10f)
        ) {
            FloatingElasticBottomBar(
                routes = routes,
                selectedIndex = selectedIndex,
                onSelect = ::navigateTo
            )
        }

        // Borderless, slightly transparent in-app notification positioned right above the bottom bar
        // without shifting any page elements.
        AnimatedVisibility(
            visible = overlayNotification != null,
            enter = slideInVertically(animationSpec = tween(240)) { it },
            exit = slideOutVertically(animationSpec = tween(220)) { it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 84.dp)
                .zIndex(20f)
        ) {
            val activeNotif = overlayNotification
            if (activeNotif != null) {
                val dismissState = rememberSwipeToDismissBoxState(
                    confirmValueChange = { value ->
                        if (value != SwipeToDismissBoxValue.Settled) {
                            InAppNotificationCenter.dismiss()
                            true
                        } else {
                            false
                        }
                    }
                )
                LaunchedEffect(activeNotif.id) {
                    if (dismissState.currentValue != SwipeToDismissBoxValue.Settled) {
                        dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                    }
                }
                val swipeAlpha = if (dismissState.targetValue != SwipeToDismissBoxValue.Settled) {
                    (1f - dismissState.progress).coerceIn(0.05f, 1f)
                } else {
                    1f
                }

                SwipeToDismissBox(
                    state = dismissState,
                    backgroundContent = {},
                    modifier = Modifier.graphicsLayer { alpha = swipeAlpha },
                    content = {
                        Surface(
                            color = (if (activeNotif.isAccent) palette.primarySoft else palette.surface).copy(alpha = 0.90f),
                            shape = RoundedCornerShape(18.dp),
                            shadowElevation = 6.dp,
                            border = null,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = activeNotif.message,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        color = if (activeNotif.isAccent) palette.primaryText else palette.textPrimary
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                                if (activeNotif.secondaryLabel != null) {
                                    MinimalTextButton(
                                        text = activeNotif.secondaryLabel,
                                        onClick = {
                                            activeNotif.onSecondary?.invoke()
                                            InAppNotificationCenter.dismiss()
                                        },
                                        contentColor = palette.textSecondary
                                    )
                                }
                                if (activeNotif.actionLabel != null) {
                                    MinimalTonalButton(
                                        text = activeNotif.actionLabel,
                                        onClick = {
                                            activeNotif.onAction?.invoke()
                                            InAppNotificationCenter.dismiss()
                                        },
                                        containerColor = palette.primary,
                                        contentColor = palette.onPrimary
                                    )
                                } else {
                                    MinimalTextButton(
                                        text = "OK",
                                        onClick = { InAppNotificationCenter.dismiss() },
                                        contentColor = palette.primaryText
                                    )
                                }
                            }
                        }
                    }
                )
            }
        }

        availableUpdate?.let { updateInfo ->
            AlertDialog(
                onDismissRequest = { availableUpdate = null },
                containerColor = palette.surface,
                title = {
                    Text(
                        text = "Update available (${updateInfo.tagName})",
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.primaryText
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "A newer version of Notitia is ready on GitHub (${AppUpdateChecker.REPO_OWNER}/${AppUpdateChecker.REPO_NAME}).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textPrimary
                        )
                        if (updateInfo.releaseNotes.isNotBlank()) {
                            Text(
                                text = updateInfo.releaseNotes.take(400),
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        }
                    }
                },
                dismissButton = {
                    MinimalTextButton(
                        text = "Later",
                        onClick = {
                            val tag = updateInfo.tagName
                            availableUpdate = null
                            coroutineScope.launch {
                                container.userPreferences.setDismissedUpdateTag(tag)
                            }
                        }
                    )
                },
                confirmButton = {
                    MinimalButton(
                        text = if (updateInfo.apkDownloadUrl != null) "Download APK" else "Open Release",
                        onClick = {
                            availableUpdate = null
                            AppUpdateChecker.openUpdateUrl(appContext, updateInfo)
                        }
                    )
                }
            )
        }

        if (showLivePermDialog) {
            AlertDialog(
                onDismissRequest = { showLivePermDialog = false },
                containerColor = palette.surface,
                title = {
                    Text(
                        text = "Enable Live Notifications",
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.primaryText
                    )
                },
                text = {
                    Text(
                        text = "You have ${detectedPhoneBrand.featureLabel} turned on, so Notitia needs Android's Live Notifications permission to show your ongoing class countdown there. You can turn this off anytime in Settings.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textPrimary
                    )
                },
                dismissButton = {
                    MinimalTextButton(
                        text = "Not Now",
                        onClick = { showLivePermDialog = false }
                    )
                },
                confirmButton = {
                    MinimalButton(
                        text = "Open Settings",
                        onClick = {
                            showLivePermDialog = false
                            LiveProgressNotifier.openPromotedNotificationSettings(appContext)
                        }
                    )
                }
            )
        }

        if (hasChosenBatch == false && onboardingPausedForSettings) {
            Surface(
                color = palette.primarySoft,
                shape = RoundedCornerShape(18.dp),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 84.dp)
                    .zIndex(30f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Toggle Cut Internet Access above, then return to finish setup.",
                        style = MaterialTheme.typography.bodySmall.copy(color = palette.primaryText),
                        modifier = Modifier.weight(1f).padding(end = 10.dp)
                    )
                    MinimalButton(
                        text = "Back to Setup",
                        onClick = { onboardingPausedForSettings = false }
                    )
                }
            }
        }

        if (hasChosenBatch == false && !onboardingPausedForSettings) {
            val (detectedBatchFromRoll, parsedRollNum) = remember(rollInput) {
                RollNumberMatcher.normalizeUserRollInput(rollInput)
            }
            val effectiveBatch = if (!batchManuallyPicked && detectedBatchFromRoll != null) {
                CseBatch.fromId(detectedBatchFromRoll)
            } else {
                pendingBatch
            }

            val lifecycleOwner = LocalLifecycleOwner.current
            var listenerEnabled by remember { mutableStateOf(isNotificationListenerEnabled(appContext)) }
            var notifPermGranted by remember { mutableStateOf(hasPostNotificationPermission(appContext)) }
            var promotedPermGranted by remember { mutableStateOf(LiveProgressNotifier.canPostPromoted(appContext)) }
            var batteryUnrestricted by remember { mutableStateOf(isIgnoringBatteryOptimizations(appContext)) }
            var dndAllowed by remember { mutableStateOf(hasDndPolicyAccess(appContext)) }

            val onboardNotifLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { granted ->
                notifPermGranted = granted
            }

            DisposableEffect(lifecycleOwner) {
                val obs = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        listenerEnabled = isNotificationListenerEnabled(appContext)
                        notifPermGranted = hasPostNotificationPermission(appContext)
                        promotedPermGranted = LiveProgressNotifier.canPostPromoted(appContext)
                        batteryUnrestricted = isIgnoringBatteryOptimizations(appContext)
                        dndAllowed = hasDndPolicyAccess(appContext)
                    }
                }
                lifecycleOwner.lifecycle.addObserver(obs)
                onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
            }

            fun finishOnboarding() {
                coroutineScope.launch {
                    runCatching {
                        val rollCodeToSave = if (parsedRollNum != null && detectedBatchFromRoll != null) {
                            RollNumberMatcher.formatThreeDigitCode(detectedBatchFromRoll, parsedRollNum)
                        } else {
                            parsedRollNum?.toString()
                        }
                        container.userPreferences.ensurePhoneBrandDetectedOnce()
                        container.timetableRepository.ensureBatchInitialized(effectiveBatch)
                        container.userPreferences.setSelectedBatch(effectiveBatch, markChosen = true)
                        container.userPreferences.setUserRollNumber(parsedRollNum, rollCodeToSave)
                        container.userPreferences.setUserName(nameInput)
                        container.reminderScheduler.rescheduleAllPending()
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.background.copy(alpha = 0.96f))
                    .zIndex(50f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    ),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    color = palette.surface,
                    shape = RoundedCornerShape(22.dp),
                    shadowElevation = 10.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 24.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .padding(22.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Step ${onboardingStep + 1} of 3",
                            style = MaterialTheme.typography.labelSmall.copy(color = palette.primaryText)
                        )
                        when (onboardingStep) {
                            0 -> {
                                Text(
                                    text = "Your Messages Stay Private",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = "Notitia reads incoming notifications on your phone so it can spot timetable changes, assignments, tests, and roll alerts from the WhatsApp groups you choose.",
                                    style = MaterialTheme.typography.bodyMedium.copy(color = palette.textPrimary)
                                )
                                Text(
                                    text = "All processing happens completely on your device — none of your messages, contacts, or personal details are ever sent to, stored on, or shared with any server.",
                                    style = MaterialTheme.typography.bodySmall.copy(color = palette.textPrimary)
                                )
                                Text(
                                    text = "The only time Notitia ever uses the internet is to check GitHub for app updates. If you'd prefer zero internet access at all, you can turn on Cut Internet Access in Settings anytime (just switch it back off briefly when you want to check for or download an update).",
                                    style = MaterialTheme.typography.bodySmall.copy(color = palette.textSecondary)
                                )
                                MinimalTonalButton(
                                    text = "Open Cut Internet Access Setting",
                                    onClick = {
                                        onboardingPausedForSettings = true
                                        settingsScrollTarget = "cut_internet_access"
                                        navigateTo(NotitiaRoute.Settings)
                                    },
                                    containerColor = palette.primarySoft,
                                    contentColor = palette.primaryText,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                MinimalButton(
                                    text = "I Understand, Continue",
                                    onClick = { onboardingStep = 1 },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            1 -> {
                                Text(
                                    text = "Choose Batch, Name & Roll No.",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = "Select your S4 CSE section, your name, and your roll code (e.g. 123 or 212) so Notitia tracks mentions, tags, and roll alerts accurately. Changeable anytime in Settings.",
                                    style = MaterialTheme.typography.bodySmall.copy(color = palette.textSecondary)
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CseBatch.entries.forEach { batch ->
                                        MinimalFilterPill(
                                            label = batch.id,
                                            selected = effectiveBatch == batch,
                                            onClick = {
                                                batchManuallyPicked = true
                                                pendingBatch = batch
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                                Text(
                                    text = "${effectiveBatch.className} · Default Room ${effectiveBatch.defaultRoom}",
                                    style = MaterialTheme.typography.labelMedium.copy(color = palette.primaryText)
                                )
                                NotitiaTextField(
                                    value = nameInput,
                                    onValueChange = { nameInput = it },
                                    label = { Text("Your Name (for @tags & mentions)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(
                                        capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                NotitiaTextField(
                                    value = rollInput,
                                    onValueChange = { raw ->
                                        if (raw.length <= 5 && raw.all { it.isDigit() }) {
                                            rollInput = raw
                                        }
                                    },
                                    label = { Text("Roll Number (e.g. 123 or 212)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (parsedRollNum != null) {
                                    val codePreview = if (detectedBatchFromRoll != null) {
                                        RollNumberMatcher.formatThreeDigitCode(detectedBatchFromRoll, parsedRollNum)
                                    } else {
                                        parsedRollNum.toString()
                                    }
                                    Text(
                                        text = if (detectedBatchFromRoll != null) {
                                            "Roll $codePreview · AM.SC.U4CSE25$codePreview (Batch $detectedBatchFromRoll)"
                                        } else {
                                            "Roll $codePreview (tip: enter 3-digit code like 123 / 212 for AM.SC.U4CSE25xxx matching)"
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(color = palette.textSecondary)
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    MinimalTextButton(
                                        text = "Back",
                                        onClick = { onboardingStep = 0 }
                                    )
                                    MinimalButton(
                                        text = "Next: Permissions",
                                        enabled = rollInput.isBlank() || parsedRollNum != null,
                                        onClick = { onboardingStep = 2 },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            else -> {
                                Text(
                                    text = "A Few Permissions to Help",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = "To keep your timetable, alerts, and live class bar working smoothly, Notitia needs a few Android permissions. Each one only powers features right on your phone, and you can turn off or revoke any of them anytime — especially if you aren't using the app for a while.",
                                    style = MaterialTheme.typography.bodySmall.copy(color = palette.textSecondary)
                                )
                                PermissionRow(
                                    title = "Notification Access",
                                    subtitle = if (listenerEnabled) "Enabled — reads only watched WhatsApp groups" else "Needed to spot class changes & deadlines from watched groups",
                                    isGranted = listenerEnabled,
                                    actionLabel = if (listenerEnabled) "On" else "Enable",
                                    onAction = {
                                        runCatching {
                                            appContext.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        }
                                    }
                                )
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))
                                    PermissionRow(
                                        title = "Alerts & Reminders",
                                        subtitle = if (notifPermGranted) "Allowed" else "Needed for deadline, test, and class-change alerts",
                                        isGranted = notifPermGranted,
                                        actionLabel = if (notifPermGranted) "On" else "Allow",
                                        onAction = {
                                            onboardNotifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    )
                                }
                                if (Build.VERSION.SDK_INT >= 36) {
                                    HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))
                                    PermissionRow(
                                        title = "Live Notifications",
                                        subtitle = if (promotedPermGranted) "Allowed for ${detectedPhoneBrand.featureLabel}" else "Optional: shows your live class countdown in ${detectedPhoneBrand.featureLabel}",
                                        isGranted = promotedPermGranted,
                                        actionLabel = if (promotedPermGranted) "On" else "Enable",
                                        onAction = {
                                            LiveProgressNotifier.openPromotedNotificationSettings(appContext)
                                        }
                                    )
                                }
                                HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))
                                PermissionRow(
                                    title = "Unrestricted Battery",
                                    subtitle = if (batteryUnrestricted) "Allowed" else "Recommended so reminders fire reliably in the background",
                                    isGranted = batteryUnrestricted,
                                    actionLabel = if (batteryUnrestricted) "On" else "Allow",
                                    onAction = {
                                        runCatching {
                                            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                                data = Uri.parse("package:${appContext.packageName}")
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                            appContext.startActivity(intent)
                                        }
                                    }
                                )
                                HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))
                                PermissionRow(
                                    title = "Do Not Disturb Bypass",
                                    subtitle = if (dndAllowed) "Allowed" else "Optional: lets urgent alerts ring even in DND mode",
                                    isGranted = dndAllowed,
                                    actionLabel = if (dndAllowed) "On" else "Allow",
                                    onAction = {
                                        runCatching {
                                            appContext.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        }
                                    }
                                )
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    MinimalTextButton(
                                        text = "Back",
                                        onClick = { onboardingStep = 1 }
                                    )
                                    MinimalButton(
                                        text = "Finish & Open Notitia",
                                        onClick = ::finishOnboarding,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                MinimalTextButton(
                                    text = "Skip for now (set up later in Settings)",
                                    onClick = ::finishOnboarding,
                                    modifier = Modifier.align(Alignment.CenterHorizontally)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingElasticBottomBar(
    routes: List<NotitiaRoute>,
    selectedIndex: Int,
    onSelect: (NotitiaRoute) -> Unit
) {
    val palette = NotitiaColors.current
    var previousIndex by remember { mutableIntStateOf(selectedIndex) }
    val movingRight = selectedIndex >= previousIndex

    SideEffect {
        if (previousIndex != selectedIndex) {
            previousIndex = selectedIndex
        }
    }

    val fastLeadEasing = remember { CubicBezierEasing(0.16f, 0.90f, 0.24f, 1.0f) }
    val trailingUnextendEasing = remember { CubicBezierEasing(0.55f, 0.0f, 0.15f, 1.0f) }

    val density = LocalDensity.current
    val touchSlopPx = with(density) { 10.dp.toPx() }
    val firstStepPx = with(density) { 24.dp.toPx() }
    val flickConfirmPx = with(density) { 18.dp.toPx() }
    val minStepPx = with(density) { 34.dp.toPx() }
    val maxStepPx = with(density) { 48.dp.toPx() }
    val minReversePx = with(density) { 26.dp.toPx() }
    val maxReversePx = with(density) { 38.dp.toPx() }
    val barInnerPadPx = with(density) { 40.dp.toPx() }
    val slowDragMaxSpeedPx = with(density) { 820.dp.toPx() }

    val currentSelectedIndex by rememberUpdatedState(selectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val scope = rememberCoroutineScope()
    var isMultiDragging by remember { mutableStateOf(false) }
    var freeFloatIndex by remember { mutableFloatStateOf(selectedIndex.toFloat()) }
    var dragVelocityNorm by remember { mutableFloatStateOf(0f) }

    var barHeightPx by remember { mutableIntStateOf(0) }
    var isBarLifted by remember { mutableStateOf(false) }
    var isPointerInteracting by remember { mutableStateOf(false) }
    var activityNonce by remember { mutableIntStateOf(0) }

    val swipeUpLiftThresholdPx = with(density) { 20.dp.toPx() }
    val postLiftHorizGuardPx = with(density) { 28.dp.toPx() }
    val barHeightDp = with(density) {
        (if (barHeightPx > 0) barHeightPx.toFloat() else 64.dp.toPx()).toDp()
    }
    val barLiftOffsetY by animateDpAsState(
        targetValue = if (isBarLifted) -barHeightDp else 0.dp,
        animationSpec = spring(
            dampingRatio = 0.80f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "nav_bar_lift_y"
    )

    // Automatically fall back down after 1 second of inactivity while lifted
    LaunchedEffect(isBarLifted, isPointerInteracting, activityNonce) {
        if (isBarLifted && !isPointerInteracting) {
            delay(1000L)
            isBarLifted = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .offset { IntOffset(0, barLiftOffsetY.roundToPx()) }
            .pointerInput(routes.size) {
                val usableWidthPx = (size.width.toFloat() - barInnerPadPx).coerceAtLeast(size.width.toFloat() * 0.6f)
                val tabWidthPx = usableWidthPx / routes.size.coerceAtLeast(1)
                val longDragUnlockPx = tabWidthPx * 1.65f
                val multiStepPx = (tabWidthPx * 0.56f).coerceIn(minStepPx, maxStepPx)
                val reverseStepPx = (tabWidthPx * 0.44f).coerceIn(minReversePx, maxReversePx)

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val pointerId = down.id
                    val startX = down.position.x
                    val downTime = down.uptimeMillis
                    var prevLocalY = down.position.y
                    var accumDy = 0f
                    var horizAnchorX = startX
                    var activeIndex = currentSelectedIndex
                    var anchorX = startX
                    var furthestX = startX
                    var lastDir = 0
                    var lastStepTime = downTime
                    var stepsCount = 0
                    var claimingHorizontal = false
                    var multiStepUnlocked = false
                    var liftHandledInGesture = false

                    isPointerInteracting = true
                    activityNonce++

                    val velocityTracker = VelocityTracker()
                    velocityTracker.addPosition(down.uptimeMillis, down.position)

                    fun stepBy(deltaIndex: Int, nowMillis: Long, posX: Float) {
                        val nextIndex = (activeIndex + deltaIndex).coerceIn(0, routes.lastIndex)
                        if (nextIndex != activeIndex) {
                            activeIndex = nextIndex
                            currentOnSelect(routes[nextIndex])
                        }
                        anchorX = posX
                        furthestX = posX
                        lastDir = deltaIndex
                        lastStepTime = nowMillis
                        stepsCount++
                    }

                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val ch = event.changes.firstOrNull { it.id == pointerId } ?: break

                            if (!ch.pressed) {
                                var didFinishLongDrag = false
                                if (claimingHorizontal) {
                                    if (isMultiDragging) {
                                        val snappedIndex = freeFloatIndex.roundToInt().coerceIn(0, routes.lastIndex)
                                        if (snappedIndex != activeIndex) {
                                            activeIndex = snappedIndex
                                            currentOnSelect(routes[snappedIndex])
                                            stepsCount++
                                        }
                                        didFinishLongDrag = stepsCount >= 2
                                    } else if (stepsCount == 0) {
                                        val dxFromHoriz = ch.position.x - horizAnchorX
                                        if (!liftHandledInGesture && abs(dxFromHoriz) >= flickConfirmPx) {
                                            stepBy(if (dxFromHoriz < 0f) 1 else -1, ch.uptimeMillis, ch.position.x)
                                        }
                                    }
                                    ch.consume()
                                }
                                // Fall back immediately only after a true multi-menu long drag;
                                // quick jumps and 1-menu changes stay lifted for another 1 second.
                                if (isBarLifted && didFinishLongDrag) {
                                    isBarLifted = false
                                }
                                break
                            }

                            velocityTracker.addPosition(ch.uptimeMillis, ch.position)
                            val frameDy = ch.position.y - prevLocalY
                            prevLocalY = ch.position.y
                            if (!liftHandledInGesture && !claimingHorizontal) {
                                accumDy += frameDy
                            }
                            val dxFromStart = ch.position.x - startX

                            // Swipe up on the navigation bar lifts it up by 1x its height; swipe down lowers it
                            if (!claimingHorizontal && !liftHandledInGesture) {
                                if (accumDy <= -swipeUpLiftThresholdPx && abs(accumDy) > abs(dxFromStart) * 1.15f) {
                                    isBarLifted = true
                                    liftHandledInGesture = true
                                    activityNonce++
                                    horizAnchorX = ch.position.x
                                    anchorX = ch.position.x
                                    furthestX = ch.position.x
                                    ch.consume()
                                    continue
                                } else if (isBarLifted && accumDy >= swipeUpLiftThresholdPx && abs(accumDy) > abs(dxFromStart) * 1.2f) {
                                    isBarLifted = false
                                    liftHandledInGesture = true
                                    ch.consume()
                                    break
                                }
                            }

                            val dxSinceHoriz = ch.position.x - horizAnchorX
                            if (!claimingHorizontal) {
                                val requiredDx = if (liftHandledInGesture) postLiftHorizGuardPx else touchSlopPx
                                if (abs(dxSinceHoriz) > requiredDx &&
                                    (liftHandledInGesture || abs(dxSinceHoriz) > abs(accumDy) * 1.1f)
                                ) {
                                    claimingHorizontal = true
                                    horizAnchorX = ch.position.x
                                    anchorX = ch.position.x
                                    furthestX = ch.position.x
                                    ch.consume()
                                }
                            } else {
                                ch.consume()
                            }

                            if (claimingHorizontal) {
                                val now = ch.uptimeMillis
                                val vx = velocityTracker.calculateVelocity().x
                                val elapsed = now - downTime
                                val dxHorizTotal = ch.position.x - horizAnchorX
                                val isControlledSpeed = abs(vx) <= slowDragMaxSpeedPx
                                if (abs(dxHorizTotal) >= longDragUnlockPx && (elapsed >= 220L || (stepsCount >= 1 && isControlledSpeed))) {
                                    multiStepUnlocked = true
                                    isMultiDragging = true
                                }

                                if (stepsCount == 0) {
                                    if (abs(dxHorizTotal) >= firstStepPx) {
                                        stepBy(if (dxHorizTotal < 0f) 1 else -1, now, ch.position.x)
                                        freeFloatIndex = activeIndex.toFloat()
                                    } else if (isMultiDragging) {
                                        val continuous = (-(ch.position.x - horizAnchorX) / multiStepPx)
                                        freeFloatIndex = (activeIndex + continuous).coerceIn(0f, routes.lastIndex.toFloat())
                                        dragVelocityNorm = (-vx / 620f).coerceIn(-1f, 1f)
                                    }
                                } else if (!multiStepUnlocked && !isControlledSpeed) {
                                    anchorX = ch.position.x
                                    furthestX = ch.position.x
                                } else {
                                    if (multiStepUnlocked || stepsCount >= 2 || elapsed >= 260L) {
                                        isMultiDragging = true
                                    }
                                    if (lastDir > 0) {
                                        furthestX = minOf(furthestX, ch.position.x)
                                    } else if (lastDir < 0) {
                                        furthestX = maxOf(furthestX, ch.position.x)
                                    }

                                    // Free-moving highlight continuously tracks finger across menus when long drag is active
                                    if (isMultiDragging) {
                                        val stepDivisor = if (lastDir != 0) multiStepPx else firstStepPx
                                        val continuousOffset = (-(ch.position.x - anchorX) / stepDivisor).coerceIn(-0.98f, 0.98f)
                                        freeFloatIndex = (activeIndex + continuousOffset).coerceIn(0f, routes.lastIndex.toFloat())
                                        dragVelocityNorm = (-vx / 620f).coerceIn(-1f, 1f)
                                    }

                                    val readyByTime = (multiStepUnlocked || elapsed >= 180L) && (now - lastStepTime) >= 24L
                                    if (readyByTime && isControlledSpeed) {
                                        val dxFromAnchor = ch.position.x - anchorX
                                        val dxFromFurthest = ch.position.x - furthestX
                                        when {
                                            lastDir > 0 && dxFromAnchor <= -multiStepPx -> {
                                                stepBy(1, now, ch.position.x)
                                            }
                                            lastDir < 0 && dxFromAnchor >= multiStepPx -> {
                                                stepBy(-1, now, ch.position.x)
                                            }
                                            lastDir > 0 && dxFromFurthest >= reverseStepPx -> {
                                                stepBy(-1, now, ch.position.x)
                                            }
                                            lastDir < 0 && dxFromFurthest <= -reverseStepPx -> {
                                                stepBy(1, now, ch.position.x)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        isMultiDragging = false
                        dragVelocityNorm = 0f
                        isPointerInteracting = false
                        activityNonce++
                    }
                }
            }
    ) {
    val isPixelMode = LocalPixelArtMode.current
    val navShellModifier = if (isPixelMode) {
        Modifier
            .fillMaxWidth()
            .onSizeChanged { barHeightPx = it.height }
            .pixelNineSliceBackground(fillColor = palette.surface.copy(alpha = 0.96f), pixelScaleDp = 2.dp, borderless = false)
    } else {
        Modifier
            .fillMaxWidth()
            .onSizeChanged { barHeightPx = it.height }
    }
    Box(modifier = Modifier.fillMaxWidth()) {
        Surface(
            color = if (isPixelMode) Color.Transparent else palette.surface.copy(alpha = 0.92f),
            shape = RoundedCornerShape(if (isPixelMode) 0.dp else 24.dp),
            shadowElevation = if (isPixelMode) 0.dp else 8.dp,
            border = null,
            modifier = navShellModifier
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .padding(horizontal = 6.dp, vertical = 5.dp)
            ) {
                val tabWidth = (maxWidth / routes.size).coerceAtLeast(0.dp)
                val baseWidthDp = (tabWidth - 6.dp).coerceAtLeast(0.dp)
                val speedMag = abs(dragVelocityNorm).coerceIn(0f, 1f)
                val curvedSpeed = kotlin.math.sqrt(speedMag.toDouble()).toFloat()
                val leadElasticDp = if (isMultiDragging) tabWidth * (0.72f * curvedSpeed) else 0.dp
                val tailDragDp = if (isMultiDragging) tabWidth * (0.24f * curvedSpeed) else 0.dp

                val draggingVisuallyLeft = dragVelocityNorm < -0.04f
                val draggingVisuallyRight = dragVelocityNorm > 0.04f

                val leftOffsetShift = when {
                    draggingVisuallyLeft -> -leadElasticDp
                    draggingVisuallyRight -> tailDragDp * 0.45f
                    else -> 0.dp
                }
                val rightOffsetShift = when {
                    draggingVisuallyRight -> leadElasticDp
                    draggingVisuallyLeft -> -tailDragDp * 0.45f
                    else -> 0.dp
                }

                val activeTargetFloat = if (isMultiDragging) freeFloatIndex else selectedIndex.toFloat()
                val targetLeft = (tabWidth * activeTargetFloat + 3.dp + leftOffsetShift)
                    .coerceIn(0.dp, (maxWidth - baseWidthDp).coerceAtLeast(0.dp))
                val targetRight = (tabWidth * (activeTargetFloat + 1f) - 3.dp + rightOffsetShift)
                    .coerceIn((targetLeft + baseWidthDp).coerceAtMost(maxWidth), maxWidth)

                val leftEdge by animateDpAsState(
                    targetValue = targetLeft,
                    animationSpec = when {
                        isMultiDragging && draggingVisuallyLeft -> spring(
                            dampingRatio = 0.56f,
                            stiffness = Spring.StiffnessHigh
                        )
                        isMultiDragging -> spring(
                            dampingRatio = 0.62f,
                            stiffness = 290f
                        )
                        !movingRight -> tween(durationMillis = 150, easing = fastLeadEasing)
                        else -> tween(durationMillis = 220, delayMillis = 35, easing = trailingUnextendEasing)
                    },
                    label = "elastic_left_edge"
                )
                val rightEdge by animateDpAsState(
                    targetValue = targetRight,
                    animationSpec = when {
                        isMultiDragging && draggingVisuallyRight -> spring(
                            dampingRatio = 0.56f,
                            stiffness = Spring.StiffnessHigh
                        )
                        isMultiDragging -> spring(
                            dampingRatio = 0.62f,
                            stiffness = 290f
                        )
                        movingRight -> tween(durationMillis = 150, easing = fastLeadEasing)
                        else -> tween(durationMillis = 220, delayMillis = 35, easing = trailingUnextendEasing)
                    },
                    label = "elastic_right_edge"
                )

                val pillLeft = minOf(leftEdge, rightEdge).coerceAtLeast(0.dp)
                val pillWidth = (maxOf(leftEdge, rightEdge) - pillLeft)
                    .coerceAtLeast(baseWidthDp)
                    .coerceAtLeast(0.dp)

                Box(
                    modifier = if (isPixelMode) {
                        Modifier
                            .offset(x = pillLeft)
                            .width(pillWidth)
                            .height(54.dp)
                            .pixelNineSliceBackground(
                                fillColor = palette.primarySoft,
                                borderColor = palette.primary,
                                pixelScaleDp = 2.dp,
                                borderless = false
                            )
                    } else {
                        Modifier
                            .offset(x = pillLeft)
                            .width(pillWidth)
                            .height(54.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(palette.primarySoft)
                    }
                )

                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    routes.forEachIndexed { idx, dest ->
                        val selected = idx == selectedIndex
                        val tint = if (selected) palette.primaryText else palette.textSecondary
                        val interaction = remember { MutableInteractionSource() }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .clickable(
                                    interactionSource = interaction,
                                    indication = null,
                                    onClick = {
                                        onSelect(dest)
                                        if (isBarLifted) {
                                            activityNonce++
                                        }
                                    }
                                )
                        ) {
                            if (isPixelMode) {
                                PixelIcon(
                                    resId = dest.pixelIconRes,
                                    contentDescription = dest.label,
                                    tint = tint,
                                    modifier = Modifier.size(24.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = dest.icon,
                                    contentDescription = dest.label,
                                    tint = tint,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = dest.label,
                                maxLines = 1,
                                style = MaterialTheme.typography.labelSmall.copy(color = tint)
                            )
                        }
                    }
                }
            }
        }
    }
    }
}
