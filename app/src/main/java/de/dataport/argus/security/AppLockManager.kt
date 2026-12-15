package de.dataport.argus.security

import android.content.Context
import android.os.SystemClock
import de.dataport.argus.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AppLockManager internal constructor(
    initiallyLocked: Boolean,
    private val elapsedRealtime: () -> Long,
    initiallyEnabled: Boolean = true,
    private val developmentOverrideAllowed: Boolean = false,
    private val persistEnabled: (Boolean) -> Unit = {}
) {
    companion object {
        fun production(context: Context): AppLockManager {
            val preferences = context.getSharedPreferences(
                PREFERENCES_NAME,
                Context.MODE_PRIVATE
            )
            val developmentOverrideAllowed = BuildConfig.DEBUG
            val enabled = if (developmentOverrideAllowed) {
                preferences.getBoolean(ENABLED_KEY, false)
            } else {
                true
            }
            return AppLockManager(
                initiallyLocked = enabled,
                elapsedRealtime = SystemClock::elapsedRealtime,
                initiallyEnabled = enabled,
                developmentOverrideAllowed = developmentOverrideAllowed,
                persistEnabled = {
                    preferences.edit().putBoolean(ENABLED_KEY, it).apply()
                }
            )
        }

        internal fun unlockedForTests() =
            AppLockManager(
                initiallyLocked = false,
                elapsedRealtime = { 0L },
                initiallyEnabled = false
            )

        internal const val PREFERENCES_NAME = "argus_development"
        internal const val ENABLED_KEY = "app_lock_enabled"
    }

    private val mutableState = MutableStateFlow(AppLockState(initiallyLocked))
    private var backgroundedAt: Long? = null
    private val mutableEnabled = MutableStateFlow(initiallyEnabled)

    val state: StateFlow<AppLockState> = mutableState.asStateFlow()
    val enabled: StateFlow<Boolean> = mutableEnabled.asStateFlow()

    fun onBackground() {
        backgroundedAt = elapsedRealtime()
    }

    fun onForeground() {
        if (!mutableEnabled.value) return
        val pausedAt = backgroundedAt
        backgroundedAt = null
        if (pausedAt != null && AppLockPolicy.shouldLockAfterBackground(pausedAt, elapsedRealtime())) {
            lock()
        }
    }

    fun lock() {
        if (!mutableEnabled.value) return
        mutableState.value = AppLockState(locked = true)
    }

    fun showError(message: String) {
        mutableState.value = AppLockState(locked = true, errorMessage = message)
    }

    fun unlock() {
        mutableState.value = AppLockState(locked = false)
    }

    fun requireUnlocked() {
        if (!mutableEnabled.value) return
        check(!mutableState.value.locked) {
            "Bitte die App zuerst entsperren."
        }
    }

    fun setDevelopmentEnabled(enabled: Boolean) {
        check(developmentOverrideAllowed) {
            "Die App-Sperre kann in Release-Builds nicht deaktiviert werden."
        }
        mutableEnabled.value = enabled
        persistEnabled(enabled)
        if (enabled) lock() else unlock()
    }
}
