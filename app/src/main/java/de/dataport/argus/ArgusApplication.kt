package de.dataport.argus

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import de.dataport.argus.backup.BackupRestoreBootstrap

@HiltAndroidApp
class ArgusApplication : Application() {
    override fun onCreate() {
        BackupRestoreBootstrap.applyPending(this)
        super.onCreate()
    }
}
