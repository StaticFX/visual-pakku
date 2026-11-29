package dev.visualpakku.desktop.ui

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import dev.visualpakku.core.model.PackId
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.state.PackListItem
import dev.visualpakku.desktop.state.PackListState
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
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
    // same page padding as the pack screen; content capped and centered on very wide windows
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.widthIn(max = 1280.dp).fillMaxSize().padding(horizontal = 28.dp, vertical = 24.dp)) {
        Row(Modifier.height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Your modpacks", "Deine Modpacks"), style = MaterialTheme.typography.headlineMedium, maxLines = 1, softWrap = false)
            Spacer(Modifier.weight(1f).widthIn(min = 16.dp))
            SearchField(query, { query = it }, tr("Search packs …", "Packs suchen …"), Modifier.widthIn(min = 160.dp, max = 240.dp).width(240.dp), leadingIcon = Icons.Search)
            Spacer(Modifier.width(8.dp))
            BlockButton(onClick = onCreate) { IconLabel(Icons.Plus, tr("Create / Import", "Erstellen / Importieren")) }
        }
        Spacer(Modifier.height(24.dp))
        header()

        when (state) {
            PackListState.Loading -> LoadingState(tr("Loading your packs …", "Lade deine Packs …"))
            is PackListState.Error -> WarningText(state.message)
            is PackListState.Success -> {
                val items = state.items.filter { query.isBlank() || name(it).contains(query, ignoreCase = true) }
                if (state.items.isEmpty()) {
                    EmptyHome(onCreate)
                } else {
                    LazyVerticalGrid(
                        GridCells.Adaptive(300.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(bottom = 40.dp),
                    ) {
                        val recent = items.firstOrNull { it is PackListItem.Loaded && it.lastOpened != null }
                        if (recent != null && query.isBlank()) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "continue") {
                                ContinueCard(recent as PackListItem.Loaded, pendingCounts[recent.id] ?: 0, links[recent.id], updateCounts[recent.id] ?: 0,
                                    onPlay?.takeIf { links[recent.id] != null }?.let { p -> { p(recent.id) } }) { onOpen(recent.id) }
                            }
                            item(span = { GridItemSpan(maxLineSpan) }, key = "all-label") {
                                Text(tr("ALL PACKS", "ALLE PACKS"), style = MaterialTheme.typography.labelSmall, color = extra.muted, modifier = Modifier.padding(top = 12.dp))
                            }
                        }
                        items(items, key = { it.id.value }) { item ->
                            ContextMenuArea(items = { listOf(ContextMenuItem(tr("Remove from list", "Aus Liste entfernen")) { onRemove(item.id) }) }) {
                                PackCard(item, pendingCounts[item.id] ?: 0, links[item.id], updateCounts[item.id] ?: 0, Modifier.animateItem()) { onOpen(item.id) }
                            }
                        }
                        item(key = "create-import") {
                            // an empty inventory slot, the same size as a pack card
                            Column(
                                Modifier.height(PackCardHeight).fillMaxWidth().slot(corner = 3.dp).hoverScale()
                                    .clickable(onClick = onCreate).padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                AppIcon(Icons.Plus, MaterialTheme.colorScheme.primary, 24.dp)
                                Spacer(Modifier.height(10.dp))
                                Text(tr("Create / Import", "Erstellen / Importieren"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.height(4.dp))
                                Text(tr("New pack, modpack or launcher instance", "Neues Pack, Modpack oder Launcher-Instanz"),
                                    style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 2,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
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
private val PackCardHeight = 148.dp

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

/** The planned-changes count, gold like the top bar's; an empty slot when 0 so names end at the same place. */
@Composable
private fun CountSlot(pending: Int) {
    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
        if (pending > 0) WithTooltip(trn(pending, "1 planned change", "$pending planned changes", "1 geplante Änderung", "$pending geplante Änderungen")) {
            Box(Modifier.defaultMinSize(18.dp, 18.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(2.dp)).background(AppTheme.extra.pending).padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center) {
                Text("$pending", style = dev.visualpakku.desktop.theme.PixelLabel.copy(fontSize = 11.sp), color = Color(0xFF1A1400))
            }
        }
    }
}

/** Where the pack plays, as a small block: launcher logo, launcher, instance. */
@Composable
private fun LinkChip(link: HomeLink?) {
    val extra = AppTheme.extra
    Row(
        Modifier.height(24.dp).slot().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (link == null) {
            AppIcon(Icons.Link2, extra.subtle, 13.dp)
            Text(tr("Not linked to a launcher", "Mit keinem Launcher verknüpft"), style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1)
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
    Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (link == null) {
            AppIcon(Icons.Link2, extra.subtle, 14.dp)
            Text(tr("Not linked", "Nicht verknüpft"), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1)
        } else {
            LauncherLogo(link.launcher, 14.dp)
            Text(link.launcher.displayName.substringBefore(' '), style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, softWrap = false)
            Text(link.instanceName, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (updates > 0) WithTooltip(trn(updates, "1 mod update available", "$updates mod updates available", "1 Mod-Update verfügbar", "$updates Mod-Updates verfügbar")) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                AppIcon(Icons.ArrowUp, MaterialTheme.colorScheme.primary, 12.dp)
                Text("$updates", style = dev.visualpakku.desktop.theme.PixelLabel.copy(fontSize = 11.sp), color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun ContinueCard(item: PackListItem.Loaded, pending: Int, link: HomeLink?, updates: Int, onPlay: (() -> Unit)?, onClick: () -> Unit) {
    val s = item.summary
    val extra = AppTheme.extra
    Row(
        Modifier.fillMaxWidth().height(124.dp).panel(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)).hoverScale()
            .clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PackAvatar(s.id.path, s.name, 72.dp, 6.dp)
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(tr("Continue where you left off", "Weitermachen"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(8.dp)); CountSlot(pending)
            }
            Text(facts(item), style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                LinkChip(link)
                if (updates > 0) Pill(trn(updates, "↑ 1 update", "↑ $updates updates", "↑ 1 Update", "↑ $updates Updates"), MaterialTheme.colorScheme.primary)
            }
        }
        Spacer(Modifier.width(16.dp))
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

@Composable
private fun PackCard(item: PackListItem, pending: Int, link: HomeLink?, updates: Int, modifier: Modifier, onClick: () -> Unit) {
    val extra = AppTheme.extra
    Column(
        modifier.height(PackCardHeight).fillMaxWidth().panel().hoverScale()
            .clickable(onClick = onClick).padding(start = 14.dp, end = 10.dp, top = 14.dp, bottom = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PackAvatar(item.id.path, name(item), 40.dp, 4.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name(item), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                when (item) {
                    is PackListItem.Loaded -> Text(facts(item), style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    is PackListItem.Broken -> WithTooltip(item.reason) {
                        Text(tr("Can't be read", "Nicht lesbar"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 1)
                    }
                }
            }
            CountSlot(pending)
        }
        Spacer(Modifier.weight(1f))
        Text(item.lastOpened?.let { tr("Opened ", "Geöffnet ") + ago(it) } ?: tr("Not opened yet", "Noch nicht geöffnet"),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, modifier = Modifier.padding(bottom = 6.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)))
        CardFooter(link, updates)
    }
}

@Composable
private fun EmptyHome(onCreate: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppIcon(Icons.Box, MaterialTheme.colorScheme.primary, 44.dp)
            Text(tr("No packs yet", "Noch keine Packs"), style = MaterialTheme.typography.headlineSmall)
            Text(tr("Create a new pack, import one from a launcher or search a modpack on Modrinth.",
                "Lege ein neues Pack an, importiere eins aus einem Launcher oder such ein Modpack auf Modrinth."), color = AppTheme.extra.muted)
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
