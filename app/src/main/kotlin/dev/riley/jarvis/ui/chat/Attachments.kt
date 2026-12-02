package dev.riley.jarvis.ui.chat

import dev.riley.jarvis.ui.theme.JarvisShapes
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.riley.jarvis.data.Attachment
import dev.riley.jarvis.ui.components.pressable
import dev.riley.jarvis.ui.icons.JarvisIcons
import dev.riley.jarvis.ui.theme.JarvisMotion
import dev.riley.jarvis.ui.theme.JarvisTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Decodes a small thumbnail off the main thread. Uses the platform decoder with subsampling, so
 * a 12 MP photo costs a few hundred KB, not 48 MB. Returns null while loading or if it can't decode.
 */
@Composable
fun rememberThumbnail(path: String, size: Dp): ImageBitmap? {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bitmap by produceState<ImageBitmap?>(null, path, px) {
        value = withContext(Dispatchers.IO) { decodeSampled(path, px) }
    }
    return bitmap
}

private fun decodeSampled(path: String, targetPx: Int): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= targetPx && bounds.outHeight / (sample * 2) >= targetPx) sample *= 2
    BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}.getOrNull()

@Composable
private fun ImageThumb(path: String, size: Dp, modifier: Modifier = Modifier) {
    val c = JarvisTheme.colors
    val thumb = rememberThumbnail(path, size)
    Box(modifier.size(size).clip(JarvisShapes.thumbnail).background(c.surfaceRaised), contentAlignment = Alignment.Center) {
        if (thumb != null) {
            Image(thumb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun FileChip(attachment: Attachment, modifier: Modifier = Modifier) {
    val c = JarvisTheme.colors
    Row(
        modifier
            .widthIn(max = 200.dp)
            .clip(JarvisShapes.thumbnail)
            .background(c.surfaceRaised)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(JarvisIcons.Doc, null, tint = c.textSecondary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Column {
            Text(attachment.name, style = JarvisTheme.type.caption, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(formatSize(attachment.sizeBytes), style = JarvisTheme.type.caption, color = c.textTertiary)
        }
    }
}

internal fun formatSize(bytes: Long): String = when {
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000 -> "${bytes / 1_000} KB"
    else -> "$bytes B"
}

/**
 * The row of picked items above the text field. Each has a small remove button. Slides open when
 * the first item arrives and closed when the last is removed or sent.
 */
@Composable
fun PendingAttachments(
    items: List<Attachment>,
    importing: Int,
    onRemove: (Attachment) -> Unit,
) {
    AnimatedVisibility(
        visible = items.isNotEmpty() || importing > 0,
        enter = expandVertically(JarvisMotion.settle()),
        exit = shrinkVertically(JarvisMotion.settle()),
    ) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.testTag("pendingAttachments"),
        ) {
            items(items, key = { it.id }) { a ->
                Box(Modifier.animateItem().testTag("pending:${a.name}")) {
                    if (a.isImage) ImageThumb(a.path, 64.dp) else FileChip(a)
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(3.dp)
                            .size(22.dp)
                            .clip(JarvisShapes.button)
                            .background(JarvisTheme.colors.background.copy(alpha = 0.8f))
                            .pressable(onClick = { onRemove(a) }, onClickLabel = "Remove ${a.name}")
                            .testTag("remove:${a.name}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(JarvisIcons.Close, "Remove ${a.name}", tint = JarvisTheme.colors.textPrimary, modifier = Modifier.size(14.dp))
                    }
                }
            }
            if (importing > 0) {
                item(key = "importing") {
                    Box(
                        Modifier.size(64.dp).clip(JarvisShapes.thumbnail).background(JarvisTheme.colors.surfaceRaised),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(Modifier.size(22.dp), color = JarvisTheme.colors.textSecondary, strokeWidth = 2.dp)
                    }
                }
            }
        }
    }
}

/** Attachments inside a sent bubble: photos as thumbnails, other files as chips. */
@Composable
fun BubbleAttachments(items: List<Attachment>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val (images, files) = items.partition { it.isImage }
        images.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { ImageThumb(it.path, 88.dp) }
            }
        }
        files.forEach { FileChip(it) }
    }
}
