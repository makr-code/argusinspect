package de.dataport.argus.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import de.dataport.argus.data.local.MediaAttachmentEntity
import de.dataport.argus.data.repository.verifiedInspectionMedia
import de.dataport.argus.data.repository.verifiedPackageMedia
import de.dataport.argus.domain.model.PackageMedia
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface MediaAccessItem {
    val fileName: String
    val mediaType: String
    fun verifiedFile(filesDirectory: File, ensureActive: () -> Unit): File

    data class Packaged(val media: PackageMedia) : MediaAccessItem {
        override val fileName get() = media.fileName
        override val mediaType get() = media.mediaType
        override fun verifiedFile(filesDirectory: File, ensureActive: () -> Unit): File =
            verifiedPackageMedia(File(filesDirectory, "package_media"), media, ensureActive)
    }

    data class Inspection(val media: MediaAttachmentEntity) : MediaAccessItem {
        override val fileName get() = media.fileName
        override val mediaType get() = media.mediaType
        override fun verifiedFile(filesDirectory: File, ensureActive: () -> Unit): File =
            verifiedInspectionMedia(File(filesDirectory, "media"), media, ensureActive)
    }
}

@Composable
internal fun MediaAccessDialogs(item: MediaAccessItem?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var external by remember(item) { mutableStateOf(item != null && !supportsImagePreview(item.mediaType)) }
    var error by remember(item) { mutableStateOf<String?>(null) }
    var opening by remember(item) { mutableStateOf(false) }
    if (item == null) return

    if (!external && error == null) {
        PackageImagePreview(item, onDismiss, onOpenExternal = { external = true })
    } else if (error == null && !opening) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Datei extern öffnen") },
            text = { Text("Eine andere App erhält Lesezugriff auf „${item.fileName}“. Sie kann eine Kopie speichern oder weitergeben. Nur vertrauenswürdige Apps verwenden.") },
            confirmButton = {
                TextButton(onClick = {
                    opening = true
                    scope.launch {
                        try {
                            val file = withContext(Dispatchers.IO) {
                                val job = currentCoroutineContext()
                                item.verifiedFile(context.filesDir) { job.ensureActive() }
                            }
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, item.mediaType)
                                clipData = ClipData.newRawUri(item.fileName, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, "Datei öffnen mit"))
                            onDismiss()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: ActivityNotFoundException) {
                            error = "Keine geeignete App zum Öffnen der Datei gefunden."
                        } catch (_: IOException) {
                            error = "Die Mediendatei konnte nicht gelesen werden."
                        } catch (e: IllegalArgumentException) {
                            error = e.message ?: "Die Mediendatei ist ungültig."
                        } catch (e: IllegalStateException) {
                            error = e.message ?: "Die Mediendatei konnte nicht geprüft werden."
                        } catch (_: SecurityException) {
                            error = "Der Zugriff auf die Mediendatei wurde verweigert."
                        } finally {
                            opening = false
                        }
                    }
                }) { Text("App auswählen") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
        )
    }
    if (opening) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Datei wird geprüft") },
            text = { Text("Die Integrität der Mediendatei wird überprüft.") },
            confirmButton = {}
        )
    }
    error?.let { message ->
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Datei kann nicht geöffnet werden") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } }
        )
    }
}

@Composable
internal fun MediaAccessLink(item: MediaAccessItem, label: String = item.fileName, onOpen: () -> Unit) {
    TextButton(onClick = onOpen) {
        Text("$label (${item.mediaType}) ${if (supportsImagePreview(item.mediaType)) "ansehen" else "öffnen"}")
    }
}
