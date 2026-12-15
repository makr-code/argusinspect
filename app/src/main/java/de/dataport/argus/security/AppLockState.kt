package de.dataport.argus.security

data class AppLockState(
    val locked: Boolean,
    val errorMessage: String? = null
)

internal object AppLockPolicy {
    const val LOCK_TIMEOUT_MILLIS = 120_000L

    fun shouldLockAfterBackground(backgroundedAt: Long, foregroundedAt: Long): Boolean =
        foregroundedAt - backgroundedAt >= LOCK_TIMEOUT_MILLIS
}
