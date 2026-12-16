package de.dataport.argus.update

data class AppUpdateAsset(
    val releaseTag: String,
    val versionName: String,
    val versionCode: Int,
    val name: String,
    val url: String,
    val size: Long,
    val checksumUrl: String,
    val releaseNotesUrl: String
)

sealed interface AppUpdatePlan {
    data object Current : AppUpdatePlan
    data class Available(val asset: AppUpdateAsset) : AppUpdatePlan
    data class Unavailable(val reason: String) : AppUpdatePlan
}

data class PreparedAppUpdate(
    val asset: AppUpdateAsset,
    val sha256: String,
    val apkPath: String
)
