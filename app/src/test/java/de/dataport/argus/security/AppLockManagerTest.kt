package de.dataport.argus.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockManagerTest {
    @Test
    fun productionStateStartsLockedOnColdStart() {
        val manager = AppLockManager(initiallyLocked = true, elapsedRealtime = { 0L })

        assertTrue(manager.state.value.locked)
    }

    @Test
    fun foregroundTransitionDoesNotLockBeforeTwoMinuteTimeout() {
        var now = 1_000L
        val manager = AppLockManager(initiallyLocked = false, elapsedRealtime = { now })

        manager.onBackground()
        now += AppLockPolicy.LOCK_TIMEOUT_MILLIS - 1
        manager.onForeground()

        assertFalse(manager.state.value.locked)
    }

    @Test
    fun foregroundTransitionLocksAtTwoMinuteTimeout() {
        var now = 5_000L
        val manager = AppLockManager(initiallyLocked = false, elapsedRealtime = { now })

        manager.onBackground()
        now += AppLockPolicy.LOCK_TIMEOUT_MILLIS
        manager.onForeground()

        assertTrue(manager.state.value.locked)
    }

    @Test
    fun successfulAuthenticationClearsLockAndError() {
        val manager = AppLockManager(initiallyLocked = true, elapsedRealtime = { 0L })
        manager.showError("Fehler")

        manager.unlock()

        assertEquals(AppLockState(locked = false, errorMessage = null), manager.state.value)
        assertNull(manager.state.value.errorMessage)
    }
}
