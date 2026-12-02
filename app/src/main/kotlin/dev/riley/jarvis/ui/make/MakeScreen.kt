package dev.riley.jarvis.ui.make

import dev.riley.jarvis.ui.theme.metal
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.riley.jarvis.data.Artifact
import dev.riley.jarvis.data.ArtifactKind
import dev.riley.jarvis.data.Template
import dev.riley.jarvis.ui.components.JarvisIconButton
import dev.riley.jarvis.ui.components.ButtonStyle
import dev.riley.jarvis.ui.components.pressable
import dev.riley.jarvis.ui.icons.JarvisIcons
import dev.riley.jarvis.ui.theme.JarvisShapes
import dev.riley.jarvis.ui.theme.JarvisTheme

/** One slide of the "what can I make" hero carousel. */
private data class HeroIdea(val kind: String, val icon: ImageVector, val prompt: String, val tint: Color, val edge: Color)

@Composable
fun MakeScreen(
    templates: List<Template>,
    artifacts: List<Artifact>,
    onNew: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize().testTag("makeScreen")) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 96.dp),
        ) {
            HeroCard(Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            SectionTitle("Templates")
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(templates, key = { it.id }) { TemplateCard(it) }
            }
            SectionTitle("Artifacts")
            Column(
                Modifier.padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                artifacts.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        pair.forEach { ArtifactCard(it, Modifier.weight(1f)) }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        JarvisIconButton(
            JarvisIcons.Plus, "Make something new", onNew,
            style = ButtonStyle.Accent,
            size = 56.dp,
            iconSize = 26.dp,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 18.dp, bottom = 14.dp)
                .testTag("makeFab"),
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = JarvisTheme.type.sectionTitle,
        color = JarvisTheme.colors.textPrimary,
        modifier = Modifier.padding(start = 18.dp, top = 20.dp, bottom = 10.dp),
    )
}

/** One example of what Jarvis can make. The cycling carousel is left for a later build, per Riley. */
@Composable
private fun HeroCard(modifier: Modifier = Modifier) {
    Box(modifier.testTag("makeHero")) {
        val c = JarvisTheme.colors
        val idea = HeroIdea("Document", JarvisIcons.Doc, "A one-page brief", c.heroCard, c.heroCardOutline)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(JarvisShapes.card)
                .background(idea.tint)
                .border(1.dp, idea.edge, JarvisShapes.card)
                .padding(14.dp),
        ) {
            Box(
                Modifier.fillMaxWidth().height(150.dp),
                contentAlignment = Alignment.Center,
            ) {
                // A simple sketch of the thing being made: a page with a title bar and lines.
                Column(
                    Modifier
                        .width(110.dp)
                        .fillMaxSize()
                        .clip(RoundedCornerShape(4.dp))
                        .background(idea.edge)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.fillMaxWidth(0.7f).height(8.dp).clip(JarvisShapes.pill).background(c.textPrimary.copy(alpha = 0.85f)))
                    repeat(5) { Box(Modifier.fillMaxWidth().height(4.dp).clip(JarvisShapes.pill).background(c.textPrimary.copy(alpha = 0.3f))) }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(JarvisShapes.field)
                    .background(c.background.copy(alpha = 0.55f))
                    .padding(start = 6.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.clip(JarvisShapes.chip).background(metal(c.steelTop, c.steelBottom)).padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(idea.icon, null, tint = c.link, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(idea.kind, style = JarvisTheme.type.caption, color = c.textPrimary)
                }
                Text(
                    idea.prompt,
                    style = JarvisTheme.type.caption,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                JarvisIconButton(JarvisIcons.ArrowUp, "Make ${idea.kind}", onClick = {}, style = ButtonStyle.Accent, size = 32.dp, iconSize = 16.dp)
            }
        }
    }
}

@Composable
private fun TemplateCard(template: Template) {
    val c = JarvisTheme.colors
    Column(
        Modifier
            .width(158.dp)
            .pressable(onClick = {}, pressedScale = 0.96f)
            .clip(JarvisShapes.card)
            .background(metal(c.panelTop, c.panelBottom))
            .padding(14.dp)
            .testTag("template:${template.title}"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(JarvisIcons.Lightbulb, null, tint = c.textSecondary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.weight(1f))
            Icon(JarvisIcons.Plus, null, tint = c.textTertiary, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.height(22.dp))
        Text(template.title, style = JarvisTheme.type.bodyStrong, color = c.textPrimary, maxLines = 1)
        Text(template.subtitle, style = JarvisTheme.type.caption, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ArtifactCard(artifact: Artifact, modifier: Modifier = Modifier) {
    val c = JarvisTheme.colors
    Column(
        modifier
            .pressable(onClick = {}, pressedScale = 0.96f)
            .clip(JarvisShapes.card)
            .background(metal(c.panelTop, c.panelBottom))
            .padding(12.dp)
            .testTag("artifact:${artifact.title}"),
    ) {
        Text(artifact.title, style = JarvisTheme.type.bodyStrong, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (artifact.kind == ArtifactKind.Diagram) JarvisIcons.Diagram else JarvisIcons.Doc, null,
                tint = c.accent, modifier = Modifier.size(13.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(artifact.age, style = JarvisTheme.type.caption, color = c.textTertiary)
        }
        Spacer(Modifier.height(10.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1.4f)
                .clip(RoundedCornerShape(4.dp))
                .background(c.textPrimary.copy(alpha = 0.92f))
                .padding(10.dp),
        ) {
            Text(artifact.previewHeadline, style = JarvisTheme.type.caption, color = c.background, maxLines = 1)
            artifact.previewLines.forEach {
                Text(it, style = JarvisTheme.type.caption, color = c.background.copy(alpha = 0.6f), maxLines = 2)
            }
        }
    }
}
