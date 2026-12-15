package de.dataport.argus.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import de.dataport.argus.domain.model.PackageMedia
import de.dataport.argus.domain.model.QuestionMarkdownBlock
import de.dataport.argus.domain.model.QuestionMarkdownPart
import de.dataport.argus.domain.model.parseQuestionMarkdown
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private sealed interface InlineImageState {
    data object Loading : InlineImageState
    data class Ready(val bitmap: Bitmap) : InlineImageState
    data class Failed(val message: String) : InlineImageState
}

@Composable
internal fun QuestionMarkdownContent(
    markdown: String,
    packagedMedia: List<PackageMedia>,
    onOpen: (PackageMedia) -> Unit,
    style: TextStyle = MaterialTheme.typography.titleMedium
) {
    val document = remember(markdown, packagedMedia) { parseQuestionMarkdown(markdown, packagedMedia) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        document.issues.filterNot { it.startsWith("Bildreferenz") }.forEach {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        document.blocks.forEach { block ->
            when (block) {
                is QuestionMarkdownBlock.Paragraph -> QuestionMarkdownParts(block.parts, style, onOpen)
                is QuestionMarkdownBlock.UnorderedList -> block.items.forEach { parts ->
                    Row(Modifier.fillMaxWidth()) {
                        Text("• ", style = style)
                        QuestionMarkdownParts(parts, style, onOpen, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun QuestionMarkdownParts(
    parts: List<QuestionMarkdownPart>,
    style: TextStyle,
    onOpen: (PackageMedia) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        var index = 0
        while (index < parts.size) {
            when (val part = parts[index]) {
                is QuestionMarkdownPart.Image -> {
                    InlinePackageImage(part.alt, part.media, onOpen)
                    index++
                }
                is QuestionMarkdownPart.Warning -> {
                    Text(
                        part.value,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                    index++
                }
                else -> {
                    val text = buildAnnotatedString {
                        var itemIndex = index
                        while (itemIndex < parts.size) {
                            val current = parts[itemIndex]
                            when (current) {
                                is QuestionMarkdownPart.Text -> append(current.value)
                                is QuestionMarkdownPart.Bold -> withStyle(
                                    SpanStyle(fontWeight = FontWeight.Bold)
                                ) { append(current.value) }
                                is QuestionMarkdownPart.Italic -> withStyle(
                                    SpanStyle(fontStyle = FontStyle.Italic)
                                ) { append(current.value) }
                                else -> break
                            }
                            itemIndex++
                        }
                        index = itemIndex
                    }
                    Text(text, style = style)
                }
            }
        }
    }
}

@Composable
private fun InlinePackageImage(
    alt: String,
    media: PackageMedia,
    onOpen: (PackageMedia) -> Unit
) {
    val context = LocalContext.current
    var state by remember(media) { mutableStateOf<InlineImageState>(InlineImageState.Loading) }
    LaunchedEffect(media) {
        state = withContext(Dispatchers.IO) {
            var decoded: Bitmap? = null
            try {
                val job = currentCoroutineContext()
                val file = MediaAccessItem.Packaged(media).verifiedFile(context.filesDir) {
                    job.ensureActive()
                }
                job.ensureActive()
                decoded = decodePreview(file, media.mediaType)
                job.ensureActive()
                InlineImageState.Ready(decoded)
            } catch (e: CancellationException) {
                decoded?.recycle()
                throw e
            } catch (_: IOException) {
                decoded?.recycle()
                InlineImageState.Failed("Das eingebettete Bild „$alt“ konnte nicht gelesen werden.")
            } catch (e: IllegalArgumentException) {
                decoded?.recycle()
                InlineImageState.Failed(e.message ?: "Das eingebettete Bild „$alt“ ist ungültig.")
            } catch (e: IllegalStateException) {
                decoded?.recycle()
                InlineImageState.Failed(e.message ?: "Das eingebettete Bild „$alt“ konnte nicht geprüft werden.")
            } catch (_: SecurityException) {
                decoded?.recycle()
                InlineImageState.Failed("Der Zugriff auf das eingebettete Bild „$alt“ wurde verweigert.")
            } catch (_: OutOfMemoryError) {
                decoded?.recycle()
                InlineImageState.Failed("Das eingebettete Bild „$alt“ ist zu groß für eine sichere Vorschau.")
            }
        }
    }
    DisposableEffect(state) {
        val bitmap = (state as? InlineImageState.Ready)?.bitmap
        onDispose { bitmap?.recycle() }
    }
    when (val current = state) {
        InlineImageState.Loading -> CircularProgressIndicator()
        is InlineImageState.Failed -> Text(
            current.message,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall
        )
        is InlineImageState.Ready -> Image(
            bitmap = current.bitmap.asImageBitmap(),
            contentDescription = alt,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxWidth()
                .heightIn(min = 120.dp, max = 360.dp)
                .clickable(onClick = { onOpen(media) })
                .padding(vertical = 2.dp)
        )
    }
}
