package dev.visualpakku.desktop.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.state.BrowseItem
import dev.visualpakku.desktop.state.BrowseState
import dev.visualpakku.desktop.state.CurseForgeBrowseViewModel
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.theme.Pixel

/**
 * "You're browsing CurseForge": stays open while the user searches and downloads on curseforge.com.
 * Every download shows up here and lands in the pack's changes.
 */
@Composable
fun CurseForgeBrowseModal(vm: CurseForgeBrowseViewModel, onReview: () -> Unit, onClose: () -> Unit, animate: Boolean = true) {
    val extra = AppTheme.extra
    val items by vm.items.collectAsState()
    val kind by vm.kind.collectAsState()
    var query by remember { mutableStateOf("") }
    val cf = extra.curseForge
    val added = items.count { it.state is BrowseState.Added }

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))
            .clickable(remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.width(720.dp).clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surface)
                .border(1.dp, cf.copy(alpha = 0.35f), MaterialTheme.shapes.large),
        ) {
            // -- header: radar over the Downloads folder --
            Row(
                Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(cf.copy(alpha = 0.22f), cf.copy(alpha = 0.04f))))
                    .padding(horizontal = 22.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Radar(cf, items.size, animate)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(tr("Browsing CurseForge", "CurseForge im Browser"), fontFamily = Pixel, fontSize = 22.sp)
                    Text(
                        tr("Your browser is the search. Find a mod, click Download, and it lands in your changes.",
                            "Dein Browser ist die Suche. Mod finden, auf Download klicken, und sie landet in deinen Änderungen."),
                        style = MaterialTheme.typography.bodySmall, color = extra.muted,
                    )
                }
                IconAction(Icons.X, tr("Close", "Schließen"), onClick = onClose)
            }

            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // presets
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    vm.mcVersion?.let { PresetChip(Icons.Box, "Minecraft $it") }
                    if (kind == ProjectKind.MOD) vm.loader?.let { PresetChip(Icons.Layers, it.displayName) }
                    Spacer(Modifier.weight(1f))
                    Segmented(listOf(ProjectKind.MOD, ProjectKind.RESOURCE_PACK, ProjectKind.SHADER, ProjectKind.DATA_PACK), kind, ::kindLabel, vm::setKind)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextInput(query, { query = it }, Modifier.weight(1f).onPreviewKeyEvent { e ->
                        if (e.key == androidx.compose.ui.input.key.Key.Enter && e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) { vm.openCurseForge(query); true } else false
                    }, placeholder = tr("Search on CurseForge (optional)", "Auf CurseForge suchen (optional)"))
                    BlockButton(onClick = { vm.openCurseForge(query) }) {
                        PixelIcon(PixelIcons.CurseForge, 16.dp, color = Color.White); Spacer(Modifier.width(8.dp))
                        Text(tr("Open CurseForge", "CurseForge öffnen"))
                    }
                }
                Watching(vm, animate)

                // downloads of this session
                if (items.isEmpty()) Steps()
                else LazyColumn(Modifier.heightIn(max = 300.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(items, key = { it.fileName }) { item -> DownloadRow(item, vm, Modifier.animateItem()) }
                }
            }

            // footer
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background.copy(alpha = 0.5f)).padding(horizontal = 22.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AppIcon(Icons.ShoppingBasket, if (added > 0) MaterialTheme.colorScheme.primary else extra.subtle, 16.dp)
                Text(
                    if (added == 0) tr("Nothing added yet", "Noch nichts hinzugefügt")
                    else trn(added, "1 download in your changes", "$added downloads in your changes", "1 Download in deinen Änderungen", "$added Downloads in deinen Änderungen"),
                    color = if (added > 0) MaterialTheme.colorScheme.onSurface else extra.muted, modifier = Modifier.weight(1f),
                )
                BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { Text(tr("Done", "Fertig")) }
                BlockButton(enabled = added > 0, onClick = onReview) { IconLabel(Icons.ListChecks, tr("Review changes", "Änderungen prüfen")) }
            }
        }
    }
}

/** Rings pulsing out of the CurseForge anvil; a new download sends a stronger pulse. */
@Composable
private fun Radar(color: Color, count: Int, animate: Boolean) {
    val t = rememberInfiniteTransition()
    val phase by if (animate) t.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing))) else remember { mutableStateOf(0.35f) }
    val burst = remember { Animatable(1f) }
    LaunchedEffect(count) { if (count > 0 && animate) { burst.snapTo(0f); burst.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) } }
    Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2, size.height / 2)
            val max = size.minDimension / 2
            for (i in 0 until 3) {
                val p = (phase + i / 3f) % 1f
                drawCircle(color.copy(alpha = (1f - p) * 0.55f), max * (0.35f + 0.65f * p), c, style = Stroke(2.dp.toPx()))
            }
            if (burst.value < 1f) drawCircle(color.copy(alpha = (1f - burst.value) * 0.8f), max * (0.3f + 0.7f * burst.value), c, style = Stroke(5.dp.toPx()))
            drawCircle(color.copy(alpha = 0.18f), max * 0.42f, c)
        }
        PixelIcon(PixelIcons.CurseForge, 28.dp, color = color)
    }
}

@Composable
private fun PresetChip(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
    val extra = AppTheme.extra
    Row(
        Modifier.clip(MaterialTheme.shapes.medium).background(extra.card).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AppIcon(icon, extra.muted, 13.dp)
        Text(label, style = MaterialTheme.typography.labelMedium)
        AppIcon(Icons.Check, MaterialTheme.colorScheme.primary, 12.dp)
    }
}

@Composable
private fun Watching(vm: CurseForgeBrowseViewModel, animate: Boolean) {
    val extra = AppTheme.extra
    val t = rememberInfiniteTransition()
    val pulse by if (animate) t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse)) else remember { mutableStateOf(1f) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = pulse)))
        Text(tr("Watching", "Beobachte"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
        Text(vm.watchedDirs.joinToString { it.toString().replace(System.getProperty("user.home"), "~") }.ifBlank { tr("no Downloads folder found", "kein Download-Ordner gefunden") },
            style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Steps() {
    val extra = AppTheme.extra
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card).padding(18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        listOf(
            Triple(Icons.Search, tr("Find a mod", "Mod finden"), tr("on curseforge.com, already filtered for this pack", "auf curseforge.com, schon für dieses Pack gefiltert")),
            Triple(Icons.Download, tr("Click Download", "Auf Download klicken"), tr("the file goes to your Downloads folder", "die Datei landet in deinem Download-Ordner")),
            Triple(Icons.ShoppingBasket, tr("It's in your changes", "Sie ist in deinen Änderungen"), tr("found on Modrinth too? Then with its dependencies", "auch auf Modrinth? Dann mit Abhängigkeiten")),
        ).forEachIndexed { i, (icon, title, body) ->
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(22.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    AppIcon(icon, extra.muted, 16.dp)
                }
                Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                Text(body, style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
    }
}

@Composable
private fun DownloadRow(item: BrowseItem, vm: CurseForgeBrowseViewModel, modifier: Modifier) {
    val extra = AppTheme.extra
    val openUrl = LocalOpenUrl.current
    val s = item.state
    val mod = when (s) {
        is BrowseState.Added -> s.mod
        is BrowseState.NeedsDecision -> s.mod
        is BrowseState.AlreadyInPack -> s.mod
        is BrowseState.Undone -> s.mod
        else -> null
    }
    Row(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.card).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
            when {
                s is BrowseState.Checking -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                mod?.modrinth != null -> mod.modrinth!!.let { hit -> ProjectIcon(hit.iconUrl, hit.name, 34.dp, 8.dp) }
                else -> PixelSlot(34.dp) { PixelIcon(PixelIcons.CurseForge, 20.dp, color = extra.curseForge) }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(mod?.modrinth?.name ?: mod?.curseForge?.slug?.replace('-', ' ')?.replaceFirstChar { it.uppercase() } ?: item.fileName,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val (text, color) = when (s) {
                BrowseState.Checking -> tr("Checking ${item.fileName} …", "Prüfe ${item.fileName} …") to extra.muted
                is BrowseState.Added -> (if (s.asModrinth) tr("Also on Modrinth: added as a project, with its dependencies", "Auch auf Modrinth: als Projekt hinzugefügt, mit Abhängigkeiten")
                    else tr("Added as a local file (${item.fileName})", "Als lokale Datei hinzugefügt (${item.fileName})")) to MaterialTheme.colorScheme.primary
                is BrowseState.NeedsDecision -> s.reason to extra.warning
                is BrowseState.AlreadyInPack -> tr("Already in the pack as ${s.name}", "Schon im Pack als ${s.name}") to extra.muted
                is BrowseState.Undone -> tr("Removed from your changes", "Aus deinen Änderungen entfernt") to extra.subtle
                is BrowseState.Failed -> s.message to MaterialTheme.colorScheme.error
            }
            Text(text, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
            (s as? BrowseState.Added)?.warning?.let { WarningText(it) }
        }
        mod?.curseForge?.pageUrl?.let { page -> IconAction(Icons.ExternalLink, tr("Open on CurseForge", "Auf CurseForge öffnen")) { openUrl(page) } }
        when (s) {
            is BrowseState.Added -> TextButton(onClick = { vm.undo(item) }) { IconLabel(Icons.Undo2, tr("Undo", "Rückgängig")) }
            is BrowseState.NeedsDecision, is BrowseState.Undone -> TextButton(onClick = { vm.addAnyway(item) }) {
                IconLabel(Icons.Plus, if (s is BrowseState.Undone) tr("Add again", "Wieder hinzufügen") else tr("Add anyway", "Trotzdem hinzufügen"))
            }
            else -> Unit
        }
    }
}

