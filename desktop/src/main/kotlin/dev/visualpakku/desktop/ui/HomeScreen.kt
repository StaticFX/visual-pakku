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
import dev.visualpakku.core.model.PackId
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.state.PackListItem
import dev.visualpakku.desktop.state.PackListState
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import java.time.Duration
import java.time.Instant

/** Start page: continue where you left off, all packs by last use, create/import. */
@Composable
fun HomeScreen(
    state: PackListState,
    pendingCounts: Map<PackId, Int>,
    onOpen: (PackId) -> Unit,
    onRemove: (PackId) -> Unit,
    onNew: () -> Unit,
    onImport: () -> Unit,
    onOpenFolder: () -> Unit,
) {
    val extra = AppTheme.extra
    var query by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 36.dp, vertical = 28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Your modpacks", "Deine Modpacks"), style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.weight(1f))
            SearchField(query, { query = it }, tr("Search packs …", "Packs suchen …"), Modifier.width(240.dp), leadingIcon = Icons.Search)
            Spacer(Modifier.width(10.dp))
            BlockButton(variant = BlockVariant.Secondary, onClick = onImport) { IconLabel(Icons.FolderInput, tr("Import", "Importieren")) }
            Spacer(Modifier.width(8.dp))
            BlockButton(onClick = onNew) { IconLabel(Icons.Plus, tr("New pack", "Neues Pack")) }
        }
        Spacer(Modifier.height(22.dp))

        when (state) {
            PackListState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            is PackListState.Error -> WarningText(state.message)
            is PackListState.Success -> {
                val items = state.items.filter { query.isBlank() || name(it).contains(query, ignoreCase = true) }
                if (state.items.isEmpty()) {
                    EmptyHome(onNew, onImport, onOpenFolder)
                } else {
                    LazyVerticalGrid(
                        GridCells.Adaptive(260.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(bottom = 40.dp),
                    ) {
                        val recent = items.firstOrNull { it is PackListItem.Loaded && it.lastOpened != null }
                        if (recent != null && query.isBlank()) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "continue") {
                                ContinueCard(recent as PackListItem.Loaded, pendingCounts[recent.id] ?: 0) { onOpen(recent.id) }
                            }
                            item(span = { GridItemSpan(maxLineSpan) }, key = "all-label") {
                                Text(tr("ALL PACKS", "ALLE PACKS"), style = MaterialTheme.typography.labelSmall, color = extra.muted, modifier = Modifier.padding(top = 8.dp))
                            }
                        }
                        items(items, key = { it.id.value }) { item ->
                            ContextMenuArea(items = { listOf(ContextMenuItem(tr("Remove from list", "Aus Liste entfernen")) { onRemove(item.id) }) }) {
                                PackCard(item, pendingCounts[item.id] ?: 0, Modifier.animateItem()) { onOpen(item.id) }
                            }
                        }
                        item(key = "create-import") {
                            Column(
                                Modifier.height(150.dp).fillMaxWidth().clip(MaterialTheme.shapes.large)
                                    .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large).padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(tr("Create / Import", "Erstellen / Importieren"), style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.weight(1f))
                                BlockButton(onClick = onNew, modifier = Modifier.fillMaxWidth()) { IconLabel(Icons.Plus, tr("New pack", "Neues Pack")) }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    BlockButton(variant = BlockVariant.Secondary, onClick = onImport, modifier = Modifier.weight(1f)) { IconLabel(Icons.FolderInput, tr("Import", "Importieren")) }
                                    BlockButton(variant = BlockVariant.Secondary, onClick = onOpenFolder, modifier = Modifier.weight(1f)) { IconLabel(Icons.FolderOpen, tr("Open", "Öffnen")) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun name(item: PackListItem) = when (item) {
    is PackListItem.Loaded -> item.summary.name
    is PackListItem.Broken -> item.id.path.fileName?.toString().orEmpty()
}

@Composable
private fun ContinueCard(item: PackListItem.Loaded, pending: Int, onClick: () -> Unit) {
    val s = item.summary
    val extra = AppTheme.extra
    Row(
        Modifier.fillMaxWidth().hoverScale(1.006f).clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
            .drawBehind { bevel(extra.bevelLight, extra.bevelDark, false, 2.dp.toPx()) }
            .clickable(onClick = onClick).padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InitialsAvatar(s.name, 72.dp, 10.dp)
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("CONTINUE WHERE YOU LEFT OFF", "WEITERMACHEN"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Text(s.name, style = MaterialTheme.typography.headlineSmall)
            PackFacts(item)
        }
        if (pending > 0) Pill(trn(pending, "1 pending change", "$pending pending changes", "1 offene Änderung", "$pending offene Änderungen"), extra.pending, filled = true)
        Spacer(Modifier.width(12.dp))
        BlockButton(onClick = onClick) { IconLabel(Icons.ChevronRight, tr("Open", "Öffnen")) }
    }
}

@Composable
private fun PackCard(item: PackListItem, pending: Int, modifier: Modifier, onClick: () -> Unit) {
    val extra = AppTheme.extra
    Column(
        modifier.height(150.dp).fillMaxWidth().hoverScale(1.02f).clip(MaterialTheme.shapes.large).background(extra.card)
            .drawBehind { bevel(extra.bevelLight, extra.bevelDark, false, 2.dp.toPx()) }
            .clickable(onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            InitialsAvatar(name(item), 40.dp, 8.dp)
            Spacer(Modifier.width(12.dp))
            Text(name(item), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (pending > 0) Pill("$pending", extra.pending, filled = true)
        }
        Spacer(Modifier.weight(1f))
        when (item) {
            is PackListItem.Loaded -> PackFacts(item)
            is PackListItem.Broken -> WarningText(tr("Can't be read: ", "Nicht lesbar: ") + item.reason)
        }
    }
}

@Composable
private fun PackFacts(item: PackListItem.Loaded) {
    val s = item.summary
    val extra = AppTheme.extra
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        s.mcVersions.firstOrNull()?.let { Pill(it, MaterialTheme.colorScheme.onSurface) }
        s.loaders.firstOrNull()?.let { Pill(it.displayName, MaterialTheme.colorScheme.primary) }
        Text(trn(s.projectCount, "1 project", "${s.projectCount} projects", "1 Projekt", "${s.projectCount} Projekte"),
            style = MaterialTheme.typography.bodySmall, color = extra.muted)
        item.lastOpened?.let { Text("· " + ago(it), style = MaterialTheme.typography.bodySmall, color = extra.subtle) }
    }
}

@Composable
private fun EmptyHome(onNew: () -> Unit, onImport: () -> Unit, onOpenFolder: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppIcon(Icons.Box, MaterialTheme.colorScheme.primary, 44.dp)
            Text(tr("No packs yet", "Noch keine Packs"), style = MaterialTheme.typography.headlineSmall)
            Text(tr("Create a new pack, import one from your launcher or open an existing Pakku folder.",
                "Lege ein neues Pack an, importiere eins aus deinem Launcher oder öffne einen Pakku-Ordner."), color = AppTheme.extra.muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BlockButton(onClick = onNew) { IconLabel(Icons.Plus, tr("New pack", "Neues Pack")) }
                BlockButton(variant = BlockVariant.Secondary, onClick = onImport) { IconLabel(Icons.FolderInput, tr("Import", "Importieren")) }
                BlockButton(variant = BlockVariant.Secondary, onClick = onOpenFolder) { IconLabel(Icons.FolderOpen, tr("Open folder", "Ordner öffnen")) }
            }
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
