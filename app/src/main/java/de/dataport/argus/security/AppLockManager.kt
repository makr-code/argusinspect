package de.dataport.argus.security

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AppLockManager internal constructor(
    initiallyLocked: Boolean,
    private val elapsedRealtime: () -> Long
) {
    companion object {
        fun production() = AppLockManager(initiallyLocked = true, elapsedRealtime = SystemClock::elapsedRealtime)

        internal fun unlockedForTests() =
            AppLockManager(initiallyLocked = false, elapsedRealtime = { 0L })
    }

    private val mutableState = MutableStateFlow(AppLockState(initiallyLocked))
    private var backgroundedAt: Long? = null

    val state: StateFlow<AppLockState> = mutableState.asStateFlow()

    fun onBackground() {
        backgroundedAt = elapsedRealtime()
    }

    fun onForeground() {
        val pausedAt = backgroundedAt
        backgroundedAt = null
        if (pausedAt != null && AppLockPolicy.shouldLockAfterBackground(pausedAt, elapsedRealtime())) {
            lock()
        }
    }

    fun lock() {
        mutableState.value = AppLockState(locked = true)
    }

    fun showError(message: String) {
        mutableState.value = AppLockState(locked = true, errorMessage = message)
    }

    fun unlock() {
        mutableState.value = AppLockState(locked = false)
    }

    fun requireUnlocked() {
        check(!mutableState.value.locked) {
            "Bitte die App zuerst entsperren."
        }
    }
}
