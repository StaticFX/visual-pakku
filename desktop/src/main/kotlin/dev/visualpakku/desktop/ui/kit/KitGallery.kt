package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.theme.Spacing

/**
 * Every kit component in its variants, on one page: what to compare a screen against, and what the
 * screenshot test renders (kit.png) to review the kit itself.
 */
@Composable
fun KitGallery(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState()).padding(Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.xl)) {
        Text("UI kit", style = MaterialTheme.typography.headlineSmall)

        Group("Buttons") {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                BlockButton(onClick = {}) { IconLabel(Icons.Play, "Primary") }
                BlockButton(variant = BlockVariant.Secondary, onClick = {}) { Text("Secondary") }
                BlockButton(variant = BlockVariant.Warning, onClick = {}) { Text("Warning") }
                BlockButton(variant = BlockVariant.Danger, onClick = {}) { Text("Danger") }
                BlockButton(variant = BlockVariant.Secondary, enabled = false, onClick = {}) { Text("Disabled") }
                SplitButton(onClick = {}, onSecondary = {}, secondary = { AppIcon(Icons.X, size = 16.dp) }) { IconLabel(Icons.Bug, "Split") }
                SplitButton(onClick = {}, onSecondary = {}, secondary = { AppIcon(Icons.ChevronDown, size = 14.dp) }) { Text("12 updates") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.lg), verticalAlignment = Alignment.CenterVertically) {
                TextLink("Text link", {})
                TextLink("Quiet link", {}, color = AppTheme.extra.muted)
                TextLink("With icon", {}, icon = Icons.Bug, color = AppTheme.extra.muted)
                Text("Inline: Fabric ", style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
                TextLink("0.16.14", {}, color = AppTheme.extra.muted, inline = true)
                IconAction(Icons.Settings, "Icon action") {}
            }
        }

        Group("Tags") {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Tone.entries.forEach { Tag(it.name.lowercase().replaceFirstChar(Char::uppercase), it) }
                Tag("3", Tone.PENDING, filled = true)
                Tag("Disabled", icon = Icons.EyeOff)
                Pill("Modrinth", platformColor(dev.visualpakku.core.model.Platform.MODRINTH))
            }
        }

        Group("Section label") {
            SectionLabel("Updates available", count = 3)
            SectionLabel("Worth a look", trailing = { TextLink("Show all", {}, color = AppTheme.extra.muted) })
        }

        Group("Cards") {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
                SurfaceCard(Modifier.weight(1f)) { Text("A plain card: just a stone block around its content.") }
                SurfaceCard(Modifier.weight(1f), title = "With a header", subtitle = "A subtitle under the title", icon = Icons.Monitor,
                    trailing = { Tag("Ready", Tone.GOOD) }) { Text("Content under the header.") }
                SurfaceCard(Modifier.weight(1f), title = "Toned header", icon = Icons.TriangleAlert, tone = Tone.WARNING) { Text("Only the header strip is tinted.") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
                SurfaceCard(Modifier.weight(1f), title = "Clickable", subtitle = "Lights up on hover, sinks when pressed", icon = Icons.FolderOpen, onClick = {})
                SurfaceCard(Modifier.weight(1f), title = "Selected", subtitle = "One of several choices", icon = Icons.Check, onClick = {}, selected = true)
            }
            ProblemCard("The game crashed", null, ProblemTone.ERROR, meta = "yesterday", onDismiss = {},
                body = { Text("RuntimeException: Invalid shaders/core/particle.json", style = MaterialTheme.typography.bodySmall) },
                actions = { BlockButton(variant = BlockVariant.Secondary, onClick = {}) { IconLabel(Icons.Bug, "Open Debugger") } })
            ProblemCard("Better sources found", "13 CurseForge mods can also come from Modrinth.", ProblemTone.UPGRADE, onDismiss = {},
                actions = { BlockButton(variant = BlockVariant.Secondary, onClick = {}) { Text("Review") } })
            ProblemCard("Cloth Config is missing", "AppleSkin needs it.", ProblemTone.DONE, trailing = { Text("Planned", color = MaterialTheme.colorScheme.primary) })
        }

        Group("List rows") {
            SurfaceCard(contentPadding = PaddingValues(Spacing.xs), spacing = 0.dp) {
                ListRow("Open instance folder", leading = { AppIcon(Icons.FolderOpen, AppTheme.extra.muted, 14.dp) }, onClick = {})
                ListRow("Sodium", subtitle = "sodium-fabric-0.6.0.jar", leading = { Checkbox(true, null) }, trailing = { Tag("beta", Tone.WARNING) }, onClick = {})
                ListRow("Selected row", selected = true, onClick = {})
            }
        }

        Group("Dialog footer") {
            SurfaceCard {
                DialogTitle("Dialog title", "A line saying what this is about.")
                DialogActions(leading = { TextLink("Tick all", {}, color = AppTheme.extra.muted) }) {
                    BlockButton(variant = BlockVariant.Secondary, onClick = {}) { Text("Cancel") }
                    BlockButton(onClick = {}) { Text("Confirm") }
                }
            }
        }

        Group("Empty state") {
            Box(Modifier.height(140.dp)) { CenteredMessage("No problems found", icon = Icons.Check) }
        }
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}
