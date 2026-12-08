package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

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
            DialogTitle(S.deleteFromDisk(name(item)),
                S.packFolder)
            DialogButtons(S.move, { confirmDelete = null; onDelete(item.id) }, { confirmDelete = null }, destructive = true)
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
            Text(S.modpacks, style = MaterialTheme.typography.headlineMedium, maxLines = 1, softWrap = false)
            Spacer(Modifier.weight(1f).widthIn(min = 16.dp))
            SearchField(query, { query = it }, S.searchPacks, Modifier.widthIn(min = 160.dp, max = 260.dp).width(260.dp), leadingIcon = Icons.Search)
            Spacer(Modifier.width(Spacing.sm))
            BlockButton(onClick = onCreate) { IconLabel(Icons.Plus, S.createImport) }
        }
        Spacer(Modifier.height(Spacing.xl))
        header()

        when (state) {
            PackListState.Loading -> LoadingState(S.loadingPacks)
            is PackListState.Error -> WarningText(state.message)
            is PackListState.Success -> {
                val items = state.items.filter { query.isBlank() || name(it).contains(query, ignoreCase = true) }
                if (state.items.isEmpty()) {
                    EmptyHome(onCreate)
                } else {
                    // one grid, last opened first; each card says the one next thing for its pack
                    LazyVerticalGrid(
                        GridCells.Adaptive(380.dp),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
                        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
                        contentPadding = PaddingValues(bottom = 40.dp),
                    ) {
                        items(items, key = { it.id.value }) { item ->
                            menuFor(item) {
                                PackCard(item, pendingCounts[item.id] ?: 0, links[item.id], updateCounts[item.id] ?: 0, sourceCounts[item.id] ?: 0, bases[item.id], fromStudio[item.id]?.let { p -> { onEditInStudio(p) } }, Modifier.animateItem(),
                                    morph = true, onPlay = onPlay?.takeIf { links[item.id] != null }?.let { p -> { p(item.id) } }) {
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
    return listOfNotNull(what, S.projects(s.projectCount)).joinToString("  ·  ")
}

/** The pack's icon as the morph carries it: same element on the card and in the pack's header. */
@Composable
fun MorphPackAvatar(id: PackId, name: String, size: Dp, corner: Dp, morph: Boolean) {
    Box(Modifier.sharedPiece(MorphKeys.packIcon(id.value), enabled = morph)) { PackAvatar(id.path, name, size = size, corner = corner) }
}

/**
 * A pack in the library: what it is (icon, name, Minecraft and loader, when it was last opened), then
 * one line with the next thing to do for it and the button for that. The pack page says the rest.
 */
@Composable
private fun PackCard(item: PackListItem, pending: Int, link: HomeLink?, updates: Int, sources: Int, base: String?, editInStudio: (() -> Unit)?, modifier: Modifier, morph: Boolean,
                     onPlay: (() -> Unit)? = null, onClick: () -> Unit) {
    val extra = AppTheme.extra
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(Radii.lg)
    val key = item.id.value
    Column(
        modifier.fillMaxWidth()
            .sharedContainer(MorphKeys.packCard(key), shape, enabled = morph)
            .cardSurface(interaction, shape)
            .clickable(interactionSource = interaction, indication = FocusRing, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
    ) {
        Row(Modifier.fillMaxWidth().padding(Spacing.lg), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
            MorphPackAvatar(item.id, name(item), 56.dp, Radii.sm, morph)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name(item), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.sharedPiece(MorphKeys.packName(key), enabled = morph, text = true))
                when (item) {
                    is PackListItem.Loaded -> {
                        Text(facts(item), style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        item.lastOpened?.let { Text(S.opened(ago(it)), style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1) }
                        base?.let { BasedOn(it) }
                        // released from Studio: played as released here, changed over there
                        editInStudio?.let { edit ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                AppIcon(Icons.Sparkles, extra.base, 12.dp)
                                Text(S.fromStudio, style = MaterialTheme.typography.bodySmall, color = extra.base)
                                TextLink(S.editStudio, edit, color = extra.muted)
                            }
                        }
                    }
                    is PackListItem.Broken -> WithTooltip(item.reason) {
                        Text(S.cant, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 1)
                    }
                }
            }
        }
        if (item is PackListItem.Loaded) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(extra.hairline))
            NextStep(pending, link, updates, sources, onPlay)
        }
    }
}

/**
 * The one next thing for a pack, most important first: changes to review, then updates, better
 * sources, then where it's played. Coloured square, the step, a quiet rest, and its button.
 */
@Composable
private fun NextStep(pending: Int, link: HomeLink?, updates: Int, sources: Int, onPlay: (() -> Unit)?) {
    val extra = AppTheme.extra
    // just the next step: the instance's name would only crowd it (and get cut off)
    val (text, color) = when {
        pending > 0 -> S.changesReview(pending) to extra.pending
        updates > 0 -> S.updatesAvailableUpdates(updates) to MaterialTheme.colorScheme.primary
        sources > 0 -> S.betterSourcesFound(sources) to MaterialTheme.colorScheme.primary
        link != null -> S.readyPlay to extra.muted
        else -> S.notLauncher to extra.muted
    }
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = Spacing.lg), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Box(Modifier.size(8.dp).background(color))
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = color,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        onPlay?.let { play ->
            BlockButton(variant = BlockVariant.Secondary, onClick = play, horizontalPadding = 12.dp) {
                IconLabel(Icons.Play, if (link?.launchesDirectly == false) S.openLauncher else S.playSpielen)
            }
        }
    }
}

/** "▣ Based on COBBLEVERSE", in the base's colour. */
@Composable
private fun BasedOn(name: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        BaseMark(12.dp)
        Text(S.based(name), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.base, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
            item(Icons.ChevronRight, S.openPack, onClick = onOpen)
            item(Icons.FolderOpen, S.openFolder, onClick = onReveal)
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            item(Icons.Minus, S.removeFrom, onClick = onRemove)
            item(Icons.Trash2, S.deleteFrom, MaterialTheme.colorScheme.error, onClick = onDelete)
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
            Text(S.noPacks, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(4.dp))
            BlockButton(onClick = onCreate) { IconLabel(Icons.Plus, S.createImport) }
        }
    }
}

fun ago(epochMillis: Long): String {
    val d = Duration.between(Instant.ofEpochMilli(epochMillis), Instant.now())
    return when {
        d.toMinutes() < 1 -> S.just
        d.toHours() < 1 -> S.min(d.toMinutes())
        d.toDays() < 1 -> S.hAgo(d.toHours())
        d.toDays() < 30 -> S.days(d.toDays().toInt(), d.toDays())
        else -> S.months(d.toDays() / 30)
    }
}
