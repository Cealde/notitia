package com.notitia.app.domain.security

import android.app.KeyguardManager
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

object AppLockHelper {

    fun allowedAuthenticators(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        }
    }

    fun canAuthenticate(context: Context): Boolean {
        val biometricResult = runCatching {
            BiometricManager.from(context).canAuthenticate(allowedAuthenticators())
        }.getOrDefault(BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE)

        if (biometricResult == BiometricManager.BIOMETRIC_SUCCESS) return true

        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return keyguard?.isDeviceSecure == true
    }

    fun findFragmentActivity(context: Context): FragmentActivity? {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is FragmentActivity) return current
            current = current.baseContext
        }
        return current as? FragmentActivity
    }

    fun authenticate(
        activity: FragmentActivity,
        title: String = "Unlock Notitia",
        subtitle: String = "Verify with fingerprint, face, or phone password",
        onStartPrompt: () -> Unit = {},
        onFinishPrompt: () -> Unit = {},
        onSuccess: () -> Unit,
        onErrorOrCancel: (String?) -> Unit
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onFinishPrompt()
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onFinishPrompt()
                    val isCancel = errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                        errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                        errorCode == BiometricPrompt.ERROR_CANCELED
                    onErrorOrCancel(if (isCancel) null else errString.toString())
                }

                override fun onAuthenticationFailed() {
                    // System dialog displays retry feedback; keep waiting until success or error.
                }
            }
        )

        val infoResult = runCatching {
            val builder = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setAllowedAuthenticators(allowedAuthenticators())
            } else {
                @Suppress("DEPRECATION")
                builder.setDeviceCredentialAllowed(true)
            }
            builder.build()
        }

        val promptInfo = infoResult.getOrElse { err ->
            onFinishPrompt()
            onErrorOrCancel(err.localizedMessage ?: "Biometric unlock unavailable")
            return
        }

        onStartPrompt()
        runCatching {
            prompt.authenticate(promptInfo)
        }.onFailure { err ->
            onFinishPrompt()
            onErrorOrCancel(err.localizedMessage ?: "Unable to launch unlock prompt")
        }
    }
}
