package de.dataport.argus.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import de.dataport.argus.domain.model.inlineQuestionImageTypes
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal fun supportsImagePreview(mime: String): Boolean = mime in inlineQuestionImageTypes

internal fun imageSampleSize(width: Int, height: Int): Int {
    require(width > 0 && height > 0) { "Ungültige Bildabmessungen." }
    val limit = 2048
    var sample = 1
    while ((width.toLong() + sample - 1) / sample > limit ||
        (height.toLong() + sample - 1) / sample > limit
    ) {
        sample *= 2
    }
    return sample
}

private sealed interface PreviewState {
    data object Loading : PreviewState
    data class Ready(val bitmap: Bitmap) : PreviewState
    data class Failed(val message: String) : PreviewState
}

internal fun decodePreview(file: File, mime: String): Bitmap {
    require(supportsImagePreview(mime)) { "Das Bildformat wird nicht unterstützt." }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    check(bounds.outWidth > 0 && bounds.outHeight > 0) { "Das Bildformat kann nicht gelesen werden." }
    val options = BitmapFactory.Options().apply {
        inSampleSize = imageSampleSize(bounds.outWidth, bounds.outHeight)
    }
    val bitmap = BitmapFactory.decodeFile(file.path, options)
        ?: error("Das Bild konnte nicht dekodiert werden.")
    if (mime != "image/jpeg") return bitmap
    val orientation = ExifInterface(file.path).getAttributeInt(
        ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
    )
    val transform = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> transform.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> transform.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> transform.setScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { transform.setRotate(90f); transform.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_90 -> transform.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> { transform.setRotate(-90f); transform.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> transform.setRotate(-90f)
        else -> return bitmap
    }
    val oriented = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, transform, true)
    if (oriented !== bitmap) bitmap.recycle()
    return oriented
}

@Composable
internal fun PackageImagePreview(media: MediaAccessItem, onDismiss: () -> Unit, onOpenExternal: () -> Unit) {
    val context = LocalContext.current
    var state by remember(media) { mutableStateOf<PreviewState>(PreviewState.Loading) }
    LaunchedEffect(media) {
        state = withContext(Dispatchers.IO) {
            var decoded: Bitmap? = null
            try {
                val coroutineContext = currentCoroutineContext()
                val file = media.verifiedFile(context.filesDir) {
                    coroutineContext.ensureActive()
                }
                coroutineContext.ensureActive()
                decoded = decodePreview(file, media.mediaType)
                coroutineContext.ensureActive()
                PreviewState.Ready(decoded)
            } catch (e: CancellationException) {
                decoded?.recycle()
                throw e
            } catch (_: IOException) {
                decoded?.recycle()
                PreviewState.Failed("Die Bilddatei konnte nicht gelesen werden.")
            } catch (e: IllegalArgumentException) {
                decoded?.recycle()
                PreviewState.Failed(e.message ?: "Die Bilddatei ist ungültig.")
            } catch (e: IllegalStateException) {
                decoded?.recycle()
                PreviewState.Failed(e.message ?: "Die Bilddatei konnte nicht geprüft werden.")
            } catch (_: SecurityException) {
                decoded?.recycle()
                PreviewState.Failed("Der Zugriff auf die Bilddatei wurde verweigert.")
            } catch (_: OutOfMemoryError) {
                decoded?.recycle()
                PreviewState.Failed("Das Bild ist zu groß für eine sichere Vorschau.")
            }
        }
    }
    DisposableEffect(state) {
        val bitmap = (state as? PreviewState.Ready)?.bitmap
        onDispose { bitmap?.recycle() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(media.fileName) },
        text = {
            Column {
                when (val current = state) {
                    PreviewState.Loading -> CircularProgressIndicator()
                    is PreviewState.Failed -> Text(current.message)
                    is PreviewState.Ready -> Image(
                        bitmap = current.bitmap.asImageBitmap(),
                        contentDescription = "Bildvorschau: ${media.fileName}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp)
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Schließen") } },
        dismissButton = { TextButton(onClick = onOpenExternal) { Text("Extern öffnen") } }
    )
}
