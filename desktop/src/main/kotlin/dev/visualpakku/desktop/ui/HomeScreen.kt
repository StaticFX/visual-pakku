package dev.visualpakku.desktop.ui

import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.model.PackId
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.state.PackListItem
import dev.visualpakku.desktop.state.PackListState
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.theme.Radii
import dev.visualpakku.desktop.theme.Spacing
import java.time.Duration
import java.time.Instant
import androidx.compose.ui.graphics.lerp
import dev.visualpakku.core.instances.LauncherKind
import dev.visualpakku.core.model.PackSummary
import dev.visualpakku.desktop.theme.PixelSection
import java.nio.file.Path

/** The launcher instance a pack is linked to, as the home page shows it. */
data class HomeLink(val launcher: LauncherKind, val instanceName: String, val icon: Path?,
    /** The launcher starts the instance itself; else "Play" would only open it. */
    val launchesDirectly: Boolean = true)

/** Start page: continue where you left off, all packs by last use, create/import. */
@Composable
fun HomeScreen(
    state: PackListState,
    pendingCounts: Map<PackId, Int>,
    onOpen: (PackId) -> Unit,
    onRemove: (PackId) -> Unit,
    onCreate: () -> Unit,
    /** Shown above the packs, e.g. the setup card. */
    header: @Composable () -> Unit = {},
    /** Which launcher instance each pack is linked to. */
    links: Map<PackId, HomeLink> = emptyMap(),
    /** Starts a linked pack's instance; null hides Play. */
    onPlay: ((PackId) -> Unit)? = null,
    /** Mod updates found by the last check, per pack. */
    updateCounts: Map<PackId, Int> = emptyMap(),
    /** Better sources the background checks found per pack (not yet planned). */
    sourceCounts: Map<PackId, Int> = emptyMap(),
    /** The modpack each pack is based on (its name), if any. */
    bases: Map<PackId, String> = emptyMap(),
    /** Right click on a card: open its folder, move it to the trash. */
    onReveal: (PackId) -> Unit = {},
    onDelete: (PackId) -> Unit = {},
    /** Packs released from Studio: the release → its project. */
    fromStudio: Map<PackId, PackId> = emptyMap(),
    onEditInStudio: (PackId) -> Unit = {},
) {
    // a delete from the right-click menu waits for this confirmation
    var confirmDelete by remember { mutableStateOf<PackListItem?>(null) }
    confirmDelete?.let { item ->
        Modal({ confirmDelete = null }, width = 460.dp) {
            DialogTitle(tr("Delete ${name(item)} from disk?", "${name(item)} von der Festplatte löschen?"),
                tr("The pack folder is moved to the trash. Copies on GitHub and in launchers are not touched.",
                    "Der Pack-Ordner wird in den Papierkorb verschoben. Kopien auf GitHub und in Launchern bleiben unberührt."))
            DialogButtons(tr("Move to trash", "In den Papierkorb"), { confirmDelete = null; onDelete(item.id) }, { confirmDelete = null }, destructive = true)
        }
    }
    val menuFor: @Composable (PackListItem, @Composable () -> Unit) -> Unit = { item, card ->
        PackContextMenu(onOpen = { onOpen(item.id) }, onReveal = { onReveal(item.id) }, onRemove = { onRemove(item.id) },
            onDelete = { confirmDelete = item }, content = card)
    }
    val extra = AppTheme.extra
    var query by remember { mutableStateOf("") }
    // content capped and centered on very wide windows
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.widthIn(max = 1280.dp).fillMaxSize().padding(horizontal = Spacing.pageH, vertical = Spacing.sm)) {
        Row(Modifier.height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Your modpacks", "Deine Modpacks"), style = MaterialTheme.typography.headlineMedium, maxLines = 1, softWrap = false)
            (state as? PackListState.Success)?.items?.size?.takeIf { it > 0 }?.let { n ->
                Spacer(Modifier.width(Spacing.md))
                Box(Modifier.slot(corner = Radii.sm).padding(horizontal = 8.dp, vertical = 4.dp)) {
                    PixelCount("$n", extra.muted, 12.sp)
                }
            }
            Spacer(Modifier.weight(1f).widthIn(min = 16.dp))
            SearchField(query, { query = it }, tr("Search packs …", "Packs suchen …"), Modifier.widthIn(min = 160.dp, max = 260.dp).width(260.dp), leadingIcon = Icons.Search)
            Spacer(Modifier.width(Spacing.sm))
            BlockButton(onClick = onCreate) { IconLabel(Icons.Plus, tr("Create / Import", "Erstellen / Importieren")) }
        }
        Spacer(Modifier.height(Spacing.xl))
        header()

        when (state) {
            PackListState.Loading -> LoadingState(tr("Loading your packs …", "Lade deine Packs …"))
            is PackListState.Error -> WarningText(state.message)
            is PackListState.Success -> {
                val items = state.items.filter { query.isBlank() || name(it).contains(query, ignoreCase = true) }
                if (state.items.isEmpty()) {
                    EmptyHome(onCreate)
                } else {
                    val recent = items.firstOrNull { it is PackListItem.Loaded && it.lastOpened != null }.takeIf { query.isBlank() }
                    // the card that morphs into the pack: the hero when it shows that pack and was the one clicked
                    val heroMorphs = PackMorph.fromHero && recent != null
                    LazyVerticalGrid(
                        GridCells.Adaptive(300.dp),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
                        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
                        contentPadding = PaddingValues(bottom = 40.dp),
                    ) {
                        if (recent != null) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "continue") {
                                menuFor(recent) {
                                ContinueCard(recent as PackListItem.Loaded, pendingCounts[recent.id] ?: 0, links[recent.id], updateCounts[recent.id] ?: 0, sourceCounts[recent.id] ?: 0, bases[recent.id],
                                    onPlay?.takeIf { links[recent.id] != null }?.let { p -> { p(recent.id) } }, morph = heroMorphs) {
                                    PackMorph.fromHero = true; onOpen(recent.id)
                                }
                                }
                            }
                            item(span = { GridItemSpan(maxLineSpan) }, key = "all-label") {
                                Text(tr("ALL PACKS", "ALLE PACKS"), style = PixelSection, color = extra.muted, modifier = Modifier.padding(top = Spacing.md))
                            }
                        }
                        items(items, key = { it.id.value }) { item ->
                            menuFor(item) {
                                PackCard(item, pendingCounts[item.id] ?: 0, links[item.id], updateCounts[item.id] ?: 0, sourceCounts[item.id] ?: 0, bases[item.id], fromStudio[item.id]?.let { p -> { onEditInStudio(p) } }, Modifier.animateItem(),
                                    morph = !(heroMorphs && item.id == recent?.id)) {
                                    PackMorph.fromHero = false; onOpen(item.id)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

/** Every card on the home grid is this tall, whatever it shows. */
private val PackCardHeight = 196.dp

private fun name(item: PackListItem) = when (item) {
    is PackListItem.Loaded -> item.summary.name
    is PackListItem.Broken -> item.id.path.fileName?.toString().orEmpty()
}

/** "NeoForge 1.21.1 · 296 projects": what the pack is, in one plain line. */
private fun facts(item: PackListItem.Loaded): String {
    val s = item.summary
    // loader before version, like launchers label instances: "NeoForge 1.21.1"
    val what = listOfNotNull(s.loaders.firstOrNull()?.displayName, s.mcVersions.firstOrNull()).joinToString(" ").ifBlank { null }
    return listOfNotNull(what, trn(s.projectCount, "1 project", "${s.projectCount} projects", "1 Projekt", "${s.projectCount} Projekte")).joinToString("  ·  ")
}

/** The planned-changes count as a small gold badge; an empty slot when 0 so names end at the same place. */
@Composable
private fun CountSlot(pending: Int) {
    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
        if (pending > 0) WithTooltip(trn(pending, "1 planned change", "$pending planned changes", "1 geplante Änderung", "$pending geplante Änderungen")) {
            Box(Modifier.defaultMinSize(18.dp, 18.dp).clip(RoundedCornerShape(Radii.sm)).background(AppTheme.extra.pending).padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center) {
                PixelCount("$pending", Color(0xFF1A1400))
            }
        }
    }
}

/** Where a pack plays and what it runs on, as their logos (launcher, loader); the details in tooltips. */
@Composable
private fun PackLogos(link: HomeLink?, summary: PackSummary?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        link?.let { l -> WithTooltip("${l.launcher.displayName} · ${l.instanceName}") { LauncherLogo(l.launcher, 32.dp) } }
        summary?.loaders?.firstOrNull()?.takeIf { PixelIcons.hasLoaderMark(it.name) }?.let { l ->
            WithTooltip("${l.displayName} ${l.version}".trim()) { LoaderIcon(l.name, 32.dp) }
        }
    }
}

/** "↑ 38 updates available": a quiet note, not a badge. */
@Composable
private fun UpdatesNote(updates: Int, sources: Int, modifier: Modifier = Modifier) {
    val text = listOfNotNull(
        updates.takeIf { it > 0 }?.let { trn(it, "1 update available", "$it updates available", "1 Update verfügbar", "$it Updates verfügbar") },
        sources.takeIf { it > 0 }?.let { trn(it, "1 better source", "$it better sources", "1 bessere Quelle", "$it bessere Quellen") },
    ).joinToString(" · ")
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AppIcon(Icons.ArrowUp, MaterialTheme.colorScheme.primary, 13.dp)
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The pack's icon as the morph carries it: same element on the card and in the pack's header. */
@Composable
fun MorphPackAvatar(id: PackId, name: String, size: Dp, corner: Dp, morph: Boolean) {
    Box(Modifier.sharedPiece(MorphKeys.packIcon(id.value), enabled = morph)) { PackAvatar(id.path, name, size = size, corner = corner) }
}

@Composable
private fun ContinueCard(item: PackListItem.Loaded, pending: Int, link: HomeLink?, updates: Int, sources: Int, base: String?, onPlay: (() -> Unit)?, morph: Boolean, onClick: () -> Unit) {
    val s = item.summary
    val extra = AppTheme.extra
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(Radii.xl)
    val continueFill = lerp(extra.card, MaterialTheme.colorScheme.primaryContainer, 0.6f)
    Box(
        Modifier.fillMaxWidth().height(156.dp)
            .sharedContainer(MorphKeys.packCard(s.id.value), shape, enabled = morph)
            // a grass-tinted block, like main's "Continue" panel
            .cardSurface(interaction, shape, fill = continueFill, hoverFill = lerp(continueFill, Color.White, 0.04f))
            .clickable(interactionSource = interaction, indication = FocusRing, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = Spacing.xl, vertical = Spacing.lg), verticalAlignment = Alignment.CenterVertically) {
            MorphPackAvatar(s.id, s.name, 92.dp, Radii.lg, morph)
            Spacer(Modifier.width(Spacing.xl))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(tr("Continue where you left off", "Weitermachen").uppercase(), style = PixelSection,
                    color = MaterialTheme.colorScheme.primary, maxLines = 1)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.name, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).sharedPiece(MorphKeys.packName(s.id.value), enabled = morph, text = true))
                    Spacer(Modifier.width(8.dp)); CountSlot(pending)
                }
                Text(facts(item), style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                base?.let { BasedOn(it) }
                if (updates > 0 || sources > 0) { Spacer(Modifier.height(6.dp)); UpdatesNote(updates, sources) }
            }
            Spacer(Modifier.width(Spacing.lg))
            // the buttons take the room they need
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                onPlay?.let {
                    BlockButton(variant = BlockVariant.Secondary, onClick = it) {
                        if (link?.launchesDirectly != false) IconLabel(Icons.Play, tr("Play", "Spielen"))
                        else IconLabel(Icons.ExternalLink, tr("Open ${link.launcher.displayName.substringBefore(' ')}", "${link.launcher.displayName.substringBefore(' ')} öffnen"))
                    }
                }
                BlockButton(onClick = onClick) { IconLabel(Icons.ChevronRight, tr("Open pack", "Pack öffnen")) }
            }
        }
        // the same corner as on the pack cards
        Box(Modifier.align(Alignment.TopEnd).padding(top = Spacing.lg, end = Spacing.xl)) { PackLogos(link, s) }
    }
}

@Composable
private fun PackCard(item: PackListItem, pending: Int, link: HomeLink?, updates: Int, sources: Int, base: String?, editInStudio: (() -> Unit)?, modifier: Modifier, morph: Boolean, onClick: () -> Unit) {
    val extra = AppTheme.extra
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(Radii.lg)
    val key = item.id.value
    Box(
        modifier.height(PackCardHeight).fillMaxWidth()
            .sharedContainer(MorphKeys.packCard(key), shape, enabled = morph)
            .cardSurface(interaction, shape)
            .clickable(interactionSource = interaction, indication = FocusRing, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
    ) {
        Column(Modifier.fillMaxSize().padding(start = Spacing.lg, end = Spacing.md, top = Spacing.lg, bottom = Spacing.sm)) {
            Row(verticalAlignment = Alignment.Top) {
                MorphPackAvatar(item.id, name(item), 56.dp, Radii.sm, morph)
                Spacer(Modifier.weight(1f))
                // where it plays and what it runs on, as their logos; the planned count beside them
                Row(Modifier.height(34.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PackLogos(link, (item as? PackListItem.Loaded)?.summary)
                    if (pending > 0) CountSlot(pending)
                }
            }
            Spacer(Modifier.height(Spacing.md))
            Text(name(item), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.sharedPiece(MorphKeys.packName(key), enabled = morph, text = true))
            when (item) {
                is PackListItem.Loaded -> {
                    Text(facts(item), style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    base?.let { BasedOn(it) }
                    // released from Studio: played as released here, changed over there
                    editInStudio?.let { edit ->
                        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AppIcon(Icons.Sparkles, extra.base, 12.dp)
                            Text(tr("From Studio", "Aus dem Studio"), style = MaterialTheme.typography.bodySmall, color = extra.base)
                            TextLink(tr("Edit in Studio", "Im Studio bearbeiten"), edit, color = extra.muted)
                        }
                    }
                }
                is PackListItem.Broken -> WithTooltip(item.reason) {
                    Text(tr("Can't be read", "Nicht lesbar"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 1)
                }
            }
            Spacer(Modifier.weight(1f))
            if (updates > 0 || sources > 0) UpdatesNote(updates, sources, Modifier.padding(bottom = Spacing.sm))
        }
    }
}

/** "▣ Based on COBBLEVERSE", in the base's colour. */
@Composable
private fun BasedOn(name: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        BaseMark(12.dp)
        Text(tr("Based on $name", "Basiert auf $name"), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.base, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A pack's right-click menu, in the app's own menu style, opened where the pointer is. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun PackContextMenu(onOpen: () -> Unit, onReveal: () -> Unit, onRemove: () -> Unit, onDelete: () -> Unit, content: @Composable () -> Unit) {
    var open by remember { mutableStateOf(false) }
    var at by remember { mutableStateOf(androidx.compose.ui.unit.DpOffset.Zero) }
    var height by remember { mutableStateOf(0) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    Box(Modifier
        .onSizeChanged { height = it.height }
        .onPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press) { e ->
            if (e.buttons.isSecondaryPressed) {
                val p = e.changes.first().position
                // the menu's offset counts from the box's bottom-left corner
                at = with(density) { androidx.compose.ui.unit.DpOffset(p.x.toDp(), (p.y - height).toDp()) }
                open = true
            }
        }) {
        content()
        DropdownMenu(open, { open = false }, offset = at) {
            @Composable fun item(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, color: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) =
                DropdownMenuItem(text = { Text(label, color = color) }, leadingIcon = { AppIcon(icon, color, 16.dp) }, onClick = { open = false; onClick() })
            item(Icons.ChevronRight, tr("Open pack", "Pack öffnen"), onClick = onOpen)
            item(Icons.FolderOpen, tr("Open folder", "Ordner öffnen"), onClick = onReveal)
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            item(Icons.Minus, tr("Remove from list", "Aus der Liste entfernen"), onClick = onRemove)
            item(Icons.Trash2, tr("Delete from disk…", "Von der Festplatte löschen…"), MaterialTheme.colorScheme.error, onClick = onDelete)
        }
    }
}

@Composable
private fun EmptyHome(onCreate: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(80.dp).slot(corner = Radii.lg), contentAlignment = Alignment.Center) {
                AppIcon(Icons.Box, MaterialTheme.colorScheme.primary, 36.dp)
            }
            Spacer(Modifier.height(4.dp))
            Text(tr("No packs yet", "Noch keine Packs"), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(4.dp))
            BlockButton(onClick = onCreate) { IconLabel(Icons.Plus, tr("Create / Import", "Erstellen / Importieren")) }
        }
    }
}

fun ago(epochMillis: Long): String {
    val d = Duration.between(Instant.ofEpochMilli(epochMillis), Instant.now())
    return when {
        d.toMinutes() < 1 -> tr("just now", "gerade eben")
        d.toHours() < 1 -> tr("${d.toMinutes()} min ago", "vor ${d.toMinutes()} Min.")
        d.toDays() < 1 -> tr("${d.toHours()} h ago", "vor ${d.toHours()} Std.")
        d.toDays() < 30 -> trn(d.toDays().toInt(), "yesterday", "${d.toDays()} days ago", "gestern", "vor ${d.toDays()} Tagen")
        else -> tr("${d.toDays() / 30} months ago", "vor ${d.toDays() / 30} Monaten")
    }
}
