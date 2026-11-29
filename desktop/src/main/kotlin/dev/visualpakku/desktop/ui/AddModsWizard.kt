package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

/**
 * "Add mods": first where from (Modrinth, CurseForge, a file on this computer), then for CurseForge
 * a short explanation of how it works before the browser search opens.
 */
@Composable
fun AddModsWizard(onClose: () -> Unit, onModrinth: () -> Unit, onCurseForge: () -> Unit, onLocalFile: () -> Unit, startOnCurseForge: Boolean = false) {
    var curseForge by remember { mutableStateOf(startOnCurseForge) }
    Modal(onClose, width = 600.dp) {
        androidx.compose.animation.AnimatedContent(curseForge, transitionSpec = { with(Motion) { fadeThrough(if (targetState) 1 else -1) } }) { cf ->
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (!cf) {
                    Text(tr("Add mods", "Mods hinzufügen"), style = MaterialTheme.typography.titleLarge)
                    Text(tr("Where do you want to look?", "Wo möchtest du suchen?"), color = AppTheme.extra.muted)
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Source(PixelIcons.Modrinth, AppTheme.extra.modrinth, "Modrinth",
                            tr("Search right here. Dependencies come along by themselves.", "Direkt hier suchen. Abhängigkeiten kommen von selbst mit."), onModrinth)
                        Source(PixelIcons.CurseForge, AppTheme.extra.curseForge, "CurseForge",
                            tr("Search on curseforge.com in your browser.", "Auf curseforge.com im Browser suchen."), { curseForge = true })
                    }
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onLocalFile).padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AppIcon(Icons.FilePlus, AppTheme.extra.muted, 16.dp)
                        Text(tr("Add a file from this computer…", "Datei von diesem Computer hinzufügen…"), Modifier.weight(1f))
                        AppIcon(Icons.ChevronRight, AppTheme.extra.subtle, 14.dp)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { Text(tr("Cancel", "Abbrechen")) }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PixelIcon(PixelIcons.CurseForge, 22.dp, color = AppTheme.extra.curseForge)
                        Text(tr("Adding mods from CurseForge", "Mods von CurseForge hinzufügen"), style = MaterialTheme.typography.titleLarge)
                    }
                    Text(tr("CurseForge doesn't let other apps download most of its files, so you pick them on curseforge.com:",
                        "CurseForge lässt andere Apps die meisten Dateien nicht herunterladen. Deshalb wählst du sie auf curseforge.com aus:"),
                        color = AppTheme.extra.muted)
                    Step(1, tr("Visual Pakku opens CurseForge in your browser, already filtered to this pack's Minecraft version and loader.",
                        "Visual Pakku öffnet CurseForge im Browser, schon gefiltert auf Minecraft-Version und Loader dieses Packs."))
                    Step(2, tr("Click Download on the mods you want, like you normally would.", "Klicke bei den Mods, die du willst, wie gewohnt auf Download."))
                    Step(3, tr("Visual Pakku sees the files arrive in your Downloads folder and plans them for the pack. You review everything before it's applied.",
                        "Visual Pakku sieht die Dateien in deinem Download-Ordner ankommen und plant sie fürs Pack ein. Du prüfst alles, bevor es übernommen wird."))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        BlockButton(variant = BlockVariant.Secondary, onClick = { curseForge = false }) { IconLabel(Icons.ArrowLeft, tr("Back", "Zurück")) }
                        Spacer(Modifier.weight(1f))
                        BlockButton(onClick = onCurseForge) { IconLabel(Icons.ExternalLink, tr("Open CurseForge", "CurseForge öffnen")) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.Source(icon: PixelArt, color: androidx.compose.ui.graphics.Color, title: String, body: String, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f).fillMaxHeight().hoverScale(1.02f).clip(MaterialTheme.shapes.large).background(AppTheme.extra.card)
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large).clickable(onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PixelSlot(44.dp) { PixelIcon(icon, 28.dp, color = color) }
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
    }
}

@Composable
private fun Step(n: Int, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(22.dp).clip(MaterialTheme.shapes.small).background(AppTheme.extra.card), contentAlignment = Alignment.Center) {
            Text("$n", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        }
        Text(text, Modifier.weight(1f).padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium)
    }
}
