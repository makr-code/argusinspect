package de.dataport.argus

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import de.dataport.argus.security.AppLockManager
import de.dataport.argus.ui.AppLockScreen
import de.dataport.argus.ui.ArgusApp
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    @Inject
    lateinit var appLockManager: AppLockManager

    private val allowedAuthenticators =
        BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL

    private var pendingAuthenticatedAction: (() -> Unit)? = null
    private var authenticationInProgress = false
    private lateinit var biometricPrompt: BiometricPrompt

    private val promptInfo by lazy {
        BiometricPrompt.PromptInfo.Builder()
            .setTitle("ARGUS entsperren")
            .setSubtitle("Geräteanmeldung oder biometrische Bestätigung")
            .setAllowedAuthenticators(allowedAuthenticators)
            .build()
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        biometricPrompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            authenticationCallback
        )
        setContent {
            val lockState = appLockManager.state.collectAsStateWithLifecycle().value
            if (lockState.locked) {
                AppLockScreen(
                    state = lockState,
                    onUnlock = ::authenticate,
                    onOpenSettings = {
                        startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
                    }
                )
            } else {
                ArgusApp(
                    windowSizeClass = calculateWindowSizeClass(this),
                    reauthenticate = ::authenticateForSensitiveAction
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        appLockManager.onForeground()
    }

    override fun onStop() {
        appLockManager.onBackground()
        super.onStop()
    }

    override fun onDestroy() {
        authenticationInProgress = false
        pendingAuthenticatedAction = null
        super.onDestroy()
    }

    private fun authenticateForSensitiveAction(onAuthenticated: () -> Unit) {
        if (!appLockManager.enabled.value) {
            onAuthenticated()
            return
        }
        if (authenticationInProgress) return
        pendingAuthenticatedAction = onAuthenticated
        authenticate()
    }

    private fun authenticate() {
        if (authenticationInProgress) return
        when (
            BiometricManager.from(this).canAuthenticate(allowedAuthenticators)
        ) {
            BiometricManager.BIOMETRIC_SUCCESS -> {
                authenticationInProgress = true
                biometricPrompt.authenticate(promptInfo)
            }
            else -> {
                pendingAuthenticatedAction = null
                reportAuthenticationProblem(
                    "Auf diesem Gerät ist keine Geräte- oder biometrische Anmeldung eingerichtet."
                )
            }
        }
    }

    private val authenticationCallback = object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
            authenticationInProgress = false
            appLockManager.unlock()
            pendingAuthenticatedAction?.invoke()
            pendingAuthenticatedAction = null
        }

        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
            authenticationInProgress = false
            pendingAuthenticatedAction = null
            reportAuthenticationProblem(
                if (errorCode == BiometricPrompt.ERROR_CANCELED ||
                    errorCode == BiometricPrompt.ERROR_USER_CANCELED
                ) {
                    "Authentifizierung abgebrochen."
                } else {
                    "Authentifizierung nicht möglich. Bitte erneut versuchen."
                }
            )
        }

        override fun onAuthenticationFailed() {
            reportAuthenticationProblem("Identität konnte nicht bestätigt werden.")
        }
    }

    private fun reportAuthenticationProblem(message: String) {
        if (appLockManager.state.value.locked) {
            appLockManager.showError(message)
        } else {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
    }
}
