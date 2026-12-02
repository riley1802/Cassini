package dev.riley.jarvis.ui.chat

import androidx.compose.foundation.border
import dev.riley.jarvis.ui.theme.metal
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.riley.jarvis.ui.components.pressable
import dev.riley.jarvis.ui.icons.JarvisIcons
import dev.riley.jarvis.ui.theme.JarvisShapes
import dev.riley.jarvis.ui.theme.JarvisTheme

/** The "+" sheet: camera, photos, files. Each opens the matching system picker. */
@Composable
fun ColumnScope.AddToChatContent(onCamera: () -> Unit, onPhotos: () -> Unit, onFiles: () -> Unit) {
    Text(
        "Add to chat",
        style = JarvisTheme.type.headerTitle,
        color = JarvisTheme.colors.textPrimary,
        modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 14.dp),
    )
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Tile("Camera", JarvisIcons.Camera, onCamera, Modifier.weight(1f))
        Tile("Photos", JarvisIcons.Grid, onPhotos, Modifier.weight(1f))
        Tile("Files", JarvisIcons.Doc, onFiles, Modifier.weight(1f))
    }
    Spacer(Modifier.height(24.dp))
}

@Composable
private fun Tile(label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier) {
    val c = JarvisTheme.colors
    Column(
        modifier
            .pressable(onClick = onClick, pressedScale = 0.95f)
            .clip(JarvisShapes.card)
            .background(metal(c.panelTop, c.panelBottom))
            .border(1.dp, c.outline, JarvisShapes.card)
            .padding(vertical = 18.dp)
            .testTag("addTile:$label"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = c.textPrimary, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(8.dp))
        Text(label, style = JarvisTheme.type.caption, color = c.textPrimary)
    }
}
