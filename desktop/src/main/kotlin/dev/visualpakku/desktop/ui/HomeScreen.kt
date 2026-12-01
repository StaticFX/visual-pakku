package dev.visualpakku.desktop.ui

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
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

/** The launcher instance a pack is linked to, as the home page shows it. */
data class HomeLink(val launcher: dev.visualpakku.core.instances.LauncherKind, val instanceName: String, val icon: java.nio.file.Path?,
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
) {
    val extra = AppTheme.extra
    var query by remember { mutableStateOf("") }
    // content capped and centered on very wide windows
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.widthIn(max = 1280.dp).fillMaxSize().padding(horizontal = Spacing.pageH, vertical = Spacing.sm)) {
        Row(Modifier.height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Your modpacks", "Deine Modpacks"), style = MaterialTheme.typography.headlineMedium, maxLines = 1, softWrap = false)
            (state as? PackListState.Success)?.items?.size?.takeIf { it > 0 }?.let { n ->
                Spacer(Modifier.width(Spacing.md))
                Box(Modifier.clip(RoundedCornerShape(Radii.pill)).background(extra.card).padding(horizontal = 10.dp, vertical = 2.dp)) {
                    Text("$n", style = MaterialTheme.typography.labelMedium, color = extra.muted)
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
                                ContinueCard(recent as PackListItem.Loaded, pendingCounts[recent.id] ?: 0, links[recent.id], updateCounts[recent.id] ?: 0,
                                    onPlay?.takeIf { links[recent.id] != null }?.let { p -> { p(recent.id) } }, morph = heroMorphs) {
                                    PackMorph.fromHero = true; onOpen(recent.id)
                                }
                            }
                            item(span = { GridItemSpan(maxLineSpan) }, key = "all-label") {
                                Text(tr("ALL PACKS", "ALLE PACKS"), style = MaterialTheme.typography.labelSmall, color = extra.subtle, modifier = Modifier.padding(top = Spacing.md))
                            }
                        }
                        items(items, key = { it.id.value }) { item ->
                            ContextMenuArea(items = { listOf(ContextMenuItem(tr("Remove from list", "Aus Liste entfernen")) { onRemove(item.id) }) }) {
                                PackCard(item, pendingCounts[item.id] ?: 0, links[item.id], updateCounts[item.id] ?: 0, Modifier.animateItem(),
                                    morph = !(heroMorphs && item.id == recent?.id)) {
                                    PackMorph.fromHero = false; onOpen(item.id)
                                }
                            }
                        }
                        item(key = "create-import") { CreateTile(onCreate) }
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

/**
 * The pack's picture as a soft wash of colour: the icon blown up and blurred behind the card's
 * top, fading into the card. Gives every pack its own tint without any artwork.
 */
@Composable
internal fun PackCover(path: java.nio.file.Path, name: String, modifier: Modifier, fade: Color, strength: Float = 0.55f, horizontal: Boolean = false) {
    Box(modifier.clipToBounds()) {
        Box(Modifier.matchParentSize().blur(36.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.requiredSize(360.dp).graphicsLayer { alpha = strength }) { PackAvatar(path, name, size = 360.dp, corner = 0.dp) }
        }
        Box(Modifier.matchParentSize().background(
            if (horizontal) Brush.horizontalGradient(0f to fade.copy(alpha = 0.55f), 0.55f to fade.copy(alpha = 0.9f), 1f to fade)
            else Brush.verticalGradient(0f to fade.copy(alpha = 0.15f), 1f to fade)))
    }
}

/** The planned-changes count as a small gold badge; an empty slot when 0 so names end at the same place. */
@Composable
private fun CountSlot(pending: Int) {
    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
        if (pending > 0) WithTooltip(trn(pending, "1 planned change", "$pending planned changes", "1 geplante Änderung", "$pending geplante Änderungen")) {
            Box(Modifier.defaultMinSize(20.dp, 20.dp).clip(RoundedCornerShape(Radii.pill)).background(AppTheme.extra.pending).padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center) {
                Text("$pending", style = dev.visualpakku.desktop.theme.pixelCount(), color = Color(0xFF1A1400))
            }
        }
    }
}

/** Where the pack plays, as a soft chip: launcher logo, launcher, instance. */
@Composable
private fun LinkChip(link: HomeLink?) {
    val extra = AppTheme.extra
    Row(
        Modifier.height(26.dp).clip(RoundedCornerShape(Radii.pill)).background(Color.Black.copy(alpha = 0.28f)).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (link == null) {
            AppIcon(Icons.Link2, extra.subtle, 13.dp)
            Text(tr("Not linked to a launcher", "Mit keinem Launcher verknüpft"), style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1)
        } else {
            LauncherLogo(link.launcher, 14.dp)
            Text(link.launcher.displayName, style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1)
            Text("·", style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            Text(link.instanceName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 280.dp))
        }
    }
}

/** Footer of a card: where the pack plays (launcher logo + instance) and its update count. */
@Composable
private fun CardFooter(link: HomeLink?, updates: Int) {
    val extra = AppTheme.extra
    Row(Modifier.fillMaxWidth().height(26.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (link == null) {
            AppIcon(Icons.Link2, extra.subtle, 14.dp)
            Text(tr("Not linked", "Nicht verknüpft"), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1)
        } else {
            LauncherLogo(link.launcher, 14.dp)
            Text(link.launcher.displayName.substringBefore(' '), style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, softWrap = false)
            Text(link.instanceName, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (updates > 0) WithTooltip(trn(updates, "1 mod update available", "$updates mod updates available", "1 Mod-Update verfügbar", "$updates Mod-Updates verfügbar")) {
            Row(Modifier.clip(RoundedCornerShape(Radii.pill)).background(extra.accentSoft).padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                AppIcon(Icons.ArrowUp, MaterialTheme.colorScheme.primary, 12.dp)
                Text("$updates", style = dev.visualpakku.desktop.theme.pixelCount(), color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** The pack's icon as the morph carries it: same element on the card and in the pack's header. */
@Composable
fun MorphPackAvatar(id: PackId, name: String, size: Dp, corner: Dp, morph: Boolean) {
    Box(Modifier.sharedPiece(MorphKeys.packIcon(id.value), enabled = morph)) { PackAvatar(id.path, name, size = size, corner = corner) }
}

@Composable
private fun ContinueCard(item: PackListItem.Loaded, pending: Int, link: HomeLink?, updates: Int, onPlay: (() -> Unit)?, morph: Boolean, onClick: () -> Unit) {
    val s = item.summary
    val extra = AppTheme.extra
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(Radii.xl)
    Box(
        Modifier.fillMaxWidth().height(156.dp)
            .sharedContainer(MorphKeys.packCard(s.id.value), shape, enabled = morph)
            .cardSurface(interaction, shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
    ) {
        PackCover(s.id.path, s.name, Modifier.matchParentSize(), extra.card, strength = 0.7f, horizontal = true)
        Row(Modifier.fillMaxSize().padding(horizontal = Spacing.xl, vertical = Spacing.lg), verticalAlignment = Alignment.CenterVertically) {
            MorphPackAvatar(s.id, s.name, 92.dp, Radii.xl, morph)
            Spacer(Modifier.width(Spacing.xl))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(tr("Continue where you left off", "Weitermachen").uppercase(), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary, maxLines = 1)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.name, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).sharedPiece(MorphKeys.packName(s.id.value), enabled = morph, text = true))
                    Spacer(Modifier.width(8.dp)); CountSlot(pending)
                }
                Text(facts(item), style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    LinkChip(link)
                    if (updates > 0) Pill(trn(updates, "↑ 1 update", "↑ $updates updates", "↑ 1 Update", "↑ $updates Updates"), MaterialTheme.colorScheme.primary)
                }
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
    }
}

@Composable
private fun PackCard(item: PackListItem, pending: Int, link: HomeLink?, updates: Int, modifier: Modifier, morph: Boolean, onClick: () -> Unit) {
    val extra = AppTheme.extra
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(Radii.lg)
    val key = item.id.value
    Box(
        modifier.height(PackCardHeight).fillMaxWidth()
            .sharedContainer(MorphKeys.packCard(key), shape, enabled = morph)
            .cardSurface(interaction, shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
    ) {
        PackCover(item.id.path, name(item), Modifier.fillMaxWidth().height(84.dp), extra.card, strength = 0.6f)
        Column(Modifier.fillMaxSize().padding(start = Spacing.lg, end = Spacing.md, top = Spacing.lg, bottom = Spacing.sm)) {
            Row(verticalAlignment = Alignment.Top) {
                MorphPackAvatar(item.id, name(item), 56.dp, Radii.lg, morph)
                Spacer(Modifier.weight(1f))
                CountSlot(pending)
            }
            Spacer(Modifier.height(Spacing.md))
            Text(name(item), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.sharedPiece(MorphKeys.packName(key), enabled = morph, text = true))
            when (item) {
                is PackListItem.Loaded -> Text(facts(item), style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                is PackListItem.Broken -> WithTooltip(item.reason) {
                    Text(tr("Can't be read", "Nicht lesbar"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 1)
                }
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { CardFooter(link, updates) }
            }
            Text(item.lastOpened?.let { tr("Opened ", "Geöffnet ") + ago(it) } ?: tr("Not opened yet", "Noch nicht geöffnet"),
                style = MaterialTheme.typography.labelSmall, color = extra.subtle, maxLines = 1)
        }
    }
}

/** The last tile of the grid: an outlined slot that creates or imports a pack. */
@Composable
private fun CreateTile(onCreate: () -> Unit) {
    val extra = AppTheme.extra
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(Radii.lg)
    Column(
        Modifier.height(PackCardHeight).fillMaxWidth()
            .cardSurface(interaction, shape, fill = Color.Transparent, hoverFill = extra.card, lift = false)
            .drawBehind {
                val stroke = 1.5.dp.toPx()
                drawRoundRect(extra.outlineHard, topLeft = androidx.compose.ui.geometry.Offset(stroke / 2, stroke / 2),
                    size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(Radii.lg.toPx()),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(stroke,
                        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))))
            }
            .clickable(interactionSource = interaction, indication = null, onClick = onCreate).padding(Spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(extra.accentSoft), contentAlignment = Alignment.Center) {
            AppIcon(Icons.Plus, MaterialTheme.colorScheme.primary, 20.dp)
        }
        Spacer(Modifier.height(Spacing.md))
        Text(tr("Create / Import", "Erstellen / Importieren"), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(4.dp))
        Text(tr("New pack, modpack or launcher instance", "Neues Pack, Modpack oder Launcher-Instanz"),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun EmptyHome(onCreate: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(80.dp).clip(CircleShape).background(AppTheme.extra.accentSoft), contentAlignment = Alignment.Center) {
                AppIcon(Icons.Box, MaterialTheme.colorScheme.primary, 36.dp)
            }
            Spacer(Modifier.height(4.dp))
            Text(tr("No packs yet", "Noch keine Packs"), style = MaterialTheme.typography.headlineSmall)
            Text(tr("Create a new pack, import one from a launcher or search a modpack on Modrinth.",
                "Lege ein neues Pack an, importiere eins aus einem Launcher oder such ein Modpack auf Modrinth."), color = AppTheme.extra.muted)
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
