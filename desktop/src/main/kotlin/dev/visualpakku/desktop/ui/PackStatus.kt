package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.animateFloat
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import dev.visualpakku.core.compat.LoaderNeed
import dev.visualpakku.core.instances.LauncherKind
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.sync.LoaderSync
import dev.visualpakku.desktop.state.LoaderInfo
import dev.visualpakku.desktop.theme.BlockMetrics
import dev.visualpakku.desktop.theme.PixelLabel
import dev.visualpakku.desktop.theme.PixelSection
import dev.visualpakku.desktop.theme.Radii
import java.nio.file.Path

/**
 * Where a pack stands, as two sides of one link:
 *
 *   [ Visual Pakku: what the pack tracks ]  ──▶  [ Launcher: what the instance has ]
 *
 * Vocabulary (no git words), with the linked instance as the subject on its side: "Has 12 mods
 * that aren't in the pack" (untracked) → Review; "Needs 7 changes from the pack" (pack ahead of
 * it) → Update instance. On the pack side: planned (the cart) → Review; unsaved (uncommitted) →
 * Save version; to upload / new (ahead / behind) → Sync.
 */
data class PackFlowState(
    val instanceName: String? = null,
    val launcher: LauncherKind? = null,
    val onlyInGame: Int = 0,
    /** Whether everything in [onlyInGame] is a mod (else: also resource packs or shaders). */
    val onlyInGameAreMods: Boolean = true,
    /** Files the instance is missing compared with the pack; null while comparing. */
    val notInGame: Int? = null,
    val planned: Int = 0,
    /** Problems the planned changes would cause. */
    val plannedProblems: Int = 0,
    val tracked: Boolean = false,
    val hasRemote: Boolean = false,
    val notSaved: Int = 0,
    val notShared: Int = 0,
    val incoming: Int = 0,
    val errors: Int = 0,
    val warnings: Int = 0,
    /** null: not checked yet. */
    val updates: Int? = null,
    /** Local files that can be linked to a platform project. */
    /** Better sources the background check found (and that aren't planned yet): from where to where. */
    val sourceMoves: List<SourceMove> = emptyList(),
    /** The instance's own Minecraft version and loader, as the launcher has them. */
    val instanceMc: String? = null,
    val instanceLoader: String? = null,
    val instanceIcon: Path? = null,
    /** Mods that are in the instance's mods folder more than once. */
    val duplicatesInGame: Int = 0,
    /** The instance's loader version differs from the pack's; it's one of [notInGame]. */
    val loaderChange: LoaderSync? = null,
    /** The launcher can start this instance itself (Prism); else Play only opens the launcher. */
    val launchesDirectly: Boolean = true,
    /** Mods the pack's loader version doesn't fit (from their jars). */
    val loaderUnmet: List<LoaderNeed> = emptyList(),
    val loader: LoaderInfo? = null,
)

class PackFlowActions(
    val onLinkInstance: () -> Unit = {},
    val onCheckInstance: () -> Unit = {},
    val onTakeIntoPack: () -> Unit = {},
    val onExport: () -> Unit = {},
    val onReviewPlanned: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onShare: () -> Unit = {},
    val onGetNew: () -> Unit = {},
    val onSetUpOnline: () -> Unit = {},
    val onOpenProblems: () -> Unit = {},
    val onOpenUpdates: () -> Unit = {},
    val onLinkSources: () -> Unit = {},
    val onOpenInstanceFolder: () -> Unit = {},
    /** The Debug screen: the game's state, crashes, logs, finding a broken mod; null hides it. */
    val onDebug: (() -> Unit)? = null,
    val onInstallElsewhere: () -> Unit = {},
    /** Starts the game in the launcher; null hides the button. */
    val onPlay: (() -> Unit)? = null,
    /** The instance's settings page; null hides the gear. */
    val onInstanceSettings: (() -> Unit)? = null,
    /** Pick which copy of a twice-installed mod stays. */
    val onFixDuplicates: () -> Unit = {},
    /** Plans the loader version (e.g. the newest one that fits every mod). */
    val onUpdateLoader: (String) -> Unit = {},
)

private enum class Tone { NORMAL, WARN, ERROR }

/** One open item: what, how many, what to do about it. */
private data class StatusItem(val text: String, val action: String, val onClick: () -> Unit, val tone: Tone = Tone.NORMAL,
    /** An improvement on offer, not something wrong: the pack still counts as fine. */
    val upgrade: Boolean = false)

/** The pack's open items in priority order: the first one is "the next thing to do". */
private fun packItems(s: PackFlowState, a: PackFlowActions): List<StatusItem> = buildList {
    if (s.errors > 0) add(StatusItem(trn(s.errors, "1 problem", "${s.errors} problems", "1 Problem", "${s.errors} Probleme") +
        (if (s.warnings > 0) trn(s.warnings, " · 1 warning", " · ${s.warnings} warnings", " · 1 Warnung", " · ${s.warnings} Warnungen") else ""),
        tr("Show problems", "Probleme zeigen"), a.onOpenProblems, Tone.ERROR))
    // planned changes have their own button in the top bar
    if (s.notSaved > 0) add(StatusItem(
        trn(s.notSaved, "1 unsaved change", "${s.notSaved} unsaved changes", "1 ungesicherte Änderung", "${s.notSaved} ungesicherte Änderungen"),
        tr("Save version", "Version sichern"), a.onSave))
    if (s.hasRemote && (s.incoming > 0 || s.notShared > 0)) add(StatusItem(
        listOfNotNull(
            s.notShared.takeIf { it > 0 }?.let { tr("↑$it to upload", "↑$it hochzuladen") },
            s.incoming.takeIf { it > 0 }?.let { tr("↓$it new online", "↓$it neu online") },
        ).joinToString(" · "),
        tr("Sync", "Abgleichen"), if (s.incoming > 0) a.onGetNew else a.onShare))
    if ((s.updates ?: 0) > 0) add(StatusItem(trn(s.updates!!, "1 mod update", "${s.updates} mod updates", "1 Mod-Update", "${s.updates} Mod-Updates"), tr("Show updates", "Updates zeigen"), a.onOpenUpdates))
    if (s.errors == 0 && s.warnings > 0) add(StatusItem(trn(s.warnings, "1 warning", "${s.warnings} warnings", "1 Warnung", "${s.warnings} Warnungen"), tr("Show warnings", "Warnungen zeigen"), a.onOpenProblems, Tone.WARN))
    if (s.sourceMoves.isNotEmpty()) add(StatusItem(sourcesText(s.sourceMoves), tr("Review", "Ansehen"), a.onLinkSources, upgrade = true))
}

/**
 * Better sources, by direction: "2 local files are on Modrinth.", "13 CurseForge mods can also come
 * from Modrinth.", or together "2 local files and 13 CurseForge mods can come from Modrinth."
 */
private fun sourcesText(moves: List<SourceMove>): String {
    fun localWord(n: Int) = trn(n, "1 local file", "$n local files", "1 lokale Datei", "$n lokale Dateien")
    fun modWord(n: Int, from: SourceKind) = when (from) {
        SourceKind.CURSEFORGE -> trn(n, "1 CurseForge mod", "$n CurseForge mods", "1 CurseForge-Mod", "$n CurseForge-Mods")
        else -> trn(n, "1 Modrinth mod", "$n Modrinth mods", "1 Modrinth-Mod", "$n Modrinth-Mods")
    }
    return moves.groupBy { it.to }.entries.sortedBy { it.key.ordinal }.joinToString(" ") { (to, list) ->
        val local = list.count { it.from == SourceKind.LOCAL }
        val mods = list.filter { it.from != SourceKind.LOCAL }.groupBy { it.from }
        val modParts = mods.map { (from, l) -> modWord(l.size, from) }
        when {
            mods.isEmpty() -> if (local == 1) tr("1 local file is on ${to.displayName}.", "1 lokale Datei gibt es auf ${to.displayName}.")
                else tr("$local local files are on ${to.displayName}.", "$local lokale Dateien gibt es auf ${to.displayName}.")
            local == 0 -> tr("${modParts.joinToString(" and ")} can also come from ${to.displayName}.", "${modParts.joinToString(" und ")} können auch von ${to.displayName} kommen.")
            else -> tr("${localWord(local)} and ${modParts.joinToString(" and ")} can come from ${to.displayName}.",
                "${localWord(local)} und ${modParts.joinToString(" und ")} können von ${to.displayName} kommen.")
        }
    }
}

@Composable
private fun toneColor(t: Tone) = when (t) {
    Tone.NORMAL -> MaterialTheme.colorScheme.onSurface
    Tone.WARN -> AppTheme.extra.warning
    Tone.ERROR -> MaterialTheme.colorScheme.error
}

// -- the linked instance's state, in sentences about the instance --

private fun needsText(n: Int) = trn(n, "Needs 1 change from the pack", "Needs $n changes from the pack",
    "Braucht 1 Änderung aus dem Pack", "Braucht $n Änderungen aus dem Pack")

private fun loaderText(l: LoaderSync) =
    if (l.downgrade) tr("Runs ${l.displayName} ${l.from}, newer than the pack's ${l.to}", "Nutzt ${l.displayName} ${l.from}, neuer als ${l.to} im Pack")
    else tr("Needs ${l.displayName} ${l.to} from the pack (has ${l.from ?: "?"})", "Braucht ${l.displayName} ${l.to} aus dem Pack (hat ${l.from ?: "?"})")

private fun extraText(n: Int, mods: Boolean) =
    if (mods) trn(n, "Has 1 mod that isn't in the pack", "Has $n mods that aren't in the pack",
        "Hat 1 Mod, der nicht im Pack ist", "Hat $n Mods, die nicht im Pack sind")
    else trn(n, "Has 1 file that isn't in the pack", "Has $n files that aren't in the pack",
        "Hat 1 Datei, die nicht im Pack ist", "Hat $n Dateien, die nicht im Pack sind")

// -- the header: pack card ──▶ instance card --

/** The pack card's own visible actions. */
class PackCardActions(
    val onEditInfo: () -> Unit,
    val onChangeIcon: () -> Unit,
    val onExportFile: () -> Unit,
    val onOpenFolder: () -> Unit,
    /** Null when the pack has no icon of its own. */
    val onRemoveIcon: (() -> Unit)? = null,
    val onRemoveFromList: () -> Unit = {},
    val onDelete: () -> Unit = {},
    /** The modpack the pack is linked to (null: none); [onModpack] unlinks it, or links one. */
    val modpack: String? = null,
    val onModpack: (() -> Unit)? = null,
)

/**
 * The top of a pack: left what Visual Pakku tracks, right how it looks in the launcher, the link
 * between them updates the instance.
 */
@Composable
fun LinkedHeader(details: PackDetails, s: PackFlowState, a: PackFlowActions, pack: PackCardActions) {
    // based on a modpack: a chain of three, modpack → pack → launcher
    LocalBase.current?.let { base -> ChainHeader(base, details, s, a, pack); return }
    // the two cards keep a readable width instead of stretching across wide windows
    // two cards of at most 560dp with a gap of 120–220dp for the cable, the group centered;
    // equal heights without intrinsics, so buttons can wrap onto a second line
    SubcomposeLayout(Modifier.fillMaxWidth()) { c ->
        // too narrow for two cards side by side: stack them, the sync button between them
        if (c.maxWidth < 940.dp.roundToPx()) {
            val full = Constraints(minWidth = c.maxWidth, maxWidth = c.maxWidth)
            val top = subcompose("top") { PackSide(details, s, a, pack, Modifier) }.first().measure(full)
            val mid = subcompose("mid") { LinkConnector(s, a, vertical = true) }.first().measure(Constraints.fixed(c.maxWidth, 108.dp.roundToPx()))
            val bottom = subcompose("bottom") { InstanceSide(s, a, details, Modifier) }.first().measure(full)
            return@SubcomposeLayout layout(c.maxWidth, top.height + mid.height + bottom.height) {
                top.place(0, 0); mid.place(0, top.height); bottom.place(0, top.height + mid.height)
            }
        }
        val maxCard = 540.dp.roundToPx()
        val gap = (c.maxWidth - maxCard * 2).coerceIn(150.dp.roundToPx(), 200.dp.roundToPx())
        val cardW = minOf(maxCard, (c.maxWidth - gap) / 2)
        val loose = Constraints(minWidth = cardW, maxWidth = cardW)
        val h = maxOf(
            subcompose("m1") { CompositionLocalProvider(LocalMorphEnabled provides false) { PackSide(details, s, a, pack, Modifier) } }.first().measure(loose).height,
            subcompose("m2") { CompositionLocalProvider(LocalMorphEnabled provides false) { InstanceSide(s, a, details, Modifier) } }.first().measure(loose).height,
        )
        val fixed = Constraints.fixed(cardW, h)
        val left = subcompose("left") { PackSide(details, s, a, pack, Modifier.fillMaxSize()) }.first().measure(fixed)
        val right = subcompose("right") { InstanceSide(s, a, details, Modifier.fillMaxSize()) }.first().measure(fixed)
        // the cards sit at the left and right edge; the bridge fills the space between them
        val between = c.maxWidth - cardW * 2
        val link = subcompose("link") { LinkConnector(s, a) }.first().measure(Constraints.fixed(between, h))
        layout(c.maxWidth, h) {
            left.place(0, 0); link.place(cardW, 0); right.place(c.maxWidth - cardW, 0)
        }
    }
}

/**
 * modpack → pack → launcher: three cards of the same height, joined by two bridges; the left one
 * (the modpack's updates) in the base's colour. Too narrow for three in a row: stacked.
 */
@Composable
private fun ChainHeader(base: BaseView, details: PackDetails, s: PackFlowState, a: PackFlowActions, pack: PackCardActions) {
    SubcomposeLayout(Modifier.fillMaxWidth()) { c ->
        if (c.maxWidth < 1120.dp.roundToPx()) {
            val full = Constraints(minWidth = c.maxWidth, maxWidth = c.maxWidth)
            val bridge = Constraints.fixed(c.maxWidth, 108.dp.roundToPx())
            val parts = listOf(
                subcompose("b") { BaseSide(base, Modifier) }.first().measure(full),
                subcompose("b-p") { BaseConnector(base, vertical = true) }.first().measure(bridge),
                subcompose("p") { PackSide(details, s, a, pack, Modifier) }.first().measure(full),
                subcompose("p-i") { LinkConnector(s, a, vertical = true) }.first().measure(bridge),
                subcompose("i") { InstanceSide(s, a, details, Modifier) }.first().measure(full),
            )
            return@SubcomposeLayout layout(c.maxWidth, parts.sumOf { it.height }) {
                var y = 0
                parts.forEach { it.place(0, y); y += it.height }
            }
        }
        val maxCard = 480.dp.roundToPx()
        val gap = ((c.maxWidth - maxCard * 3) / 2).coerceIn(110.dp.roundToPx(), 170.dp.roundToPx())
        val cardW = minOf(maxCard, (c.maxWidth - gap * 2) / 3)
        val loose = Constraints(minWidth = cardW, maxWidth = cardW)
        val h = maxOf(
            subcompose("m0") { BaseSide(base, Modifier) }.first().measure(loose).height,
            subcompose("m1") { CompositionLocalProvider(LocalMorphEnabled provides false) { PackSide(details, s, a, pack, Modifier) } }.first().measure(loose).height,
            subcompose("m2") { CompositionLocalProvider(LocalMorphEnabled provides false) { InstanceSide(s, a, details, Modifier) } }.first().measure(loose).height,
        )
        val fixed = Constraints.fixed(cardW, h)
        // the cards spread over the width; the bridges fill what's between them
        val between = (c.maxWidth - cardW * 3) / 2
        val left = subcompose("left") { BaseSide(base, Modifier.fillMaxSize()) }.first().measure(fixed)
        val mid = subcompose("mid") { PackSide(details, s, a, pack, Modifier.fillMaxSize()) }.first().measure(fixed)
        val right = subcompose("right") { InstanceSide(s, a, details, Modifier.fillMaxSize()) }.first().measure(fixed)
        val b1 = subcompose("b1") { BaseConnector(base) }.first().measure(Constraints.fixed(between, h))
        val b2 = subcompose("b2") { LinkConnector(s, a) }.first().measure(Constraints.fixed(between, h))
        layout(c.maxWidth, h) {
            left.place(0, 0); b1.place(cardW, 0)
            mid.place(cardW + between, 0); b2.place(cardW * 2 + between, 0)
            right.place(c.maxWidth - cardW, 0)
        }
    }
}

/** The modpack the pack is based on: what it is, whether the pack still is it, its page and unlinking. */
@Composable
private fun BaseSide(b: BaseView, modifier: Modifier) {
    val extra = AppTheme.extra
    var confirmUnlink by remember { mutableStateOf(false) }
    Card(modifier.border(1.dp, extra.base.copy(alpha = 0.55f), MaterialTheme.shapes.large), footer = {
        CardButtons {
            if (b.locked) BlockButton(variant = BlockVariant.Secondary, onClick = b.onCustomize) { IconLabel(Icons.Pencil, tr("Customize…", "Anpassen…")) }
            b.pageUrl?.let { QuietButton(Icons.ExternalLink, tr("Open page", "Seite öffnen"), b.onOpenPage) }
        }
    }) {
        CardTop(tr("Modpack", "Modpack"), lead = { AppIcon(Icons.Layers, extra.base, 14.dp) }) {
            CardTopButton(Icons.X, tr("Unlink from ${b.name}", "Von ${b.name} lösen")) { confirmUnlink = true }
        }
        Identity(picture = { ProjectIcon(b.iconUrl, b.name, 48.dp, Radii.sm) }, name = b.name, version = b.version,
            facts = tr("Your pack is based on it", "Dein Pack basiert darauf"), factsColor = extra.base)
        Box(Modifier.height(22.dp), contentAlignment = Alignment.CenterStart) { ModifiedState(b, showCustomize = false) }
    }
    if (confirmUnlink) UnlinkDialog(b.name, onConfirm = { confirmUnlink = false; b.onUnlink() }, onDismiss = { confirmUnlink = false })
}

/**
 * The bridge from the modpack to the pack, in the base's colour: its button takes the modpack's new
 * version ("Update 14.2.0"), or says how it stands ("Up to date", "Checking …").
 */
@Composable
private fun BaseConnector(b: BaseView, vertical: Boolean = false) {
    val extra = AppTheme.extra
    val color = extra.base
    val newer = b.newer?.firstOrNull()
    val checking = b.newer == null && b.checkError == null
    var confirmUnlink by remember { mutableStateOf(false) }
    if (confirmUnlink) UnlinkDialog(b.name, onConfirm = { confirmUnlink = false; b.onUnlink() }, onDismiss = { confirmUnlink = false })
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val h = 2.dp.toPx()
            if (vertical) drawRect(color.copy(alpha = 0.55f), Offset(size.width / 2 - h / 2, 0f), Size(h, size.height))
            else drawRect(color.copy(alpha = 0.55f), Offset(0f, size.height / 2 - 12.dp.toPx() - h / 2), Size(size.width, h))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val (tip, onClick) = when {
                b.planned != null -> tr("${b.planned} is in your planned changes", "${b.planned} ist in deinen geplanten Änderungen") to b.onReview
                newer != null -> tr("Take ${b.name} ${newer.versionNumber} into your pack", "${b.name} ${newer.versionNumber} in dein Pack übernehmen") to b.onReview
                b.checkError != null -> (b.checkError + "\n" + tr("Click to try again.", "Klicken zum erneut Versuchen.")) to b.onCheck
                // up to date and still exactly the modpack: the lock, clicking it customizes
                b.locked -> tr("Locked to ${b.name}. Click to customize.", "Auf ${b.name} gesperrt. Klicken zum Anpassen.") to b.onCustomize
                // up to date: the chain itself, clicking it breaks the link
                else -> tr("Linked to ${b.name}. Click to unlink.", "Mit ${b.name} verknüpft. Klicken zum Lösen.") to { confirmUnlink = true }
            }
            WithTooltip(tip) {
                BlockButton(onClick = onClick, modifier = Modifier.size(64.dp), horizontalPadding = 0.dp, enabled = !checking,
                    variant = if (newer != null && b.planned == null) BlockVariant.Primary else BlockVariant.Secondary) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        when {
                            checking -> CheckingIndicator(26.dp, color)
                            b.planned != null -> AppIcon(Icons.Clock, extra.pending, 26.dp)
                            newer != null -> AppIcon(Icons.Layers, LocalContentColor.current, 26.dp)
                            b.checkError != null -> AppIcon(Icons.RotateCcw, extra.warning, 26.dp)
                            b.locked -> AppIcon(Icons.Lock, color, 26.dp)
                            // still linked to it, and nothing new: the chain
                            else -> AppIcon(Icons.Link2, color, 26.dp)
                        }
                    }
                }
            }
            Text(
                when {
                    checking -> tr("Checking …", "Prüfe …")
                    b.planned != null -> tr("Planned", "Geplant")
                    newer != null -> tr("Update ${newer.versionNumber}", "Update ${newer.versionNumber}")
                    b.checkError != null -> tr("Retry", "Erneut")
                    b.locked -> tr("Locked", "Gesperrt")
                    else -> tr("Up to date", "Aktuell")
                },
                style = PixelLabel, color = when { newer != null && b.planned == null -> color; b.planned != null -> extra.pending; else -> extra.muted },
                maxLines = 1,
            )
        }
    }
}

/** "■ GDLAUNCHER ……… ⚙": what the card is about, its settings as an icon top right. */
@Composable
private fun CardTop(text: String, lead: @Composable () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().height(24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        lead()
        Text(text.uppercase(), style = PixelSection, color = AppTheme.extra.muted, modifier = Modifier.weight(1f), maxLines = 1)
        trailing?.invoke()
    }
}

/** A small icon button that fits the card's top line (the line's height, no overhang). */
@Composable
private fun CardTopButton(icon: ImageVector, tooltip: String, active: Boolean = false, onClick: () -> Unit) {
    val extra = AppTheme.extra
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    WithTooltip(tooltip) {
        Box(
            Modifier.size(24.dp).clip(RoundedCornerShape(Radii.sm))
                .background(if (hovered || active) extra.cardHover else Color.Transparent)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = interaction, indication = FocusRing, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { AppIcon(icon, if (hovered || active) MaterialTheme.colorScheme.onSurface else extra.muted, 15.dp) }
    }
}

/** The pack's own settings, as a menu on the card: name and version, icon, folder, and taking it off the list or deleting it. */
@Composable
private fun PackMenu(pack: PackCardActions) {
    var open by remember { mutableStateOf(false) }
    Box {
        CardTopButton(Icons.Settings, tr("Pack settings", "Pack-Einstellungen"), active = open) { open = true }
        DropdownMenu(open, { open = false }) {
            @Composable fun item(icon: ImageVector, label: String, color: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) =
                DropdownMenuItem(text = { Text(label, color = color) }, leadingIcon = { AppIcon(icon, color, 16.dp) }, onClick = { open = false; onClick() })
            item(Icons.FileDiff, tr("Name and version…", "Name und Version…"), onClick = pack.onEditInfo)
            item(Icons.Package, tr("Change icon…", "Icon ändern…"), onClick = pack.onChangeIcon)
            pack.onRemoveIcon?.let { item(Icons.X, tr("Remove icon", "Icon entfernen"), onClick = it) }
            item(Icons.FolderOpen, tr("Open folder", "Ordner öffnen"), onClick = pack.onOpenFolder)
            pack.onModpack?.let { act ->
                item(Icons.Layers, pack.modpack?.let { tr("Unlink from $it…", "Von $it lösen…") } ?: tr("Link to a modpack…", "Mit einem Modpack verknüpfen…"), onClick = act)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            item(Icons.Minus, tr("Remove from the list", "Aus der Liste entfernen"), onClick = pack.onRemoveFromList)
            item(Icons.Trash2, tr("Delete pack…", "Pack löschen…"), MaterialTheme.colorScheme.error, onClick = pack.onDelete)
        }
    }
}

private val CardPadding = PaddingValues(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 10.dp)

/**
 * A side of the link: body on top (what it is, how it stands), a hairline, then its actions in a
 * footer, left-aligned, so both cards read the same way.
 */
@Composable
private fun Card(modifier: Modifier, footer: @Composable () -> Unit, body: @Composable ColumnScope.() -> Unit) {
    // a raised panel: hard edge and bevel, like every block in the app
    Box(modifier.panel(AppTheme.extra.card)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight()) {
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = body)
            // when the other card is taller, the extra space goes above the footer
            Spacer(Modifier.weight(1f, fill = false).heightIn(min = 0.dp).fillMaxHeight())
            HorizontalDivider(Modifier.padding(horizontal = 2.dp), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
            Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp)) { footer() }
        }
    }
}

/** Picture, name and facts in one compact row. */
@Composable
private fun Identity(picture: @Composable () -> Unit, name: String, version: String?, facts: String, factsColor: Color = AppTheme.extra.muted,
                     nameModifier: Modifier = Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        picture()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).then(nameModifier))
                version?.let { Text(it, color = AppTheme.extra.muted, style = MaterialTheme.typography.bodySmall) }
            }
            Text(facts, style = MaterialTheme.typography.bodySmall, color = factsColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** One piece of a state line. */
private data class Part(val text: String, val tone: Tone = Tone.NORMAL, val ok: Boolean = false, val onClick: (() -> Unit)? = null)

/** The state, one entry per line (at most two, then "+N more"); each entry is clickable. */
@Composable
private fun StateRow(parts: List<Part>) {
    val extra = AppTheme.extra
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        parts.take(2).forEach { p ->
            Row(
                Modifier.height(22.dp).clip(MaterialTheme.shapes.extraSmall)
                    .then(if (p.onClick != null) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(onClick = p.onClick) else Modifier),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(18.dp), contentAlignment = Alignment.CenterStart) {
                    if (p.ok) AppIcon(Icons.Check, MaterialTheme.colorScheme.primary, 14.dp)
                    else Box(Modifier.size(6.dp).background(if (p.tone == Tone.NORMAL) extra.pending else toneColor(p.tone)))
                }
                Text(p.text, style = MaterialTheme.typography.bodyMedium, color = if (p.ok) extra.muted else toneColor(p.tone), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (parts.size > 2) {
            val more = parts.drop(2)
            WithTooltip(more.joinToString("\n") { it.text }) {
                Text(tr("+${more.size} more", "+${more.size} weitere"), style = MaterialTheme.typography.bodySmall, color = extra.muted,
                    modifier = Modifier.padding(start = 18.dp))
            }
        }
    }
}

@Composable
private fun PackSide(details: PackDetails, s: PackFlowState, a: PackFlowActions, pack: PackCardActions, modifier: Modifier) {
    val sum = details.summary
    val items = packItems(s, a)
    // the home page's card morphs into this one: its bounds, the icon and the name
    val morph = LocalMorphEnabled.current
    Card(modifier.sharedContainer(MorphKeys.packCard(sum.id.value), MaterialTheme.shapes.large, enabled = morph),
        footer = {
        CardButtons {
            QuietButton(Icons.Upload, tr("Export file", "Exportieren"), pack.onExportFile)
            QuietButton(Icons.FolderOpen, tr("Open folder", "Ordner öffnen"), pack.onOpenFolder)
        }
    }) {
        CardTop("Visual Pakku", lead = { AppLogoIcon(14.dp) }) {
            PackMenu(pack)
        }
        Identity(
            picture = {
                WithTooltip(tr("Change icon", "Icon ändern")) {
                    Box(Modifier.hoverScale(1.05f).clip(RoundedCornerShape(Radii.sm)).clickable(onClick = pack.onChangeIcon)) {
                        MorphPackAvatar(sum.id, sum.name, 48.dp, Radii.sm, morph)
                    }
                }
            },
            name = sum.name, version = sum.version.takeIf { it.isNotBlank() }?.let { if (it.first().lowercaseChar() == 'v' && it.getOrNull(1)?.isDigit() == true) it else "v$it" },
            facts = (sum.mcVersions.map { "Minecraft $it" } + sum.loaders.map { "${it.displayName} ${it.version}".trim() }).joinToString("  ·  "),
            nameModifier = Modifier.sharedPiece(MorphKeys.packName(sum.id.value), enabled = morph, text = true),
        )
        val mods = details.projects.count { it.kind == ProjectKind.MOD }
        // the card says what the pack is; what needs attention is in the banner below
        StateRow(listOf(Part(
            trn(mods, "1 mod", "$mods mods", "1 Mod", "$mods Mods") +
                (details.projects.size - mods).takeIf { it > 0 }?.let { tr(" · $it resources", " · $it Ressourcen") }.orEmpty() + " · " + when {
                !s.tracked -> tr("no saved versions yet", "noch keine gesicherten Versionen")
                s.hasRemote -> tr("online on GitHub", "online auf GitHub")
                else -> tr("saved on this computer", "auf diesem Computer gesichert")
            },
            ok = items.all { it.upgrade })))
    }
}

/**
 * The bridge between the cards: one big button that brings the pack's changes into the instance,
 * on a line joining both sides. Its label says how they stand ("Update 7", "Up to date"); not linked,
 * it links an instance.
 */
@Composable
private fun LinkConnector(s: PackFlowState, a: PackFlowActions, vertical: Boolean = false) {
    val extra = AppTheme.extra
    val linked = s.instanceName != null
    val needs = s.notInGame
    val behind = (needs ?: 0) > 0
    // the instance has what the pack has, but more: not "in sync"
    val extraOnly = linked && !behind && needs != null && (s.onlyInGame > 0 || s.duplicatesInGame > 0)
    val lineColor = when { !linked -> extra.subtle; behind -> extra.pending; extraOnly -> extra.warning; else -> MaterialTheme.colorScheme.primary }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // the line joining both cards, behind the button
        Canvas(Modifier.fillMaxSize()) {
            val h = 2.dp.toPx()
            val dash = 6.dp.toPx()
            if (vertical) {
                // stacked cards: the line runs down from one card to the other, beside the button
                val x = size.width / 2
                if (linked) drawRect(lineColor.copy(alpha = 0.55f), Offset(x - h / 2, 0f), Size(h, size.height))
                else { var y = 0f; while (y < size.height) { drawRect(lineColor.copy(alpha = 0.6f), Offset(x - h / 2, y), Size(h, dash)); y += dash * 2 } }
            } else {
                val y = size.height / 2 - 12.dp.toPx()
                if (linked) drawRect(lineColor.copy(alpha = 0.55f), Offset(0f, y - h / 2), Size(size.width, h))
                else { var x = 0f; while (x < size.width) { drawRect(lineColor.copy(alpha = 0.6f), Offset(x, y - h / 2), Size(dash, h)); x += dash * 2 } }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val (tip, onClick) = when {
                !linked -> tr("Export the pack to a launcher", "Das Pack in einen Launcher exportieren") to a.onInstallElsewhere
                behind -> tr("Update instance", "Instanz aktualisieren") to a.onExport
                extraOnly -> tr("The instance has the pack's mods plus some of its own", "Die Instanz hat die Mods des Packs und noch eigene") to
                    (if (s.duplicatesInGame > 0) a.onFixDuplicates else a.onTakeIntoPack)
                else -> tr("Compare the instance with the pack", "Instanz mit dem Pack vergleichen") to a.onCheckInstance
            }
            WithTooltip(tip) {
                BlockButton(onClick = onClick, modifier = Modifier.size(64.dp), horizontalPadding = 0.dp,
                    variant = if (behind || !linked) BlockVariant.Primary else BlockVariant.Secondary) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        AppIcon(
                            when { !linked -> Icons.Download; needs == null || behind -> Icons.RefreshCw; extraOnly -> Icons.TriangleAlert; else -> Icons.Check },
                            when { extraOnly -> extra.warning; !behind && linked && needs != null -> MaterialTheme.colorScheme.primary; else -> LocalContentColor.current }, 26.dp,
                        )
                    }
                }
            }
            Text(
                when {
                    !linked -> tr("Export", "Exportieren")
                    needs == null -> tr("Comparing …", "Vergleiche …")
                    behind -> tr("Update $needs", "Update $needs")
                    extraOnly -> tr("Review", "Ansehen")
                    else -> tr("Up to date", "Aktuell")
                },
                style = PixelLabel, color = when { behind -> extra.pending; extraOnly -> extra.warning; else -> extra.muted },
            )
        }
    }
}

@Composable
private fun InstanceSide(s: PackFlowState, a: PackFlowActions, details: PackDetails, modifier: Modifier) {
    val extra = AppTheme.extra
    if (s.instanceName == null) {
        // not linked: an empty slot that says what goes here
        val outline = MaterialTheme.colorScheme.outline
        Column(modifier.drawBehindDashed(outline).padding(CardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CardTop(tr("Launcher", "Launcher"), lead = { AppIcon(Icons.Monitor, extra.muted, 14.dp) })
            Text(tr("Not linked to a launcher instance", "Mit keiner Launcher-Instanz verknüpft"), style = MaterialTheme.typography.titleMedium)
            Text(tr("Export the pack to a launcher to play it, or link an instance you already have. Visual Pakku then keeps it up to date.",
                "Exportiere das Pack in einen Launcher, um es zu spielen, oder verknüpfe eine Instanz, die du schon hast. Visual Pakku hält sie dann aktuell."),
                style = MaterialTheme.typography.bodySmall, color = extra.muted)
            Spacer(Modifier.weight(1f))
            // wraps when the card is narrow (three cards in a row)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BlockButton(onClick = a.onInstallElsewhere) { IconLabel(Icons.Download, tr("Export to launcher…", "In Launcher exportieren…")) }
                BlockButton(variant = BlockVariant.Secondary, onClick = a.onLinkInstance) { IconLabel(Icons.Link2, tr("Link to existing…", "Mit bestehender verknüpfen…")) }
            }
        }
        return
    }
    val launcher = s.launcher
    val needs = s.notInGame
    Card(modifier, footer = {
        CardButtons(alignEnd = true) {
            QuietButton(Icons.ListChecks, tr("Compare with the pack", "Mit dem Pack vergleichen"), a.onCheckInstance)
            QuietButton(Icons.FolderOpen, tr("Open folder", "Ordner öffnen"), a.onOpenInstanceFolder)
        }
    }) {
        CardTop(launcher?.displayName ?: tr("Launcher", "Launcher"), lead = { launcher?.let { LauncherLogo(it, 14.dp) } },
            trailing = a.onInstanceSettings?.let { open -> { CardTopButton(Icons.Settings, tr("Instance settings", "Instanz-Einstellungen"), onClick = open) } })
        // identity and state on the left, Play beside them on the right
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val facts = listOfNotNull(s.instanceMc?.let { "Minecraft $it" }, s.instanceLoader).joinToString("  ·  ")
                val packMc = details.summary.mcVersions.firstOrNull()
                val mismatch = s.instanceMc != null && packMc != null && s.instanceMc != packMc
                Identity(
                    picture = { LocalImageIcon(s.instanceIcon, s.instanceName, 40.dp, 8.dp) },
                    name = s.instanceName, version = null,
                    facts = if (mismatch) tr("$facts · the pack is for $packMc", "$facts · das Pack ist für $packMc") else facts.ifEmpty { tr("Linked instance", "Verknüpfte Instanz") },
                    factsColor = if (mismatch) extra.warning else extra.muted,
                )
                // one line saying how it stands; the details and fixes are in the banner below
                StateRow(listOf(when {
                    needs == null -> Part(tr("Comparing with the pack …", "Vergleiche mit dem Pack …"))
                    s.duplicatesInGame > 0 -> Part(trn(s.duplicatesInGame, "1 mod installed twice", "${s.duplicatesInGame} mods installed twice",
                        "1 Mod doppelt installiert", "${s.duplicatesInGame} Mods doppelt installiert"), Tone.ERROR)
                    // only the loader version differs: say which, a file comparison won't show it
                    needs == 1 && s.loaderChange != null -> Part(loaderText(s.loaderChange), Tone.WARN)
                    needs > 0 -> Part(needsText(needs))
                    s.onlyInGame > 0 -> Part(trn(s.onlyInGame, "Matches the pack, plus 1 extra mod", "Matches the pack, plus ${s.onlyInGame} extra mods",
                        "Entspricht dem Pack, plus 1 zusätzlicher Mod", "Entspricht dem Pack, plus ${s.onlyInGame} zusätzliche Mods"), Tone.WARN)
                    else -> Part(tr("Matches the pack", "Entspricht dem Pack"), ok = true)
                }))
            }
            a.onPlay?.let { play ->
                // the instance is behind the pack: say so before playing an old state
                var warn by remember { mutableStateOf(false) }
                // a newer loader in the instance isn't "behind": nothing is missing to play
                val behind = (needs ?: 0) - (if (s.loaderChange?.downgrade == true) 1 else 0)
                if (warn) BehindWarning(s, behind, onSync = { warn = false; a.onExport() }, onPlayAnyway = { warn = false; play() }, onCancel = { warn = false })
                BlockButton(onClick = { if (behind > 0) warn = true else play() }, modifier = Modifier.height(52.dp).widthIn(min = 132.dp), horizontalPadding = 20.dp,
                    variant = if (behind > 0) BlockVariant.Secondary else BlockVariant.Primary) {
                    if (s.launchesDirectly) {
                        AppIcon(Icons.Play, size = 18.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(tr("Play", "Spielen"), style = PixelLabel.copy(fontSize = 17.sp))
                    } else {
                        // this launcher can't start an instance from outside: say what really happens
                        val name = s.launcher?.displayName?.substringBefore(' ') ?: "Launcher"
                        AppIcon(Icons.ExternalLink, size = 16.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Open $name", "$name öffnen"), style = PixelLabel.copy(fontSize = 15.sp))
                    }
                }
            }
        }
    }
}

/**
 * Before playing (or opening the launcher) while the instance still lacks changes from the pack:
 * bring them in first (the recommended way), or go ahead with the instance as it is.
 */
@Composable
private fun BehindWarning(s: PackFlowState, needs: Int, onSync: () -> Unit, onPlayAnyway: () -> Unit, onCancel: () -> Unit) {
    val name = s.instanceName ?: tr("The instance", "Die Instanz")
    val launcher = s.launcher?.displayName?.substringBefore(' ') ?: "Launcher"
    WindowModal(onCancel, width = 500.dp) {
        DialogTitle(tr("$name isn't up to date", "$name ist nicht aktuell"),
            trn(needs, "It still needs 1 change from the pack. If you play now, you play without it.",
                "It still needs $needs changes from the pack. If you play now, you play without them.",
                "Ihr fehlt noch 1 Änderung aus dem Pack. Spielst du jetzt, fehlt sie im Spiel.",
                "Ihr fehlen noch $needs Änderungen aus dem Pack. Spielst du jetzt, fehlen sie im Spiel."))
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextLink(tr("Cancel", "Abbrechen"), onCancel, color = AppTheme.extra.muted)
            Spacer(Modifier.weight(1f))
            BlockButton(variant = BlockVariant.Secondary, onClick = onPlayAnyway) {
                Text(if (s.launchesDirectly) tr("Play anyway", "Trotzdem spielen") else tr("Open $launcher anyway", "$launcher trotzdem öffnen"))
            }
            BlockButton(onClick = onSync) { IconLabel(Icons.RefreshCw, tr("Update first", "Erst aktualisieren")) }
        }
    }
}

/** A card's buttons; they wrap onto a second line in narrow windows. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardButtons(alignEnd: Boolean = false, content: @Composable () -> Unit) {
    FlowRow(Modifier.fillMaxWidth(),
        horizontalArrangement = if (alignEnd) Arrangement.spacedBy(6.dp, Alignment.End) else Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

/** A written-out secondary action: a block button with its border, like the others. */
@Composable
private fun QuietButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    BlockButton(variant = BlockVariant.Secondary, onClick = onClick) { IconLabel(icon, label) }
}

/** A dashed rounded outline: the empty slot for an instance. */
private fun Modifier.drawBehindDashed(color: Color) = this.drawBehind {
    val r = 12.dp.toPx()
    drawRoundRect(color, cornerRadius = CornerRadius(r, r),
        style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))))
}

// -- what needs attention, below the cards --

/** One thing to look at: a title like a state ("Duplicated Mods Detected"), a line of detail, what to do. */
private data class Attention(
    val title: String, val detail: String, val action: String?, val onClick: () -> Unit,
    val error: Boolean, val fromLauncher: Boolean,
    /** Not a problem but an improvement (a better source): its own green banner. */
    val upgrade: Boolean = false,
)

private fun attention(s: PackFlowState, a: PackFlowActions, details: PackDetails): List<Attention> = buildList {
    val launcher = s.launcher?.displayName?.substringBefore(' ') ?: tr("the launcher", "dem Launcher")
    if (s.duplicatesInGame > 0) add(Attention(
        tr("Duplicated Mods Detected", "Doppelte Mods gefunden"),
        trn(s.duplicatesInGame, "1 mod is installed twice in $launcher.", "${s.duplicatesInGame} mods are installed twice in $launcher.",
            "1 Mod ist in $launcher doppelt installiert.", "${s.duplicatesInGame} Mods sind in $launcher doppelt installiert."),
        tr("Fix Now", "Beheben"), a.onFixDuplicates, error = true, fromLauncher = true))
    s.loader?.takeIf { s.loaderUnmet.isNotEmpty() }?.let { l ->
        val names = s.loaderUnmet.map { it.name }.distinct()
        val target = l.fitting
        add(Attention(
            tr("Mods Need Another ${l.displayName}", "Mods brauchen ein anderes ${l.displayName}"),
            names.take(2).joinToString().let { who ->
                val more = if (names.size > 2) tr(" and ${names.size - 2} more", " und ${names.size - 2} weitere") else ""
                if (names.size == 1) tr("$who needs ${l.displayName} ${s.loaderUnmet[0].range}", "$who braucht ${l.displayName} ${s.loaderUnmet[0].range}")
                else tr("$who$more need another ${l.displayName} version", "$who$more brauchen eine andere ${l.displayName}-Version")
            } + tr(", the pack has ${l.version}. The game won't start like this.", ", das Pack hat ${l.version}. So startet das Spiel nicht."),
            target?.let { tr("Use $it", "$it nehmen") }, { target?.let(a.onUpdateLoader) }, error = true, fromLauncher = false))
    }
    if (s.errors > 0) add(Attention(
        tr("Problems In The Pack", "Probleme im Pack"),
        trn(s.errors, "1 problem", "${s.errors} problems", "1 Problem", "${s.errors} Probleme") +
            (if (s.warnings > 0) trn(s.warnings, " and 1 warning", " and ${s.warnings} warnings", " und 1 Warnung", " und ${s.warnings} Warnungen") else "") +
            tr(" can keep the game from starting.", " können den Spielstart verhindern."),
        tr("Show", "Zeigen"), a.onOpenProblems, error = true, fromLauncher = false))
    if (s.instanceName != null) {
        val packMc = details.summary.mcVersions.firstOrNull()
        if (s.instanceMc != null && packMc != null && s.instanceMc != packMc) add(Attention(
            tr("Minecraft Version Mismatch", "Minecraft-Version passt nicht"),
            tr("The instance uses Minecraft ${s.instanceMc}, the pack $packMc. Change it in $launcher.",
                "Die Instanz nutzt Minecraft ${s.instanceMc}, das Pack $packMc. Ändere sie in $launcher."),
            null, {}, error = false, fromLauncher = true))
        if (s.onlyInGame > 0) add(Attention(
            tr("Extra Mods In The Launcher", "Zusätzliche Mods im Launcher"),
            if (s.onlyInGameAreMods) trn(s.onlyInGame, "$launcher has 1 mod that isn't in the pack.", "$launcher has ${s.onlyInGame} mods that aren't in the pack.",
                "$launcher hat 1 Mod, der nicht im Pack ist.", "$launcher hat ${s.onlyInGame} Mods, die nicht im Pack sind.")
            else trn(s.onlyInGame, "$launcher has 1 file that isn't in the pack.", "$launcher has ${s.onlyInGame} files that aren't in the pack.",
                "$launcher hat 1 Datei, die nicht im Pack ist.", "$launcher hat ${s.onlyInGame} Dateien, die nicht im Pack sind."),
            tr("Review", "Ansehen"), a.onTakeIntoPack, error = false, fromLauncher = true))
    }
    if (s.errors == 0 && s.warnings > 0) add(Attention(
        tr("Warnings In The Pack", "Warnungen im Pack"),
        trn(s.warnings, "1 thing in the pack might cause trouble.", "${s.warnings} things in the pack might cause trouble.",
            "1 Sache im Pack könnte Ärger machen.", "${s.warnings} Sachen im Pack könnten Ärger machen."),
        tr("Show", "Zeigen"), a.onOpenProblems, error = false, fromLauncher = false))
    if (s.notSaved > 0) add(Attention(
        tr("Unsaved Changes", "Ungesicherte Änderungen"),
        trn(s.notSaved, "1 change isn't saved as a version yet.", "${s.notSaved} changes aren't saved as a version yet.",
            "1 Änderung ist noch nicht als Version gesichert.", "${s.notSaved} Änderungen sind noch nicht als Version gesichert."),
        tr("Save Version", "Version sichern"), a.onSave, error = false, fromLauncher = false))
    if (s.hasRemote && (s.incoming > 0 || s.notShared > 0)) add(Attention(
        if (s.incoming > 0) tr("New Versions Online", "Neue Versionen online") else tr("Not Uploaded Yet", "Noch nicht hochgeladen"),
        listOfNotNull(
            s.incoming.takeIf { it > 0 }?.let { trn(it, "1 new version on GitHub", "$it new versions on GitHub", "1 neue Version auf GitHub", "$it neue Versionen auf GitHub") },
            s.notShared.takeIf { it > 0 }?.let { trn(it, "1 version to upload", "$it versions to upload", "1 Version hochzuladen", "$it Versionen hochzuladen") },
        ).joinToString(" · ") + ".",
        tr("Sync", "Abgleichen"), if (s.incoming > 0) a.onGetNew else a.onShare, error = false, fromLauncher = false))
    // mod updates aren't here: the list shows them at the top and the toolbar has their button
    if (s.sourceMoves.isNotEmpty()) add(Attention(
        tr("Better sources found", "Bessere Quellen gefunden"),
        sourcesText(s.sourceMoves),
        tr("Review", "Ansehen"), a.onLinkSources, error = false, fromLauncher = false, upgrade = true))
}

/**
 * What needs attention, in GDLauncher's banner style: one banner for errors (red) above one for
 * everything else (amber). A single item fills the banner: pixel title, a quiet line, one green
 * button. Several get a summary title and a row each. "Needs N changes" isn't here: the Update
 * button between the cards says that.
 */
@Composable
fun AttentionBanner(details: PackDetails, s: PackFlowState, a: PackFlowActions, modifier: Modifier = Modifier) {
    val list = attention(s, a, details)
    if (list.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        list.filter { it.error }.takeIf { it.isNotEmpty() }?.let { Banner(it, error = true, s) }
        list.filter { !it.error && !it.upgrade }.takeIf { it.isNotEmpty() }?.let { Banner(it, error = false, s) }
        // an improvement on offer, not a warning: green
        list.filter { it.upgrade }.takeIf { it.isNotEmpty() }?.let { Banner(it, error = false, s, upgrade = true) }
    }
}

@Composable
private fun Banner(items: List<Attention>, error: Boolean, s: PackFlowState, upgrade: Boolean = false) {
    // a block of the ore's colour: redstone for errors, amber for warnings, grass for an upgrade, with its own bevel
    val ore = when { error -> MaterialTheme.colorScheme.error; upgrade -> MaterialTheme.colorScheme.primary; else -> AppTheme.extra.warning }
    val fill = lerp(AppTheme.extra.card, ore, 0.16f)
    val edge = lerp(AppTheme.extra.card, ore, 0.55f)
    val ink = lerp(ore, Color.White, 0.1f)
    val quiet = lerp(MaterialTheme.colorScheme.onSurface, ore, 0.3f)
    val bevelLight = AppTheme.extra.bevelLight; val bevelDark = AppTheme.extra.bevelDark
    val shape = RoundedCornerShape(Radii.lg)
    Column(
        Modifier.fillMaxWidth().border(BlockMetrics.outline, edge, shape).clip(shape).background(fill)
            .drawBehind { bevel(bevelLight, bevelDark, false, BlockMetrics.bevelSmall.toPx()) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val single = items.singleOrNull()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AppIcon(when { error -> Icons.CircleX; upgrade -> Icons.ArrowUp; else -> Icons.TriangleAlert }, ink, 18.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(single?.title ?: if (error) trn(items.size, "1 Problem Needs Attention", "${items.size} Problems Need Attention", "1 Problem braucht Aufmerksamkeit", "${items.size} Probleme brauchen Aufmerksamkeit")
                    else trn(items.size, "1 Thing To Look At", "${items.size} Things To Look At", "1 Sache zum Ansehen", "${items.size} Sachen zum Ansehen"),
                    style = PixelLabel.copy(fontSize = 15.sp), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                single?.let { Text(it.detail, style = MaterialTheme.typography.bodySmall, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            single?.action?.let { BlockButton(onClick = single.onClick) { Text(it) } }
        }
        if (single == null) {
            var all by remember { mutableStateOf(false) }
            val shown = if (all || items.size <= 4) items else items.take(3)
            Box(Modifier.fillMaxWidth().height(1.dp).background(edge.copy(alpha = 0.4f)))
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                shown.forEach { item ->
                    Row(Modifier.fillMaxWidth().padding(start = 30.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        WithTooltip(if (item.fromLauncher) tr("In the launcher", "Im Launcher") else tr("In the pack", "Im Pack")) {
                            if (item.fromLauncher && s.launcher != null) LauncherLogo(s.launcher, 14.dp) else AppLogoIcon(14.dp)
                        }
                        Text(item.title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                        Text(item.detail, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Box(Modifier.width(150.dp), contentAlignment = Alignment.CenterEnd) {
                            item.action?.let { label ->
                                BlockButton(variant = BlockVariant.Secondary, onClick = item.onClick, modifier = Modifier.fillMaxWidth().height(28.dp), horizontalPadding = 10.dp) {
                                    Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
            if (items.size > 4) Row(
                Modifier.padding(start = 30.dp).clip(MaterialTheme.shapes.small).clickable { all = !all }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(if (all) tr("Show less", "Weniger zeigen") else tr("Show ${items.size - 3} more", "${items.size - 3} weitere zeigen"),
                    style = MaterialTheme.typography.bodySmall, color = quiet)
                AppIcon(if (all) Icons.ChevronDown else Icons.ChevronRight, quiet, 12.dp)
            }
        }
    }
}
