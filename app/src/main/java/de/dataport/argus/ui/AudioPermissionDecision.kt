package de.dataport.argus.ui

internal enum class AudioPermissionOutcome {
    GRANT_START,
    DENY_RETRY,
    DENY_SETTINGS,
    DENY_STALE
}

internal fun decideAudioPermission(
    granted: Boolean,
    shouldShowRationale: Boolean,
    activeTargetStillValid: Boolean
): AudioPermissionOutcome = when {
    !activeTargetStillValid -> AudioPermissionOutcome.DENY_STALE
    granted -> AudioPermissionOutcome.GRANT_START
    shouldShowRationale -> AudioPermissionOutcome.DENY_RETRY
    else -> AudioPermissionOutcome.DENY_SETTINGS
}
