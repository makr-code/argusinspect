package de.dataport.argus.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioPermissionDecisionTest {
    @Test
    fun grantedValidTargetStartsCapture() {
        assertEquals(
            AudioPermissionOutcome.GRANT_START,
            decideAudioPermission(
                granted = true,
                shouldShowRationale = false,
                activeTargetStillValid = true
            )
        )
    }

    @Test
    fun deniedRationaleOffersRetry() {
        assertEquals(
            AudioPermissionOutcome.DENY_RETRY,
            decideAudioPermission(
                granted = false,
                shouldShowRationale = true,
                activeTargetStillValid = true
            )
        )
    }

    @Test
    fun deniedWithoutRationaleOffersSettings() {
        assertEquals(
            AudioPermissionOutcome.DENY_SETTINGS,
            decideAudioPermission(
                granted = false,
                shouldShowRationale = false,
                activeTargetStillValid = true
            )
        )
    }

    @Test
    fun changedTargetIsStaleEvenWhenPermissionWasGranted() {
        assertEquals(
            AudioPermissionOutcome.DENY_STALE,
            decideAudioPermission(
                granted = true,
                shouldShowRationale = true,
                activeTargetStillValid = false
            )
        )
    }
}
