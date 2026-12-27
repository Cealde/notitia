package com.notitia.app.domain.appearance

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Switches the app's launcher icon and launch splash screen between the smooth
 * Notitia logo (MainActivityDefault) and the pixelised HD-gradient Notitia logo
 * (MainActivityPixel) via activity aliases.
 */
object AppIconSwitcher {
    private const val DEFAULT_ALIAS = "com.notitia.app.MainActivityDefault"
    private const val PIXEL_ALIAS = "com.notitia.app.MainActivityPixel"

    @Volatile
    private var pendingPixelArtMode: Boolean? = null

    fun needsSync(context: Context, pixelArtMode: Boolean): Boolean {
        val pm = context.packageManager
        val defaultComp = ComponentName(context.packageName, DEFAULT_ALIAS)
        val pixelComp = ComponentName(context.packageName, PIXEL_ALIAS)
        val desiredDefault = if (pixelArtMode) {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }
        val desiredPixel = if (pixelArtMode) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        return pm.getComponentEnabledSetting(defaultComp) != desiredDefault ||
            pm.getComponentEnabledSetting(pixelComp) != desiredPixel
    }

    /**
     * Defers changing the active launcher activity-alias until the app moves to the background.
     * Calling setComponentEnabledSetting while the active alias is in the foreground causes
     * Android / OEM launchers (e.g., Samsung One UI) to kill the app immediately.
     */
    fun scheduleLauncherIconSync(pixelArtMode: Boolean) {
        pendingPixelArtMode = pixelArtMode
    }

    fun scheduleLauncherIconSync(context: Context, pixelArtMode: Boolean) {
        // If toggling back leaves the launcher icon identical to what's already active,
        // clear the pending switch so we never touch PackageManager or risk closing the app.
        pendingPixelArtMode = if (needsSync(context, pixelArtMode)) pixelArtMode else null
    }

    fun applyPendingLauncherIconSync(context: Context) {
        val target = pendingPixelArtMode ?: return
        pendingPixelArtMode = null
        if (!needsSync(context.applicationContext, target)) return
        runCatching { syncLauncherIcon(context.applicationContext, target) }
    }

    fun syncLauncherIcon(context: Context, pixelArtMode: Boolean) {
        val pm = context.packageManager
        val defaultComp = ComponentName(context.packageName, DEFAULT_ALIAS)
        val pixelComp = ComponentName(context.packageName, PIXEL_ALIAS)

        val desiredDefault = if (pixelArtMode) {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }
        val desiredPixel = if (pixelArtMode) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }

        // Only update when state actually differs so we don't trigger unnecessary launcher reloads.
        // Enable the target alias FIRST so there's never a moment with zero launcher icons.
        if (pixelArtMode) {
            if (pm.getComponentEnabledSetting(pixelComp) != desiredPixel) {
                pm.setComponentEnabledSetting(pixelComp, desiredPixel, PackageManager.DONT_KILL_APP)
            }
            if (pm.getComponentEnabledSetting(defaultComp) != desiredDefault) {
                pm.setComponentEnabledSetting(defaultComp, desiredDefault, PackageManager.DONT_KILL_APP)
            }
        } else {
            if (pm.getComponentEnabledSetting(defaultComp) != desiredDefault) {
                pm.setComponentEnabledSetting(defaultComp, desiredDefault, PackageManager.DONT_KILL_APP)
            }
            if (pm.getComponentEnabledSetting(pixelComp) != desiredPixel) {
                pm.setComponentEnabledSetting(pixelComp, desiredPixel, PackageManager.DONT_KILL_APP)
            }
        }
    }
}
