package de.dataport.argus.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Singleton
class AppUpdateInstaller @Inject constructor(
    @ApplicationContext private val context: Context
) {
    suspend fun install(prepared: PreparedAppUpdate) = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(
            PackageInstaller.SessionParams.MODE_FULL_INSTALL
        ).apply {
            setAppPackageName(context.packageName)
        }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                File(prepared.apkPath).inputStream().buffered().use { input ->
                    session.openWrite("base.apk", 0, File(prepared.apkPath).length()).use { output ->
                        input.copyTo(output)
                        session.fsync(output)
                    }
                }
            }
        } catch (failure: Throwable) {
            installer.abandonSession(sessionId)
            throw failure
        }
        val intent = Intent(context, UpdateInstallReceiver::class.java).apply {
            action = "de.dataport.argus.UPDATE_INSTALL_RESULT"
        }
        val pending = PendingIntent.getBroadcast(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        installer.openSession(sessionId).use { session -> session.commit(pending.intentSender) }
    }
}
