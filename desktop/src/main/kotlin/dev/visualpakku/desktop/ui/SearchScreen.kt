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
import dev.visualpakku.desktop.state.ConflictCheck
import dev.visualpakku.core.issues.AddConflict
import dev.visualpakku.desktop.state.SearchResults
import dev.visualpakku.desktop.state.SearchViewModel
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import androidx.compose.foundation.clickable
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.core.model.Platform

@Composable
fun SearchScreen(vm: SearchViewModel, onClose: () -> Unit, inCart: (SearchHit) -> Boolean = { false }, onBrowseCurseForge: (() -> Unit)? = null) {
    val filters by vm.filters.collectAsState()
    val results by vm.results.collectAsState()
    val categories by vm.categories.collectAsState()
    val addition by vm.addition.collectAsState()
    val checking by vm.conflicts.collectAsState()
    val installed by vm.installed.collectAsState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    // a click on a result: its Modrinth page, with the same Add button
    var page by remember { mutableStateOf<SearchHit?>(null) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 24.dp)) {
            ScreenHeader(vm.pack.name, onClose, tr("Add mods", "Mods hinzufügen"), actions = {
                vm.platforms.sortedBy { it.ordinal }.forEach { Box(Modifier.alignByBaseline()) { PlatformBadge(it) } }
                onBrowseCurseForge?.let { browse ->
                    Box(Modifier.alignByBaseline()) { WithTooltip(tr("Opens curseforge.com, filtered for this pack. Your downloads are added to the planned changes.",
                        "Öffnet curseforge.com, passend zum Pack gefiltert. Deine Downloads kommen in die geplanten Änderungen.")) {
                        BlockButton(variant = BlockVariant.Secondary, onClick = browse) {
                            PixelIcon(PixelIcons.CurseForge, 14.dp, color = AppTheme.extra.curseForge); Spacer(Modifier.width(8.dp))
                            Text(tr("CurseForge in browser", "CurseForge im Browser"))
                        }
                    } }
                }
            })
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
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clip(MaterialTheme.shapes.small).clickable { vm.setHideInstalled(!filters.hideInstalled) }.padding(end = 6.dp)) {
                    Checkbox(filters.hideInstalled, vm::setHideInstalled, Modifier.size(28.dp))
                    Text(tr("Hide what's in the pack", "Bereits im Pack ausblenden"), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
                }
            }
            Spacer(Modifier.height(16.dp))

            when (val r = results) {
                SearchResults.Loading -> CheckingState(tr("Searching …", "Suche …"))
                is SearchResults.Error -> CenteredMessage(tr("Search failed", "Suche fehlgeschlagen"), r.message)
                is SearchResults.Ready -> {
                    val shown = if (filters.hideInstalled) r.hits.filterNot { h -> h.slugs.values.any { it.lowercase() in installed } } else r.hits
                    val hidden = r.hits.size - shown.size
                    val more = r.hits.size < r.total
                    // everything loaded so far is in the pack: fetch the next page by itself
                    LaunchedEffect(shown.isEmpty(), r.hits.size) { if (shown.isEmpty() && more) vm.loadMore() }
                    if (hidden > 0) Text(trn(hidden, "1 result already in the pack is hidden", "$hidden results already in the pack are hidden",
                        "1 Treffer ist schon im Pack und ausgeblendet", "$hidden Treffer sind schon im Pack und ausgeblendet"),
                        style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle, modifier = Modifier.padding(bottom = 8.dp))
                    if (r.hits.isEmpty()) CenteredMessage(tr("No matches", "Keine Treffer"), icon = Icons.Search)
                    else if (shown.isEmpty() && (more || r.loadingMore)) LoadingState(tr("Looking for more …", "Suche weitere …"))
                    else if (shown.isEmpty() && hidden > 0) CenteredMessage(tr("Everything found is already in the pack", "Alles Gefundene ist schon im Pack"),
                        tr("Untick \"Hide what's in the pack\" to see it.", "Nimm den Haken bei „Bereits im Pack ausblenden“ raus, um es zu sehen."), icon = Icons.Check)
                    else ResultList(vm, r, shown, installed, addition, checking, inCart, onOpen = { page = it })
                }
            }
        }

        page?.let { hit ->
            val slug = hit.slugs[Platform.MODRINTH]
            if (slug != null) ModrinthPageModal(slug, hit.name, action = {
                HitAction(hit, hit.slugs.values.any { it.lowercase() in installed }, vm.isAvailable(hit),
                    adding = (addition as? AdditionState.Planning)?.hit == hit || (checking as? ConflictCheck.Checking)?.hit == hit, inCart = inCart(hit)) { vm.requestAdd(hit, planned = inCart(hit)) }
            }, onClose = { page = null })
        }

        (addition as? AdditionState.Preview)?.let { p ->
            AdditionDialog(p.plan, p.applying, onConfirm = vm::confirmAdd, onDismiss = vm::cancelAdd)
        }
        (checking as? ConflictCheck.Found)?.let { f ->
            ConflictDialog(f.hit, f.conflicts, onAddAnyway = vm::addAnyway, onDismiss = vm::dismissConflicts)
        }
    }
}

@Composable
private fun ResultList(
    vm: SearchViewModel, r: SearchResults.Ready, shown: List<SearchHit>, installed: Set<String>, addition: AdditionState?,
    checking: ConflictCheck?, inCart: (SearchHit) -> Boolean, onOpen: (SearchHit) -> Unit,
) {
    val graphLoaded = vm.graphState.collectAsState().value != null
    val listState = rememberLazyListState()
    val nearEnd by remember { derivedStateOf {
        (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= listState.layoutInfo.totalItemsCount - 4
    } }
    LaunchedEffect(nearEnd, r.hits.size, shown.size) { if (nearEnd) vm.loadMore() }
    LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 80.dp)) {
        items(shown, key = { it.key }) { hit ->
            val isInstalled = hit.slugs.values.any { it.lowercase() in installed }
            Box(Modifier.animateItem()) {
                val planned = inCart(hit)
                HitCard(hit, isInstalled, vm.isAvailable(hit),
                    adding = (addition as? AdditionState.Planning)?.hit == hit || (checking as? ConflictCheck.Checking)?.hit == hit, inCart = planned,
                    warnings = if (isInstalled) emptyList() else remember(hit.key, graphLoaded) { vm.quickConflicts(hit) },
                    onOpen = if (Platform.MODRINTH in hit.slugs) ({ onOpen(hit) }) else null) {
                    vm.requestAdd(hit, planned)
                }
            }
        }
        if (r.loadingMore) item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp)) } }
    }
}

@Composable
private fun HitCard(
    hit: SearchHit, installed: Boolean, available: Boolean, adding: Boolean, inCart: Boolean = false,
    warnings: List<AddConflict> = emptyList(), onOpen: (() -> Unit)? = null, onAdd: () -> Unit,
) {
    SearchResultCard(hit, onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // known before adding: a mod in the pack doesn't work with it, or it's in there already
            if (warnings.isNotEmpty()) WithTooltip(warnings.joinToString("\n") { it.title }) {
                AppIcon(Icons.TriangleAlert, if (warnings.any { it.blocking }) MaterialTheme.colorScheme.error else AppTheme.extra.warning, 18.dp)
            }
            HitAction(hit, installed, available, adding, inCart, onAdd)
        }
    }
}

/** What speaks against adding [hit]; the user decides. Without a version for the pack it can't be added. */
@Composable
private fun ConflictDialog(hit: SearchHit, conflicts: List<AddConflict>, onAddAnyway: () -> Unit, onDismiss: () -> Unit) {
    val extra = AppTheme.extra
    val noVersion = conflicts.any { it.kind == AddConflict.Kind.NO_VERSION }
    Modal(onDismiss, width = 560.dp) {
        Text(
            if (noVersion) tr("${hit.name} can't be added", "${hit.name} kann nicht hinzugefügt werden")
            else if (conflicts.any { it.blocking }) tr("${hit.name} conflicts with your pack", "${hit.name} verträgt sich nicht mit deinem Pack")
            else tr("Add ${hit.name}?", "${hit.name} hinzufügen?"),
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
        )
        conflicts.forEach { c ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppIcon(Icons.TriangleAlert, if (c.blocking) MaterialTheme.colorScheme.error else extra.warning, 16.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(c.title, fontWeight = FontWeight.Medium)
                    Text(c.detail, style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            if (noVersion) BlockButton(onClick = onDismiss) { Text(tr("OK", "OK")) }
            else {
                BlockButton(variant = BlockVariant.Secondary, onClick = onDismiss) { Text(tr("Cancel", "Abbrechen")) }
                BlockButton(variant = if (conflicts.any { it.blocking }) BlockVariant.Secondary else BlockVariant.Primary, onClick = onAddAnyway) {
                    Text(tr("Add anyway", "Trotzdem hinzufügen"))
                }
            }
        }
    }
}

/** "Add", "Planned", "In pack" or "Not available": on a result and on its page. */
@Composable
private fun HitAction(hit: SearchHit, installed: Boolean, available: Boolean, adding: Boolean, inCart: Boolean, onAdd: () -> Unit) {
    val extra = AppTheme.extra
    when {
        installed -> Pill(tr("In pack", "Im Pack"), MaterialTheme.colorScheme.secondary, filled = true)
        !available -> WithTooltip(tr("Not available on this pack's platform", "Nicht auf der Plattform dieses Packs verfügbar")) { Pill(tr("Not available", "Nicht verfügbar"), extra.muted) }
        inCart -> BlockButton(variant = BlockVariant.Secondary, onClick = onAdd) { IconLabel(Icons.Check, tr("Planned", "Geplant")) }
        adding -> BlockButton(onClick = {}, enabled = false) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { CheckingIndicator(14.dp, LocalContentColor.current); Text(tr("Checking …", "Prüfe …")) }
        }
        else -> BlockButton(onClick = onAdd) { IconLabel(Icons.Plus, tr("Add", "Hinzufügen")) }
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
            BlockButton(variant = BlockVariant.Secondary, onClick = onDismiss) { Text(if (plan.newProjectCount == 0) tr("Close", "Schließen") else tr("Cancel", "Abbrechen")) }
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

internal fun prettyCategory(id: String) = id.replace('-', ' ').replaceFirstChar { it.uppercase() }

internal fun formatDownloads(n: Long): String = when {
    n >= 1_000_000 -> tr("%.1fM", "%.1f Mio.").format(n / 1_000_000.0)
    n >= 1_000 -> tr("%.0fk", "%.0f Tsd.").format(n / 1_000.0)
    else -> n.toString()
}
