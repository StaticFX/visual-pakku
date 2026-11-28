package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.model.AdditionPlan
import dev.visualpakku.core.model.PlannedProject
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.SearchHit
import dev.visualpakku.desktop.state.AdditionState
import dev.visualpakku.desktop.state.SearchResults
import dev.visualpakku.desktop.state.SearchViewModel
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

@Composable
fun SearchScreen(vm: SearchViewModel, onClose: () -> Unit, inCart: (SearchHit) -> Boolean = { false }) {
    val filters by vm.filters.collectAsState()
    val results by vm.results.collectAsState()
    val categories by vm.categories.collectAsState()
    val addition by vm.addition.collectAsState()
    val installed by vm.installed.collectAsState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BackLink(vm.pack.name, onClose)
                Spacer(Modifier.width(8.dp))
                Text(tr("Add mods", "Hinzufügen"), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.weight(1f))
                vm.platforms.sortedBy { it.ordinal }.forEach { Box(Modifier.padding(start = 4.dp)) { PlatformBadge(it) } }
            }
            if (vm.missingCurseForgeKey) {
                WarningText(
                    tr("This pack uses CurseForge, but no API key is set up. Only Modrinth is searched.", "Dieses Pack nutzt CurseForge, aber es ist kein API-Key eingerichtet. Es wird nur Modrinth durchsucht."),
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Spacer(Modifier.height(16.dp))

            SearchField(filters.text, vm::setText, tr("Search mods, resource packs, shaders …", "Mods, Resource Packs, Shader suchen …"), Modifier.fillMaxWidth().focusRequester(focus), leadingIcon = Icons.Search)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Segmented(
                    listOf(ProjectKind.MOD, ProjectKind.RESOURCE_PACK, ProjectKind.SHADER, ProjectKind.DATA_PACK),
                    filters.kind, ::kindLabel, vm::setKind,
                )
                Select(
                    filters.category, listOf<String?>(null) + categories.map { it.id },
                    { it?.let(::prettyCategory) ?: tr("All categories", "Alle Kategorien") }, vm::setCategory, Modifier.width(200.dp),
                    placeholder = tr("All categories", "Alle Kategorien"),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(filters.matchPack, vm::setMatchPack, Modifier.size(28.dp))
                    val loader = vm.pack.loaders.firstOrNull()?.displayName
                    Text(
                        tr("Only ", "Nur ") + "${vm.pack.mcVersions.firstOrNull() ?: ""}${if (filters.kind == ProjectKind.MOD && loader != null) " · $loader" else ""}",
                        style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            when (val r = results) {
                SearchResults.Loading -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                is SearchResults.Error -> CenteredMessage(tr("Search failed", "Suche fehlgeschlagen"), r.message)
                is SearchResults.Ready -> if (r.hits.isEmpty()) CenteredMessage(tr("No matches", "Keine Treffer"), tr("Try other search terms or fewer filters.", "Andere Suchbegriffe oder weniger Filter probieren."), icon = Icons.Search) else {
                    val listState = rememberLazyListState()
                    val nearEnd by remember { derivedStateOf {
                        (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= listState.layoutInfo.totalItemsCount - 4
                    } }
                    LaunchedEffect(nearEnd, r.hits.size) { if (nearEnd) vm.loadMore() }
                    LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 80.dp)) {
                        items(r.hits, key = { it.key }) { hit ->
                            val isInstalled = hit.slugs.values.any { it.lowercase() in installed }
                            Box(Modifier.animateItem()) {
                                HitCard(hit, isInstalled, vm.isAvailable(hit), adding = (addition as? AdditionState.Planning)?.hit == hit, inCart = inCart(hit)) {
                                    vm.requestAdd(hit)
                                }
                            }
                        }
                        if (r.loadingMore) item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp)) } }
                    }
                }
            }
        }

        (addition as? AdditionState.Preview)?.let { p ->
            AdditionDialog(p.plan, p.applying, onConfirm = vm::confirmAdd, onDismiss = vm::cancelAdd)
        }
    }
}

@Composable
private fun HitCard(hit: SearchHit, installed: Boolean, available: Boolean, adding: Boolean, inCart: Boolean = false, onAdd: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val extra = AppTheme.extra
    val bg by androidx.compose.animation.animateColorAsState(if (hovered) extra.cardHover else extra.card, androidx.compose.animation.core.tween(Motion.SHORT))
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(bg)
            .hoverable(interaction).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProjectIcon(hit.iconUrl, hit.name, 52.dp, 14.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(hit.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (hit.author.isNotBlank()) Text(tr("by ${hit.author}", "von ${hit.author}"), style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1)
            }
            Text(hit.summary, style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("${formatDownloads(hit.downloads)} downloads", "${formatDownloads(hit.downloads)} Downloads"), style = MaterialTheme.typography.labelSmall, color = extra.subtle)
                hit.categories.take(4).forEach { Pill(prettyCategory(it), extra.muted) }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { hit.slugs.keys.sortedBy { it.ordinal }.forEach { PlatformBadge(it) } }
            when {
                installed -> Pill(tr("In pack", "Im Pack"), MaterialTheme.colorScheme.secondary, filled = true)
                !available -> WithTooltip(tr("Not available on this pack's platform", "Nicht auf der Plattform dieses Packs verfügbar")) { Pill(tr("Not available", "Nicht verfügbar"), extra.subtle) }
                inCart -> BlockButton(variant = BlockVariant.Secondary, onClick = onAdd) { IconLabel(Icons.Check, tr("In changes", "Vorgemerkt")) }
                else -> BlockButton(onClick = onAdd, enabled = !adding) { IconLabel(Icons.Plus, tr("Add", "Hinzufügen")) }
            }
        }
    }
}

@Composable
fun AdditionDialog(plan: AdditionPlan, applying: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val extra = AppTheme.extra
    Modal(onDismiss, width = 560.dp) {
        Text(
            if (plan.rootAlreadyInstalled) tr("${plan.root.name} is already in the pack", "${plan.root.name} ist schon im Pack") else tr("Add ${plan.root.name}?", "${plan.root.name} hinzufügen?"),
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
        )
        if (!plan.rootAlreadyInstalled) PlannedRow(plan.root)

        if (plan.dependencies.isNotEmpty()) {
            FieldLabel(tr("Also added as dependencies (${plan.dependencies.size})", "Wird zusätzlich als Abhängigkeit hinzugefügt (${plan.dependencies.size})"))
            Column(Modifier.heightIn(max = 240.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                plan.dependencies.forEach { PlannedRow(it) }
            }
        }
        if (plan.alreadyPresent.isNotEmpty()) {
            Text(tr("Already present: ", "Bereits vorhanden: ") + plan.alreadyPresent.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
        plan.warnings.forEach { WarningText(it) }

        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onDismiss) { Text(if (plan.newProjectCount == 0) tr("Close", "Schließen") else tr("Cancel", "Abbrechen")) }
            if (plan.newProjectCount > 0) {
                Spacer(Modifier.width(8.dp))
                BlockButton(onClick = onConfirm, enabled = !applying) {
                    if (applying) { CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                    Text(if (plan.newProjectCount == 1) tr("Add", "Hinzufügen") else tr("Add ${plan.newProjectCount} projects", "${plan.newProjectCount} Projekte hinzufügen"))
                }
            }
        }
    }
}

@Composable
private fun PlannedRow(p: PlannedProject) {
    val extra = AppTheme.extra
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.card).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(p.name, fontWeight = FontWeight.Medium)
            Text(
                p.replacesFile?.let { tr("replaces $it → ${p.fileName}", "ersetzt $it → ${p.fileName}") } ?: (p.fileName ?: tr("No file", "Keine Datei")),
                style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (p.notRecommended) Text(tr("Versions differ between platforms", "Versionen unterscheiden sich zwischen den Plattformen"), style = MaterialTheme.typography.bodySmall, color = extra.warning)
        }
        Spacer(Modifier.width(8.dp))
        SideChip(p.side)
    }
}

private fun prettyCategory(id: String) = id.replace('-', ' ').replaceFirstChar { it.uppercase() }

private fun formatDownloads(n: Long): String = when {
    n >= 1_000_000 -> tr("%.1fM", "%.1f Mio.").format(n / 1_000_000.0)
    n >= 1_000 -> tr("%.0fk", "%.0f Tsd.").format(n / 1_000.0)
    else -> n.toString()
}
