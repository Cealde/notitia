package com.notitia.app

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notitia.app.domain.appearance.AppIconSwitcher
import com.notitia.app.domain.reminder.NotitiaNotificationRouter
import com.notitia.app.domain.update.AppUpdateInstaller
import com.notitia.app.domain.security.AppLockHelper
import com.notitia.app.service.ListenerHealthTracker
import com.notitia.app.service.WhatsAppListenerService
import com.notitia.app.ui.components.MinimalButton
import com.notitia.app.ui.navigation.NotitiaAppRoot
import androidx.compose.runtime.CompositionLocalProvider
import com.notitia.app.data.preferences.TimeFormatMode
import com.notitia.app.ui.theme.LocalUse24HourTime
import com.notitia.app.ui.theme.NotitiaColors
import com.notitia.app.ui.theme.NotitiaTheme
import com.notitia.app.ui.theme.ThemeMode
import com.notitia.app.ui.theme.TimeFormatHelper

class MainActivity : FragmentActivity() {

    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    private var isUnlocked by mutableStateOf(false)
    private var isAuthenticating by mutableStateOf(false)
    private var hasAutoPromptedForSession by mutableStateOf(false)
    private var lockStatusMessage by mutableStateOf<String?>(null)
    private var requestedTab by mutableStateOf<String?>(null)
    private var requestedTabTrigger by mutableIntStateOf(0)
    private var requestedAutoDownloadTrigger by mutableIntStateOf(0)

    fun setExternalAuthInProgress(active: Boolean) {
        isAuthenticating = active
    }

    fun markUnlockedFromSettings() {
        isUnlocked = true
        hasAutoPromptedForSession = true
        lockStatusMessage = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { enableEdgeToEdge() }
        askNotificationPermissionIfNeeded()

        val appContainer = (application as NotitiaApplication).container
        val openTab = intent?.getStringExtra("open_tab")
        val openSubTab = intent?.getStringExtra("open_subtab")
        val autoDownload = intent?.getBooleanExtra("auto_download_update", false) == true
        if (!openTab.isNullOrBlank()) {
            requestedTab = openTab
            requestedTabTrigger++
            NotitiaNotificationRouter.emit(openTab, openSubTab)
        }
        if (autoDownload) {
            requestedAutoDownloadTrigger++
        }

        setContent {
            val themeMode by appContainer.userPreferences.themeMode.collectAsStateWithLifecycle(
                initialValue = ThemeMode.CRIMSON_MIST
            )
            val pixelArtMode by appContainer.userPreferences.pixelArtMode.collectAsStateWithLifecycle(
                initialValue = false
            )
            val appLockEnabled by appContainer.userPreferences.appLockEnabled.collectAsStateWithLifecycle(
                initialValue = null
            )
            val timeFormatMode by appContainer.userPreferences.timeFormatMode.collectAsStateWithLifecycle(
                initialValue = TimeFormatMode.SYSTEM
            )
            val use24Hour = remember(timeFormatMode) {
                TimeFormatHelper.resolveUse24Hour(this@MainActivity, timeFormatMode)
            }

            // Smooth full-app fade out -> swap Pixel Art / Standard -> fade in
            // without recreating the NavHost or losing the current screen/scroll position.
            var renderedPixelMode by remember { mutableStateOf(pixelArtMode) }
            val modeFadeAlpha = remember { Animatable(1f) }
            LaunchedEffect(pixelArtMode) {
                if (pixelArtMode != renderedPixelMode) {
                    modeFadeAlpha.animateTo(0f, animationSpec = tween(durationMillis = 160))
                    renderedPixelMode = pixelArtMode
                    modeFadeAlpha.animateTo(1f, animationSpec = tween(durationMillis = 220))
                }
            }

            NotitiaTheme(themeMode = themeMode, pixelArtMode = renderedPixelMode) {
                CompositionLocalProvider(LocalUse24HourTime provides use24Hour) {
                val palette = NotitiaColors.current
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(palette.background)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = modeFadeAlpha.value }
                    ) {
                        when (appLockEnabled) {
                            null -> {
                                // Brief blank surface matching theme while DataStore reads initial lock preference
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(palette.background)
                                )
                            }
                            true -> {
                                if (isUnlocked) {
                                    NotitiaAppRoot(
                                        container = appContainer,
                                        initialTab = requestedTab,
                                        tabTrigger = requestedTabTrigger,
                                        autoDownloadTrigger = requestedAutoDownloadTrigger
                                    )
                                } else {
                                    LaunchedEffect(appLockEnabled, isUnlocked) {
                                        if (!isUnlocked && !hasAutoPromptedForSession && !isAuthenticating) {
                                            hasAutoPromptedForSession = true
                                            launchUnlockPrompt()
                                        }
                                    }
                                    NotitiaAppLockOverlay(
                                        statusMessage = lockStatusMessage,
                                        onUnlockClick = { launchUnlockPrompt() }
                                    )
                                }
                            }
                            false -> {
                                NotitiaAppRoot(
                                    container = appContainer,
                                    initialTab = requestedTab,
                                    tabTrigger = requestedTabTrigger,
                                    autoDownloadTrigger = requestedAutoDownloadTrigger
                                )
                            }
                        }
                    }
                }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val tab = intent.getStringExtra("open_tab")
        val subTab = intent.getStringExtra("open_subtab")
        val autoDownload = intent.getBooleanExtra("auto_download_update", false) == true
        if (!tab.isNullOrBlank()) {
            requestedTab = tab
            requestedTabTrigger++
            NotitiaNotificationRouter.emit(tab, subTab)
        }
        if (autoDownload) {
            requestedAutoDownloadTrigger++
        }
    }

    private fun launchUnlockPrompt() {
        if (isAuthenticating) return
        if (!AppLockHelper.canAuthenticate(this)) {
            isUnlocked = true
            return
        }
        lockStatusMessage = null
        AppLockHelper.authenticate(
            activity = this,
            title = "Unlock Notitia",
            subtitle = "Use your fingerprint, face unlock, PIN, or password",
            onStartPrompt = { isAuthenticating = true },
            onFinishPrompt = { isAuthenticating = false },
            onSuccess = {
                isUnlocked = true
                lockStatusMessage = null
            },
            onErrorOrCancel = { err ->
                isUnlocked = false
                lockStatusMessage = err ?: "Tap Unlock to verify your identity"
            }
        )
    }

    override fun onResume() {
        super.onResume()
        ensureListenerBoundAndSynced()
        AppUpdateInstaller.resumePendingInstallIfAllowed(this)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !isAuthenticating) {
            isUnlocked = false
            hasAutoPromptedForSession = false
            AppIconSwitcher.applyPendingLauncherIconSync(applicationContext)
        }
    }

    private fun ensureListenerBoundAndSynced() {
        runCatching {
            val cn = ComponentName(this, WhatsAppListenerService::class.java)
            val enabledListeners = Settings.Secure.getString(
                contentResolver,
                "enabled_notification_listeners"
            ).orEmpty()
            val isGranted = enabledListeners.split(':').any { it.equals(cn.flattenToString(), ignoreCase = true) }
            if (isGranted) {
                if (!ListenerHealthTracker.state.value.isConnected) {
                    NotificationListenerService.requestRebind(cn)
                } else {
                    ListenerHealthTracker.syncActiveNotificationsNow()
                }
            }
        }
    }

    private fun askNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                val granted = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) {
                    requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }
}

@Composable
private fun NotitiaAppLockOverlay(
    statusMessage: String?,
    onUnlockClick: () -> Unit
) {
    val palette = NotitiaColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(horizontal = 28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth()
        ) {
            Surface(
                color = palette.primarySoft,
                shape = CircleShape,
                modifier = Modifier.size(68.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = "Locked",
                        tint = palette.primaryText,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = "Notitia is locked",
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = statusMessage ?: "Verify with fingerprint, face unlock, PIN, or password to open",
                style = MaterialTheme.typography.bodyMedium.copy(color = palette.textSecondary),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))
            MinimalButton(
                text = "Unlock",
                onClick = onUnlockClick
            )
        }
    }
}
