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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Dp
import com.notitia.app.MainActivity
import com.notitia.app.data.preferences.AutoClassRingerMode
import com.notitia.app.data.preferences.LiveProgressDisplayMode
import com.notitia.app.data.preferences.UserPreferences
import com.notitia.app.domain.reminder.ClassRingerScheduler
import com.notitia.app.domain.reminder.SilentModeSoundPlayer
import com.notitia.app.domain.security.AppLockHelper
import com.notitia.app.ui.components.NotitiaSwitch
import com.notitia.app.ui.theme.ThemeMode
import com.notitia.app.ui.theme.themeSwatchColors
import kotlinx.coroutines.withTimeoutOrNull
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
import androidx.compose.material3.LinearProgressIndicator
import com.notitia.app.domain.reminder.NotitiaNotificationRouter
import com.notitia.app.domain.update.AppUpdateChecker
import com.notitia.app.domain.update.AppUpdateInfo
import com.notitia.app.domain.update.AppUpdateInstaller
import com.notitia.app.domain.update.UpdateCheckResult
import com.notitia.app.domain.update.UpdateInstallState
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
import com.notitia.app.BuildConfig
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
    tabTrigger: Int = 0,
    autoDownloadTrigger: Int = 0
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
    var whatsNewTitle by remember { mutableStateOf<String?>(null) }
    var whatsNewBody by remember { mutableStateOf<String?>(null) }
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
                val updateNotifEnabled = container.userPreferences.updateNotificationsEnabled.first()
                val lastNotifiedTag = container.userPreferences.lastNotifiedUpdateTag.first()
                if (updateNotifEnabled && result.info.tagName != lastNotifiedTag) {
                    com.notitia.app.domain.update.AppUpdateNotifier.notifyUpdateAvailable(appContext, result.info)
                    container.userPreferences.setLastNotifiedUpdateTag(result.info.tagName)
                }
                availableUpdate = result.info
            }
        }
    }

    suspend fun loadCurrentWhatsNewBody(): String {
        val savedVer = container.userPreferences.pendingReleaseNotesVersion.first()
        val savedTag = container.userPreferences.pendingReleaseNotesTag.first()
        val savedBody = container.userPreferences.pendingReleaseNotesBody.first()
        val currentVer = AppUpdateChecker.normalizeVersion(BuildConfig.VERSION_NAME)
        val matchesSaved = !savedBody.isNullOrBlank() &&
            (AppUpdateChecker.normalizeVersion(savedVer.orEmpty()) == currentVer ||
                AppUpdateChecker.normalizeVersion(savedTag.orEmpty()) == currentVer)

        val rawNotes = when {
            matchesSaved -> savedBody!!
            !container.userPreferences.cutInternetAccess.first() ->
                AppUpdateChecker.fetchReleaseNotesForVersion(BuildConfig.VERSION_NAME)
                    ?: AppUpdateChecker.loadBundledChangelogForVersion(appContext, BuildConfig.VERSION_NAME)
            else -> AppUpdateChecker.loadBundledChangelogForVersion(appContext, BuildConfig.VERSION_NAME)
        }
        return rawNotes
            ?.let { AppUpdateChecker.formatReleaseNotesForDisplay(it) }
            ?.takeIf { it.isNotBlank() }
            ?: "Notitia has been updated to v${BuildConfig.VERSION_NAME} with general improvements, smoother animations, and reliability fixes."
    }

    // Show "What's New" popup once after an app update (uses GitHub release description when available)
    LaunchedEffect(hasChosenBatch) {
        if (hasChosenBatch != true) return@LaunchedEffect
        val lastSeen = container.userPreferences.lastSeenVersionCode.first()
        val currentCode = BuildConfig.VERSION_CODE
        if (lastSeen == 0) {
            container.userPreferences.setLastSeenVersionCode(currentCode)
            return@LaunchedEffect
        }
        if (currentCode > lastSeen) {
            whatsNewTitle = "What's New in v${BuildConfig.VERSION_NAME}"
            whatsNewBody = loadCurrentWhatsNewBody()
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
        val requestedSub = pendingNav?.subTab?.lowercase()
        val target = resolveRouteForTab(requested)
        if (target != null) {
            if (target == NotitiaRoute.Settings && requestedSub == "updates") {
                settingsScrollTarget = "app_updates"
            } else if (target == NotitiaRoute.Settings && requestedSub == "cut_internet") {
                settingsScrollTarget = "cut_internet_access"
            }
            if (navController.currentBackStackEntry?.destination?.route != target.route) {
                navigateTo(target)
            }
            NotitiaNotificationRouter.consumeNav()
        }
    }

    // Clicking the "new update available" notification immediately starts downloading & installing
    LaunchedEffect(autoDownloadTrigger) {
        if (autoDownloadTrigger <= 0) return@LaunchedEffect
        val blocked = container.userPreferences.cutInternetAccess.first()
        AppUpdateChecker.internetAccessBlocked = blocked
        settingsScrollTarget = "app_updates"
        navigateTo(NotitiaRoute.Settings)
        if (blocked) {
            InAppNotificationCenter.show("Turn off Cut Internet Access to download the update")
            return@LaunchedEffect
        }
        when (val res = AppUpdateChecker.checkForUpdate()) {
            is UpdateCheckResult.UpdateAvailable -> {
                availableUpdate = null
                AppUpdateInstaller.startDownloadAndInstall(appContext, res.info)
            }
            is UpdateCheckResult.UpToDate -> {
                InAppNotificationCenter.show("You're already up to date (v${res.currentVersion})")
            }
            is UpdateCheckResult.InternetBlocked -> {
                InAppNotificationCenter.show("Turn off Cut Internet Access to download the update")
            }
            else -> {
                InAppNotificationCenter.show("Couldn't start update download — check App Updates in Settings")
            }
        }
    }

    val navEase = FastOutSlowInEasing
    val densityRoot = LocalDensity.current
    val edgeHoldEnabled by container.userPreferences.edgeHoldNavLiftEnabled.collectAsStateWithLifecycle(
        initialValue = true
    )
    val navBarInsetPx = WindowInsets.navigationBars.getBottom(densityRoot)
    val edgeHoldStripPx = with(densityRoot) { 28.dp.toPx() }
    val edgeHoldBandHalfPx = with(densityRoot) { 40.dp.toPx() }
    val edgeHoldSlopPx = with(densityRoot) { 16.dp.toPx() }
    val sevenCmFromBottomPx = remember(appContext, densityRoot) {
        val dm = appContext.resources.displayMetrics
        val ydpi = if (dm.ydpi in 80f..1000f) dm.ydpi else 160f * dm.density
        (7f / 2.54f) * ydpi
    }
    var edgeLiftOffsetDp by remember { mutableStateOf<Dp?>(null) }
    var edgeLiftNonce by remember { mutableIntStateOf(0) }
    var measuredNavBarHeightPx by remember { mutableIntStateOf(0) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(hasChosenBatch, edgeHoldEnabled, sevenCmFromBottomPx, navBarInsetPx) {
                if (hasChosenBatch != true || !edgeHoldEnabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val isNearEdge = down.position.x <= edgeHoldStripPx || down.position.x >= size.width - edgeHoldStripPx
                    val distFromBottomPx = size.height.toFloat() - down.position.y
                    if (!isNearEdge || abs(distFromBottomPx - sevenCmFromBottomPx) > edgeHoldBandHalfPx) {
                        return@awaitEachGesture
                    }
                    val pointerId = down.id
                    val startPos = down.position
                    val heldFullDuration = withTimeoutOrNull(350L) {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val ch = ev.changes.firstOrNull { it.id == pointerId } ?: return@withTimeoutOrNull false
                            if (!ch.pressed) return@withTimeoutOrNull false
                            if ((ch.position - startPos).getDistance() > edgeHoldSlopPx) return@withTimeoutOrNull false
                        }
                        @Suppress("UNREACHABLE_CODE")
                        false
                    } == null

                    if (heldFullDuration) {
                        SilentModeSoundPlayer.vibrateButtonTap(appContext)
                        val barH = if (measuredNavBarHeightPx > 0) {
                            measuredNavBarHeightPx.toFloat()
                        } else {
                            with(densityRoot) { 64.dp.toPx() }
                        }
                        // Align nav bar center flush with the 7 cm height off the bottom of the screen
                        val barRestCenterFromBottomPx = navBarInsetPx + with(densityRoot) { 10.dp.toPx() } + (barH / 2f)
                        val liftPx = (sevenCmFromBottomPx - barRestCenterFromBottomPx)
                            .coerceIn(
                                with(densityRoot) { 40.dp.toPx() },
                                (size.height.toFloat() * 0.65f).coerceAtLeast(with(densityRoot) { 120.dp.toPx() })
                            )
                        edgeLiftOffsetDp = with(densityRoot) { (-liftPx).toDp() }
                        edgeLiftNonce++
                        // Consume pointer release so nothing beneath gets tapped
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val ch = ev.changes.firstOrNull { it.id == pointerId } ?: break
                            ch.consume()
                            if (!ch.pressed) break
                        }
                    }
                }
            }
    ) {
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
                        onScrollToSectionConsumed = { settingsScrollTarget = null },
                        onShowChangelog = {
                            coroutineScope.launch {
                                whatsNewTitle = "What's New in v${BuildConfig.VERSION_NAME}"
                                whatsNewBody = loadCurrentWhatsNewBody()
                            }
                        }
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
                onSelect = ::navigateTo,
                externalLiftOffsetDp = edgeLiftOffsetDp,
                externalLiftNonce = edgeLiftNonce,
                onExternalLiftCleared = { edgeLiftOffsetDp = null },
                onBarHeightMeasured = { measuredNavBarHeightPx = it }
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
            val installState by AppUpdateInstaller.state.collectAsStateWithLifecycle()
            val isDownloading = installState is UpdateInstallState.Downloading
            val isNeedsPerm = installState is UpdateInstallState.NeedsInstallPermission
            val isReady = installState is UpdateInstallState.ReadyToInstall
            val isFailed = installState is UpdateInstallState.Failed

            AlertDialog(
                onDismissRequest = {
                    if (!isDownloading) {
                        availableUpdate = null
                    }
                },
                containerColor = palette.surface,
                title = {
                    Text(
                        text = when (installState) {
                            is UpdateInstallState.Downloading -> "Downloading ${updateInfo.tagName}…"
                            is UpdateInstallState.NeedsInstallPermission -> "Allow Install Permission"
                            is UpdateInstallState.ReadyToInstall -> "Ready to Install (${updateInfo.tagName})"
                            else -> "Update available (${updateInfo.tagName})"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.primaryText
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        when (val st = installState) {
                            is UpdateInstallState.Downloading -> {
                                val pct = st.progressPercent
                                if (pct != null) {
                                    LinearProgressIndicator(
                                        progress = { pct / 100f },
                                        color = palette.primary,
                                        trackColor = palette.primarySoft,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    val sizeInfo = if (st.totalBytes > 0L) {
                                        "${AppUpdateInstaller.formatBytesMb(st.bytesRead)} / ${AppUpdateInstaller.formatBytesMb(st.totalBytes)}"
                                    } else {
                                        AppUpdateInstaller.formatBytesMb(st.bytesRead)
                                    }
                                    Text(
                                        text = "$pct% · $sizeInfo",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textSecondary
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        color = palette.primary,
                                        trackColor = palette.primarySoft,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        text = AppUpdateInstaller.formatBytesMb(st.bytesRead),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textSecondary
                                    )
                                }
                            }
                            is UpdateInstallState.NeedsInstallPermission -> {
                                Text(
                                    text = "Notitia finished downloading ${updateInfo.tagName}. Turn on \"Install unknown apps\" for Notitia — the installer will open automatically right after.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textPrimary
                                )
                            }
                            is UpdateInstallState.ReadyToInstall -> {
                                Text(
                                    text = "${updateInfo.tagName} is downloaded and verified. Tap Install Update to finish.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textPrimary
                                )
                            }
                            is UpdateInstallState.Failed -> {
                                Text(
                                    text = st.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textPrimary
                                )
                            }
                            UpdateInstallState.Idle -> {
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
                        }
                    }
                },
                dismissButton = {
                    when {
                        isDownloading -> {
                            MinimalTextButton(
                                text = "Cancel",
                                onClick = {
                                    AppUpdateInstaller.cancelDownload()
                                    availableUpdate = null
                                }
                            )
                        }
                        isFailed -> {
                            MinimalTextButton(
                                text = "Browser",
                                onClick = {
                                    AppUpdateInstaller.resetState()
                                    availableUpdate = null
                                    AppUpdateChecker.openUpdateUrl(appContext, updateInfo)
                                }
                            )
                        }
                        else -> {
                            MinimalTextButton(
                                text = "Later",
                                onClick = {
                                    val tag = updateInfo.tagName
                                    AppUpdateInstaller.resetState()
                                    availableUpdate = null
                                    coroutineScope.launch {
                                        container.userPreferences.setDismissedUpdateTag(tag)
                                    }
                                }
                            )
                        }
                    }
                },
                confirmButton = {
                    when {
                        isDownloading -> {
                            MinimalButton(
                                text = "Downloading…",
                                enabled = false,
                                onClick = {}
                            )
                        }
                        isNeedsPerm -> {
                            MinimalButton(
                                text = "Allow Install",
                                onClick = {
                                    AppUpdateInstaller.openInstallPermissionSettings(appContext)
                                }
                            )
                        }
                        isReady -> {
                            MinimalButton(
                                text = "Install Update",
                                onClick = {
                                    AppUpdateInstaller.installExistingApk(appContext)
                                }
                            )
                        }
                        isFailed -> {
                            MinimalButton(
                                text = "Retry",
                                onClick = {
                                    AppUpdateInstaller.startDownloadAndInstall(appContext, updateInfo)
                                }
                            )
                        }
                        else -> {
                            MinimalButton(
                                text = if (updateInfo.apkDownloadUrl != null) "Install Update" else "Open Release",
                                onClick = {
                                    if (updateInfo.apkDownloadUrl != null) {
                                        AppUpdateInstaller.startDownloadAndInstall(appContext, updateInfo)
                                    } else {
                                        availableUpdate = null
                                        AppUpdateChecker.openUpdateUrl(appContext, updateInfo)
                                    }
                                }
                            )
                        }
                    }
                }
            )
        }

        if (whatsNewTitle != null && whatsNewBody != null) {
            AlertDialog(
                onDismissRequest = {
                    whatsNewTitle = null
                    whatsNewBody = null
                    coroutineScope.launch {
                        container.userPreferences.setLastSeenVersionCode(BuildConfig.VERSION_CODE)
                        container.userPreferences.clearPendingReleaseNotes()
                    }
                },
                containerColor = palette.surface,
                title = {
                    Text(
                        text = whatsNewTitle!!,
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.primaryText
                    )
                },
                text = {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 300.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = whatsNewBody!!,
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textPrimary
                        )
                    }
                },
                confirmButton = {
                    MinimalButton(
                        text = "Got it",
                        onClick = {
                            whatsNewTitle = null
                            whatsNewBody = null
                            coroutineScope.launch {
                                container.userPreferences.setLastSeenVersionCode(BuildConfig.VERSION_CODE)
                                container.userPreferences.clearPendingReleaseNotes()
                            }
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
                            text = "Step ${onboardingStep + 1} of 4",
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
                                    text = "All processing happens completely on your device; none of your messages, contacts, or personal details are ever sent to, stored on, or shared with any server.",
                                    style = MaterialTheme.typography.bodySmall.copy(color = palette.textPrimary)
                                )
                                Text(
                                    text = "The only time Notitia ever uses the internet is to check GitHub for app updates. If you'd prefer zero internet access at all, you can turn on Cut Internet Access in Settings anytime (just switch it off briefly when you want to check for an update for the app).",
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
                                            "Roll $codePreview (Enter 3-digit code like 123 / 212 for AM.SC.U4CSE25xxx matching)"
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
                                        text = "Next: Personalize",
                                        enabled = rollInput.isBlank() || parsedRollNum != null,
                                        onClick = { onboardingStep = 2 },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            2 -> {
                                val currentThemeMode by container.userPreferences.themeMode.collectAsStateWithLifecycle(
                                    initialValue = ThemeMode.CRIMSON_MIST
                                )
                                val onboardAppLock by container.userPreferences.appLockEnabled.collectAsStateWithLifecycle(
                                    initialValue = false
                                )
                                val onboardLiveMode by container.userPreferences.liveProgressDisplayMode.collectAsStateWithLifecycle(
                                    initialValue = LiveProgressDisplayMode.OFF
                                )
                                val onboardAutoRinger by container.userPreferences.autoClassRingerEnabled.collectAsStateWithLifecycle(
                                    initialValue = false
                                )
                                val onboardAutoRingerMode by container.userPreferences.autoClassRingerMode.collectAsStateWithLifecycle(
                                    initialValue = AutoClassRingerMode.VIBRATE
                                )
                                val onboardClassEndSoundEnabled by container.userPreferences.classEndNotificationEnabled.collectAsStateWithLifecycle(
                                    initialValue = false
                                )
                                val onboardClassEndSoundUri by container.userPreferences.classEndSoundUri.collectAsStateWithLifecycle(
                                    initialValue = UserPreferences.SOUND_REVECHO_DEFAULT
                                )

                                Text(
                                    text = "Personalize Notitia",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = "Pick a theme and quick preferences to get started.",
                                    style = MaterialTheme.typography.bodySmall.copy(color = palette.textSecondary)
                                )

                                Text(text = "Theme", style = MaterialTheme.typography.titleSmall)
                                @OptIn(ExperimentalLayoutApi::class)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    ThemeMode.entries.forEach { mode ->
                                        val (c1, c2) = themeSwatchColors(mode)
                                        val selected = currentThemeMode == mode
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (selected) palette.primarySoft else palette.surfaceSubtle,
                                            border = if (selected) BorderStroke(1.5.dp, palette.primary) else null,
                                            modifier = Modifier.clickable {
                                                coroutineScope.launch { container.userPreferences.setThemeMode(mode) }
                                            }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(16.dp)
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .drawBehind {
                                                            drawRect(color = c1)
                                                            val path = Path().apply {
                                                                moveTo(size.width, 0f)
                                                                lineTo(size.width, size.height)
                                                                lineTo(0f, size.height)
                                                                close()
                                                            }
                                                            drawPath(path = path, color = c2)
                                                        }
                                                )
                                                Text(
                                                    text = mode.label,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        color = if (selected) palette.primaryText else palette.textPrimary
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }

                                HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                        Text(text = "Biometric / Password Lock", style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            text = "Lock Notitia with fingerprint, face, PIN, or password.",
                                            style = MaterialTheme.typography.labelSmall.copy(color = palette.textSecondary)
                                        )
                                    }
                                    NotitiaSwitch(
                                        checked = onboardAppLock,
                                        onCheckedChange = { want ->
                                            val act = AppLockHelper.findFragmentActivity(appContext)
                                            if (want && !AppLockHelper.canAuthenticate(appContext)) {
                                                InAppNotificationCenter.show("Set up a phone PIN, password, or biometric first")
                                                return@NotitiaSwitch
                                            }
                                            if (act == null) {
                                                coroutineScope.launch { container.userPreferences.setAppLockEnabled(want) }
                                                return@NotitiaSwitch
                                            }
                                            val host = act as? MainActivity
                                            AppLockHelper.authenticate(
                                                activity = act,
                                                title = if (want) "Enable App Lock" else "Disable App Lock",
                                                subtitle = "Confirm your identity",
                                                onStartPrompt = { host?.setExternalAuthInProgress(true) },
                                                onFinishPrompt = { host?.setExternalAuthInProgress(false) },
                                                onSuccess = {
                                                    if (want) host?.markUnlockedFromSettings()
                                                    coroutineScope.launch { container.userPreferences.setAppLockEnabled(want) }
                                                },
                                                onErrorOrCancel = { }
                                            )
                                        }
                                    )
                                }

                                HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))

                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(text = "Live Class Countdown Pill", style = MaterialTheme.typography.titleSmall)
                                    @OptIn(ExperimentalLayoutApi::class)
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        val pillModes = listOf(
                                            LiveProgressDisplayMode.OFF,
                                            LiveProgressDisplayMode.LOCK_SCREEN,
                                            detectedPhoneBrand.preferredMode
                                        ).distinct()
                                        pillModes.forEach { m ->
                                            MinimalFilterPill(
                                                label = if (m == detectedPhoneBrand.preferredMode) detectedPhoneBrand.featureLabel else m.label,
                                                selected = onboardLiveMode == m,
                                                onClick = {
                                                    coroutineScope.launch {
                                                        container.userPreferences.setLiveProgressDisplayMode(m)
                                                        LiveProgressNotifier.refreshServiceState(appContext, m)
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }

                                HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                        Text(text = "Auto Vibrate / Silent in Class", style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            text = "Automatically switch during classes and return to sound on breaks.",
                                            style = MaterialTheme.typography.labelSmall.copy(color = palette.textSecondary)
                                        )
                                    }
                                    NotitiaSwitch(
                                        checked = onboardAutoRinger,
                                        onCheckedChange = { enabled ->
                                            coroutineScope.launch {
                                                container.userPreferences.setAutoClassRingerEnabled(enabled)
                                                ClassRingerScheduler.syncAndScheduleNext(appContext)
                                            }
                                        }
                                    )
                                }
                                if (onboardAutoRinger) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        AutoClassRingerMode.entries.forEach { mode ->
                                            MinimalFilterPill(
                                                label = mode.label,
                                                selected = onboardAutoRingerMode == mode,
                                                onClick = {
                                                    coroutineScope.launch {
                                                        container.userPreferences.setAutoClassRingerMode(mode)
                                                        ClassRingerScheduler.syncAndScheduleNext(appContext)
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }

                                HorizontalDivider(thickness = 0.7.dp, color = palette.divider.copy(alpha = 0.6f))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                        Text(text = "Class End Sound", style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            text = "Play a sound when classes end (no notification).",
                                            style = MaterialTheme.typography.labelSmall.copy(color = palette.textSecondary)
                                        )
                                    }
                                    NotitiaSwitch(
                                        checked = onboardClassEndSoundEnabled,
                                        onCheckedChange = { enabled ->
                                            coroutineScope.launch {
                                                container.userPreferences.setClassEndNotificationEnabled(enabled)
                                                ClassRingerScheduler.syncAndScheduleNext(appContext)
                                            }
                                        }
                                    )
                                }
                                if (onboardClassEndSoundEnabled) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(
                                            "Revecho" to UserPreferences.SOUND_REVECHO_DEFAULT,
                                            "Reverbercho" to UserPreferences.SOUND_REVERBERCHO_DEFAULT
                                        ).forEach { (label, uriVal) ->
                                            MinimalFilterPill(
                                                label = label,
                                                selected = onboardClassEndSoundUri == uriVal,
                                                onClick = {
                                                    coroutineScope.launch {
                                                        container.userPreferences.setClassEndSoundUri(uriVal)
                                                        val uri = SilentModeSoundPlayer.resolveClassEndSoundUri(appContext, uriVal)
                                                        SilentModeSoundPlayer.previewSoundUri(appContext, uri)
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }

                                Text(
                                    text = "You can change these and many other settings anytime in the Settings tab.",
                                    style = MaterialTheme.typography.labelSmall.copy(color = palette.primaryText)
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    MinimalTextButton(
                                        text = "Back",
                                        onClick = { onboardingStep = 1 }
                                    )
                                    MinimalButton(
                                        text = "Next: Permissions",
                                        onClick = { onboardingStep = 3 },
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
                                    text = "To keep your timetable, alerts, and live class bar working smoothly, Notitia needs a few Android permissions. Each one only powers features right on your phone, and you can turn off or revoke any of them anytime, especially if you aren't using the app for a while.",
                                    style = MaterialTheme.typography.bodySmall.copy(color = palette.textSecondary)
                                )
                                PermissionRow(
                                    title = "Notification Access",
                                    subtitle = if (listenerEnabled) "Enabled, reads only watched WhatsApp groups" else "Needed to spot class changes & deadlines from watched groups",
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
                                    subtitle = if (batteryUnrestricted) "Allowed" else "Recommended so reminders work reliably in the background",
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
                                        onClick = { onboardingStep = 2 }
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
    onSelect: (NotitiaRoute) -> Unit,
    externalLiftOffsetDp: Dp? = null,
    externalLiftNonce: Int = 0,
    onExternalLiftCleared: () -> Unit = {},
    onBarHeightMeasured: (Int) -> Unit = {}
) {
    val palette = NotitiaColors.current
    val density = LocalDensity.current
    val touchSlopPx = with(density) { 10.dp.toPx() }
    val flickConfirmPx = with(density) { 18.dp.toPx() }
    val barInnerPadPx = with(density) { 24.dp.toPx() }
    val swipeUpLiftThresholdPx = with(density) { 20.dp.toPx() }
    val postLiftHorizGuardPx = with(density) { 28.dp.toPx() }

    val currentSelectedIndex by rememberUpdatedState(selectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelect)

    var isFreeDragging by remember { mutableStateOf(false) }
    var dragPreviewIndex by remember { mutableIntStateOf(selectedIndex) }
    val targetPos = remember { mutableFloatStateOf(selectedIndex.toFloat()) }

    // Coupled lead + trail springs create a silky, jank-free elastic tail in either direction
    // with zero VelocityTracker noise and zero animationSpec flip-flops.
    val leadPos by animateFloatAsState(
        targetValue = targetPos.floatValue,
        animationSpec = spring(
            dampingRatio = 0.88f,
            stiffness = 1350f
        ),
        label = "nav_pill_lead"
    )
    val trailPos by animateFloatAsState(
        targetValue = targetPos.floatValue,
        animationSpec = spring(
            dampingRatio = 0.78f,
            stiffness = 240f
        ),
        label = "nav_pill_trail"
    )

    // Keep pill synced on taps, quick flicks, or external tab navigation
    LaunchedEffect(selectedIndex) {
        if (!isFreeDragging) {
            targetPos.floatValue = selectedIndex.toFloat()
            dragPreviewIndex = selectedIndex
        }
    }

    var barHeightPx by remember { mutableIntStateOf(0) }
    var barLiftLevel by remember { mutableIntStateOf(0) } // 0 = bottom, 1 = lifted, 2 = double-lifted
    var isPointerInteracting by remember { mutableStateOf(false) }
    var activityNonce by remember { mutableIntStateOf(0) }

    val barHeightDp = with(density) {
        (if (barHeightPx > 0) barHeightPx.toFloat() else 64.dp.toPx()).toDp()
    }
    val effectiveLiftTargetDp = when {
        externalLiftOffsetDp != null -> externalLiftOffsetDp
        barLiftLevel == 1 -> -barHeightDp * 1.45f
        barLiftLevel == 2 -> -barHeightDp * 2.90f
        else -> 0.dp
    }
    val isAnyLiftActive = barLiftLevel > 0 || externalLiftOffsetDp != null
    val currentIsAnyLiftActive by rememberUpdatedState(isAnyLiftActive)
    val currentOnExternalLiftCleared by rememberUpdatedState(onExternalLiftCleared)
    val barLiftOffsetY by animateDpAsState(
        targetValue = effectiveLiftTargetDp,
        animationSpec = spring(
            dampingRatio = 0.80f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "nav_bar_lift_y"
    )

    // Automatically fall back down after 1 second of inactivity while lifted
    LaunchedEffect(isAnyLiftActive, isPointerInteracting, activityNonce, externalLiftNonce) {
        if (isAnyLiftActive && !isPointerInteracting) {
            delay(1000L)
            barLiftLevel = 0
            onExternalLiftCleared()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .offset { IntOffset(0, barLiftOffsetY.roundToPx()) }
            .pointerInput(routes.size) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val pointerId = down.id
                    val startX = down.position.x
                    val downTime = down.uptimeMillis
                    var prevLocalY = down.position.y
                    var accumDy = 0f
                    var horizAnchorX = startX
                    var horizStartTime = downTime
                    val dragStartIndex = currentSelectedIndex
                    var latestFloatIndex = dragStartIndex.toFloat()
                    var claimingHorizontal = false
                    var freeDragActive = false
                    var liftHandledInGesture = false

                    val usableWidthPx = (size.width.toFloat() - barInnerPadPx)
                        .coerceAtLeast(size.width.toFloat() * 0.6f)
                    val tabWidthPx = (usableWidthPx / routes.size.coerceAtLeast(1))
                        .coerceAtLeast(1f)
                    // Dragging a little less than half the nav bar width sweeps smoothly from one end to the other
                    val halfBarPx = (usableWidthPx * 0.40f).coerceAtLeast(tabWidthPx)
                    val pixelsPerTab = (halfBarPx / routes.lastIndex.coerceAtLeast(1))
                        .coerceAtLeast(1f)

                    isPointerInteracting = true
                    activityNonce++

                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val ch = event.changes.firstOrNull { it.id == pointerId } ?: break

                            if (!ch.pressed) {
                                var targetIndex = dragStartIndex
                                if (claimingHorizontal) {
                                    if (freeDragActive) {
                                        targetIndex = latestFloatIndex.roundToInt().coerceIn(0, routes.lastIndex)
                                    } else {
                                        val dxFromHoriz = ch.position.x - horizAnchorX
                                        if (!liftHandledInGesture && abs(dxFromHoriz) >= flickConfirmPx) {
                                            // Quick flick always switches by exactly 1 menu
                                            targetIndex = (dragStartIndex + if (dxFromHoriz < 0f) 1 else -1)
                                                .coerceIn(0, routes.lastIndex)
                                        }
                                    }
                                    ch.consume()
                                }

                                targetPos.floatValue = targetIndex.toFloat()
                                dragPreviewIndex = targetIndex
                                isFreeDragging = false
                                if (targetIndex != dragStartIndex) {
                                    currentOnSelect(routes[targetIndex])
                                }
                                // Keep the lifted bar up on long drags too; swipe down or 1s inactivity drops it.
                                break
                            }

                            val frameDy = ch.position.y - prevLocalY
                            prevLocalY = ch.position.y
                            if (!liftHandledInGesture && !claimingHorizontal) {
                                accumDy += frameDy
                            }
                            val dxFromStart = ch.position.x - startX

                            // Swipe up on the navigation bar lifts it (up to 2 levels); swipe down drops all the way to 0
                            if (!claimingHorizontal && !liftHandledInGesture) {
                                if (accumDy <= -swipeUpLiftThresholdPx && abs(accumDy) > abs(dxFromStart) * 1.15f) {
                                    barLiftLevel = (barLiftLevel + 1).coerceAtMost(2)
                                    liftHandledInGesture = true
                                    activityNonce++
                                    horizAnchorX = ch.position.x
                                    horizStartTime = ch.uptimeMillis
                                    ch.consume()
                                    continue
                                } else if (currentIsAnyLiftActive && accumDy >= swipeUpLiftThresholdPx && abs(accumDy) > abs(dxFromStart) * 1.2f) {
                                    barLiftLevel = 0
                                    currentOnExternalLiftCleared()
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
                                    horizStartTime = ch.uptimeMillis
                                    ch.consume()
                                }
                            } else {
                                ch.consume()
                            }

                            if (claimingHorizontal) {
                                val now = ch.uptimeMillis
                                val horizElapsed = now - horizStartTime
                                val dxHoriz = ch.position.x - horizAnchorX

                                // Single smooth continuous linear mapping: 50% bar drag = full end-to-end sweep
                                val rawDeltaTabs = -dxHoriz / pixelsPerTab
                                latestFloatIndex = (dragStartIndex + rawDeltaTabs)
                                    .coerceIn(0f, routes.lastIndex.toFloat())

                                // Enter smooth free-drag cleanly (quick short flicks stay 1-step)
                                if (!freeDragActive && (horizElapsed >= 140L || abs(dxHoriz) >= tabWidthPx * 0.85f)) {
                                    freeDragActive = true
                                    isFreeDragging = true
                                }

                                if (freeDragActive) {
                                    dragPreviewIndex = latestFloatIndex.roundToInt().coerceIn(0, routes.lastIndex)
                                    targetPos.floatValue = latestFloatIndex
                                }
                            }
                        }
                    } finally {
                        if (isFreeDragging) {
                            isFreeDragging = false
                            targetPos.floatValue = currentSelectedIndex.toFloat()
                        }
                        isPointerInteracting = false
                        activityNonce++
                    }
                }
            }
    ) {
        val isPixelMode = LocalPixelArtMode.current
        val activeDisplayIndex = if (isFreeDragging) dragPreviewIndex else selectedIndex
        val navShellModifier = if (isPixelMode) {
            Modifier
                .fillMaxWidth()
                .onSizeChanged {
                    barHeightPx = it.height
                    onBarHeightMeasured(it.height)
                }
                .pixelNineSliceBackground(
                    fillColor = palette.surface.copy(alpha = 0.96f),
                    pixelScaleDp = 2.dp,
                    borderless = false
                )
        } else {
            Modifier
                .fillMaxWidth()
                .onSizeChanged {
                    barHeightPx = it.height
                    onBarHeightMeasured(it.height)
                }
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

                    // Clamp elastic tail length so it feels sleek and stretchy, never overly wide
                    val maxTailTabs = 0.85f
                    val clampedTrail = trailPos.coerceIn(leadPos - maxTailTabs, leadPos + maxTailTabs)
                    val minPos = minOf(leadPos, clampedTrail).coerceIn(0f, routes.lastIndex.toFloat())
                    val maxPos = maxOf(leadPos, clampedTrail).coerceIn(0f, routes.lastIndex.toFloat())

                    val pillLeft = (tabWidth * minPos + 3.dp)
                        .coerceIn(0.dp, (maxWidth - baseWidthDp).coerceAtLeast(0.dp))
                    val pillRight = (tabWidth * (maxPos + 1f) - 3.dp)
                        .coerceIn((pillLeft + baseWidthDp).coerceAtMost(maxWidth), maxWidth)
                    val pillWidth = (pillRight - pillLeft)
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
                            val selected = idx == activeDisplayIndex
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
                                            if (isAnyLiftActive) {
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
