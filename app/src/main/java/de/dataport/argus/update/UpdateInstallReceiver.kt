package de.dataport.argus.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.widget.Toast

class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE
        )
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val text = if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.let {
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(it)
                "Android fordert die Update-Bestätigung an."
            } ?: "Update-Bestätigung konnte nicht geöffnet werden."
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            "ARGUS wurde aktualisiert."
        } else {
            "ARGUS-Update fehlgeschlagen: ${message ?: "Unbekannter Fehler"}"
        }
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }
}
