package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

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
    /** The game crashed last time it ran (shown on the Problems page, until dismissed). */
    val crashed: Boolean = false,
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


/**
 * Better sources, by direction: "2 local files are on Modrinth.", "13 CurseForge mods can also come
 * from Modrinth.", or together "2 local files and 13 CurseForge mods can come from Modrinth."
 */
private fun sourcesText(moves: List<SourceMove>): String {
    fun localWord(n: Int) = S.localFilesLokale(n)
    fun modWord(n: Int, from: SourceKind) = when (from) {
        SourceKind.CURSEFORGE -> S.curseForgeMods(n)
        else -> S.modrinth(n)
    }
    return moves.groupBy { it.to }.entries.sortedBy { it.key.ordinal }.joinToString(" ") { (to, list) ->
        val local = list.count { it.from == SourceKind.LOCAL }
        val mods = list.filter { it.from != SourceKind.LOCAL }.groupBy { it.from }
        val modParts = mods.map { (from, l) -> modWord(l.size, from) }
        when {
            mods.isEmpty() -> if (local == 1) S.n1(to.displayName)
                else S.localLocal(local, to.displayName)
            local == 0 -> S.canAlso(modParts.joinToString(" and "), to.displayName, modParts.joinToString(" und "))
            else -> S.canCome(localWord(local), modParts.joinToString(" and "), to.displayName, modParts.joinToString(" und "))
        }
    }
}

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
internal fun PackMenu(pack: PackCardActions, icon: ImageVector = Icons.Settings) {
    var open by remember { mutableStateOf(false) }
    Box {
        CardTopButton(icon, S.packSettings, active = open) { open = true }
        DropdownMenu(open, { open = false }) {
            @Composable fun item(icon: ImageVector, label: String, color: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) =
                DropdownMenuItem(text = { Text(label, color = color) }, leadingIcon = { AppIcon(icon, color, 16.dp) }, onClick = { open = false; onClick() })
            item(Icons.FileDiff, S.nameDots, onClick = pack.onEditInfo)
            item(Icons.Package, S.changeIconDots, onClick = pack.onChangeIcon)
            pack.onRemoveIcon?.let { item(Icons.X, S.removeIcon, onClick = it) }
            item(Icons.FolderOpen, S.openFolder, onClick = pack.onOpenFolder)
            pack.onModpack?.let { act ->
                item(Icons.Layers, pack.modpack?.let { S.unlinkDots(it) } ?: S.linkDots, onClick = act)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            item(Icons.Minus, S.removeFromList, onClick = pack.onRemoveFromList)
            item(Icons.Trash2, S.deletePack, MaterialTheme.colorScheme.error, onClick = pack.onDelete)
        }
    }
}

/** One thing to look at: a title like a state ("Duplicated Mods Detected"), a line of detail, what to do. */
private data class Attention(
    val title: String, val detail: String, val action: String?, val onClick: () -> Unit,
    val error: Boolean, val fromLauncher: Boolean,
    /** Not a problem but an improvement (a better source): its own green banner. */
    val upgrade: Boolean = false,
    /** The slot whose page shows it; null: the slot's own content already says it (the problem list, for one). */
    val pillar: Pillar? = null,
)

private fun attention(s: PackFlowState, a: PackFlowActions, details: PackDetails): List<Attention> = buildList {
    val launcher = s.launcher?.displayName?.substringBefore(' ') ?: S.launcherLower
    if (s.duplicatesInGame > 0) add(Attention(
        S.modsInstalled,
        S.modsInstalledTwiceLauncher(s.duplicatesInGame, launcher),
        S.fix, a.onFixDuplicates, error = true, fromLauncher = true, pillar = Pillar.PLAY))
    s.loader?.takeIf { s.loaderUnmet.isNotEmpty() }?.let { l ->
        val names = s.loaderUnmet.map { it.name }.distinct()
        val target = l.fitting
        add(Attention(
            S.modsNeed(l.displayName),
            names.take(2).joinToString().let { who ->
                val more = if (names.size > 2) S.dependentsCount(names.size - 2) else ""
                if (names.size == 1) S.who(who, l.displayName, s.loaderUnmet[0].range)
                else S.whoMore(who, more, l.displayName)
            } + S.packHasGame(l.version),
            target?.let { S.useValue(it) }, { target?.let(a.onUpdateLoader) }, error = true, fromLauncher = false, pillar = Pillar.PROBLEMS))
    }
    if (s.errors > 0) add(Attention(
        S.problemsPack,
        S.problemsProbleme(s.errors) +
            (if (s.warnings > 0) S.warningsUnd(s.warnings) else "") +
            S.can,
        S.showZeigen, a.onOpenProblems, error = true, fromLauncher = false))
    if (s.instanceName != null) {
        val packMc = details.summary.mcVersions.firstOrNull()
        if (s.instanceMc != null && packMc != null && s.instanceMc != packMc) add(Attention(
            S.differentMinecraft,
            S.instanceUsesMinecraftPack(s.instanceMc, packMc, launcher),
            null, {}, error = false, fromLauncher = true, pillar = Pillar.PLAY))
        if (s.onlyInGame > 0) add(Attention(
            S.extra,
            if (s.onlyInGameAreMods) S.hasMods(s.onlyInGame, launcher)
            else S.hasFiles(s.onlyInGame, launcher),
            S.reviewAnsehen, a.onTakeIntoPack, error = false, fromLauncher = true, pillar = Pillar.PLAY))
    }
    if (s.errors == 0 && s.warnings > 0) add(Attention(
        S.warningsPack,
        S.thingsPack(s.warnings),
        S.showZeigen, a.onOpenProblems, error = false, fromLauncher = false))
    if (s.notSaved > 0) add(Attention(
        S.unsavedChanges,
        S.changesArentSaved(s.notSaved),
        S.saveVersion, a.onSave, error = false, fromLauncher = false, pillar = Pillar.SHARE))
    if (s.hasRemote && (s.incoming > 0 || s.notShared > 0)) add(Attention(
        if (s.incoming > 0) S.newVersions else S.notUploadedYet,
        listOfNotNull(
            s.incoming.takeIf { it > 0 }?.let { S.newVersionsGitHub(it) },
            s.notShared.takeIf { it > 0 }?.let { S.versionsUpload(it) },
        ).joinToString(" · ") + ".",
        S.sync, if (s.incoming > 0) a.onGetNew else a.onShare, error = false, fromLauncher = false, pillar = Pillar.SHARE))
    // mod updates aren't here: the list shows them at the top and the toolbar has their button
    if (s.sourceMoves.isNotEmpty()) add(Attention(
        S.betterSources,
        sourcesText(s.sourceMoves),
        S.reviewAnsehen, a.onLinkSources, error = false, fromLauncher = false, upgrade = true, pillar = Pillar.PROBLEMS))
}

/** Cards dismissed with ×, per pack and title, until the app restarts (errors can't be dismissed). */
private val dismissedAttention = androidx.compose.runtime.mutableStateListOf<String>()
private fun dismissKey(details: PackDetails, a: Attention) = details.summary.id.value + "|" + a.title

/** Whether [AttentionBanner] has anything to show for [pillar]. */
fun hasAttention(details: PackDetails, s: PackFlowState, a: PackFlowActions, pillar: Pillar): Boolean =
    attention(s, a, details).any { it.pillar == pillar && dismissKey(details, it) !in dismissedAttention }

/**
 * What needs attention on a slot's page (a better source, a loader that doesn't fit, mods installed
 * twice …), each as the same card every problem uses.
 */
@Composable
fun AttentionBanner(details: PackDetails, s: PackFlowState, a: PackFlowActions, modifier: Modifier = Modifier,
                    /** Only what belongs on this slot's page (null: everything). */
                    pillar: Pillar? = null) {
    val list = attention(s, a, details).filter { (pillar == null || it.pillar == pillar) && dismissKey(details, it) !in dismissedAttention }
    if (list.isEmpty()) return
    val launcher = s.launcher?.displayName?.substringBefore(' ')
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // errors first, an improvement on offer last
        list.sortedBy { if (it.error) 0 else if (it.upgrade) 2 else 1 }.forEach { item ->
            ProblemCard(item.title, item.detail, when { item.error -> ProblemTone.ERROR; item.upgrade -> ProblemTone.UPGRADE; else -> ProblemTone.WARNING },
                meta = if (item.fromLauncher && launcher != null) S.inLauncher(launcher) else null,
                actions = item.action?.let { label -> { BlockButton(variant = BlockVariant.Secondary, onClick = item.onClick) { Text(label) } } },
                // a warning or an offer can be put away; an error stays until it's fixed
                onDismiss = if (item.error) null else ({ dismissedAttention += dismissKey(details, item) }),
                dismissTooltip = S.dismissHide)
        }
    }
}
