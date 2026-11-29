package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
    val launcher: dev.visualpakku.core.instances.LauncherKind? = null,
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
    val linkable: Int = 0,
    /** The instance's own Minecraft version and loader, as the launcher has them. */
    val instanceMc: String? = null,
    val instanceLoader: String? = null,
    val instanceIcon: java.nio.file.Path? = null,
    /** Mods that are in the instance's mods folder more than once. */
    val duplicatesInGame: Int = 0,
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
    val onInstallElsewhere: () -> Unit = {},
    /** Starts the game in the launcher; null hides the button. */
    val onPlay: (() -> Unit)? = null,
    /** The instance's settings page; null hides the gear. */
    val onInstanceSettings: (() -> Unit)? = null,
    /** Pick which copy of a twice-installed mod stays. */
    val onFixDuplicates: () -> Unit = {},
)

private enum class Tone { NORMAL, WARN, ERROR }

/** One open item: what, how many, what to do about it. */
private data class StatusItem(val text: String, val action: String, val onClick: () -> Unit, val tone: Tone = Tone.NORMAL)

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
    if (s.linkable > 0) add(StatusItem(trn(s.linkable, "1 local file has a source", "${s.linkable} local files have a source", "1 lokale Datei hat eine Quelle", "${s.linkable} lokale Dateien haben eine Quelle"),
        tr("Link sources", "Quellen verknüpfen"), a.onLinkSources))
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

private fun extraText(n: Int, mods: Boolean) =
    if (mods) trn(n, "Has 1 mod that isn't in the pack", "Has $n mods that aren't in the pack",
        "Hat 1 Mod, der nicht im Pack ist", "Hat $n Mods, die nicht im Pack sind")
    else trn(n, "Has 1 file that isn't in the pack", "Has $n files that aren't in the pack",
        "Hat 1 Datei, die nicht im Pack ist", "Hat $n Dateien, die nicht im Pack sind")

// -- the header: pack card ──▶ instance card --

/** The pack card's own visible actions. */
class PackCardActions(
    val onSettings: () -> Unit,
    val onChangeIcon: () -> Unit,
    val onExportFile: () -> Unit,
    val onOpenFolder: () -> Unit,
)

/**
 * The top of a pack: left what Visual Pakku tracks, right how it looks in the launcher, the link
 * between them updates the instance.
 */
@Composable
fun LinkedHeader(details: PackDetails, s: PackFlowState, a: PackFlowActions, pack: PackCardActions) {
    // the two cards keep a readable width instead of stretching across wide windows
    // two cards of at most 560dp with a gap of 120–220dp for the cable, the group centered;
    // equal heights without intrinsics, so buttons can wrap onto a second line
    androidx.compose.ui.layout.SubcomposeLayout(Modifier.fillMaxWidth()) { c ->
        val maxCard = 540.dp.roundToPx()
        val gap = (c.maxWidth - maxCard * 2).coerceIn(150.dp.roundToPx(), 200.dp.roundToPx())
        val cardW = minOf(maxCard, (c.maxWidth - gap) / 2)
        val loose = androidx.compose.ui.unit.Constraints(minWidth = cardW, maxWidth = cardW)
        val h = maxOf(
            subcompose("m1") { PackSide(details, s, a, pack, Modifier) }.first().measure(loose).height,
            subcompose("m2") { InstanceSide(s, a, details, Modifier) }.first().measure(loose).height,
        )
        val fixed = androidx.compose.ui.unit.Constraints.fixed(cardW, h)
        val left = subcompose("left") { PackSide(details, s, a, pack, Modifier.fillMaxSize()) }.first().measure(fixed)
        val right = subcompose("right") { InstanceSide(s, a, details, Modifier.fillMaxSize()) }.first().measure(fixed)
        // the cards sit at the left and right edge; the bridge fills the space between them
        val between = c.maxWidth - cardW * 2
        val link = subcompose("link") { LinkConnector(s, a) }.first().measure(androidx.compose.ui.unit.Constraints.fixed(between, h))
        layout(c.maxWidth, h) {
            left.place(0, 0); link.place(cardW, 0); right.place(c.maxWidth - cardW, 0)
        }
    }
}

/** "■ GDLAUNCHER ……… ⚙": what the card is about, its settings as an icon top right. */
@Composable
private fun CardTop(text: String, lead: @Composable () -> Unit, settingsTip: String, onSettings: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().height(24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        lead()
        Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.muted, letterSpacing = 1.sp,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
        onSettings?.let { Box(Modifier.offset(x = 6.dp)) { IconAction(Icons.Settings, settingsTip, onClick = it) } }
    }
}

private val CardPadding = PaddingValues(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 10.dp)

/**
 * A side of the link: body on top (what it is, how it stands), a hairline, then its actions in a
 * footer, left-aligned, so both cards read the same way.
 */
@Composable
private fun Card(modifier: Modifier, footer: @Composable () -> Unit, body: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.clip(MaterialTheme.shapes.large).background(AppTheme.extra.card)
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large),
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = body)
        // when the other card is taller, the extra space goes above the footer
        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f, fill = false).heightIn(min = 0.dp).fillMaxHeight())
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
        Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp)) { footer() }
    }
}

/** Picture, name and facts in one compact row. */
@Composable
private fun Identity(picture: @Composable () -> Unit, name: String, version: String?, facts: String, factsColor: Color = AppTheme.extra.muted) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        picture()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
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
                    else Box(Modifier.size(6.dp).clip(CircleShape).background(if (p.tone == Tone.NORMAL) extra.pending else toneColor(p.tone)))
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
    Card(modifier, footer = {
        CardButtons {
            QuietButton(Icons.Upload, tr("Export file", "Exportieren"), pack.onExportFile)
            QuietButton(Icons.FolderOpen, tr("Open folder", "Ordner öffnen"), pack.onOpenFolder)
        }
    }) {
        CardTop("Visual Pakku", lead = { AppLogoIcon(14.dp) }, tr("Pack settings", "Pack-Einstellungen"), pack.onSettings)
        Identity(
            picture = {
                WithTooltip(tr("Change icon", "Icon ändern")) {
                    Box(Modifier.hoverScale(1.05f).clip(RoundedCornerShape(8.dp)).clickable(onClick = pack.onChangeIcon)) { PackAvatar(sum.id.path, sum.name, size = 40.dp, corner = 8.dp) }
                }
            },
            name = sum.name, version = sum.version.takeIf { it.isNotBlank() }?.let { "v$it" },
            facts = (sum.mcVersions.map { "Minecraft $it" } + sum.loaders.map { "${it.displayName} ${it.version}".trim() }).joinToString("  ·  "),
        )
        val mods = details.projects.count { it.kind == dev.visualpakku.core.model.ProjectKind.MOD }
        // the card says what the pack is; what needs attention is in the banner below
        StateRow(listOf(Part(
            trn(mods, "1 mod", "$mods mods", "1 Mod", "$mods Mods") +
                (details.projects.size - mods).takeIf { it > 0 }?.let { tr(" · $it resources", " · $it Ressourcen") }.orEmpty() + " · " + when {
                !s.tracked -> tr("no saved versions yet", "noch keine gesicherten Versionen")
                s.hasRemote -> tr("online on GitHub", "online auf GitHub")
                else -> tr("saved on this computer", "auf diesem Computer gesichert")
            },
            ok = items.isEmpty())))
    }
}

/**
 * The bridge between the cards: one big button that brings the pack's changes into the instance,
 * on a line joining both sides. Its label says how they stand ("Sync 7", "In sync"); not linked,
 * it links an instance.
 */
@Composable
private fun LinkConnector(s: PackFlowState, a: PackFlowActions) {
    val extra = AppTheme.extra
    val linked = s.instanceName != null
    val needs = s.notInGame
    val behind = (needs ?: 0) > 0
    val lineColor = when { !linked -> extra.subtle; behind -> extra.pending; else -> MaterialTheme.colorScheme.primary }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // the line joining both cards, behind the button
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val y = size.height / 2 - 12.dp.toPx()
            val h = 2.dp.toPx()
            if (linked) drawRect(lineColor.copy(alpha = 0.55f), androidx.compose.ui.geometry.Offset(0f, y - h / 2), androidx.compose.ui.geometry.Size(size.width, h))
            else {
                var x = 0f
                val dash = 6.dp.toPx()
                while (x < size.width) { drawRect(lineColor.copy(alpha = 0.6f), androidx.compose.ui.geometry.Offset(x, y - h / 2), androidx.compose.ui.geometry.Size(dash, h)); x += dash * 2 }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val (tip, onClick) = when {
                !linked -> tr("Link a launcher instance", "Launcher-Instanz verknüpfen") to a.onLinkInstance
                behind -> tr("Bring the pack's changes into the instance", "Die Änderungen des Packs in die Instanz bringen") to a.onExport
                else -> tr("Compare the instance with the pack", "Instanz mit dem Pack vergleichen") to a.onCheckInstance
            }
            WithTooltip(tip) {
                BlockButton(onClick = onClick, modifier = Modifier.size(64.dp), horizontalPadding = 0.dp,
                    variant = if (behind) BlockVariant.Primary else BlockVariant.Secondary) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        AppIcon(
                            when { !linked -> Icons.Link2; needs == null || behind -> Icons.RefreshCw; else -> Icons.Check },
                            if (!behind && linked && needs != null) MaterialTheme.colorScheme.primary else androidx.compose.material3.LocalContentColor.current, 26.dp,
                        )
                    }
                }
            }
            Text(
                when {
                    !linked -> tr("Link", "Verknüpfen")
                    needs == null -> tr("Comparing …", "Vergleiche …")
                    behind -> tr("Sync $needs", "Sync $needs")
                    else -> tr("In sync", "Synchron")
                },
                style = dev.visualpakku.desktop.theme.PixelLabel, color = if (behind) extra.pending else extra.muted,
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
            CardTop(tr("Launcher", "Launcher"), lead = { AppIcon(Icons.Monitor, extra.muted, 14.dp) }, "", null)
            Text(tr("Not linked to a launcher instance", "Mit keiner Launcher-Instanz verknüpft"), style = MaterialTheme.typography.titleMedium)
            Text(tr("Link the instance you play this pack in. Visual Pakku then shows what it's missing and keeps it up to date.",
                "Verknüpfe die Instanz, in der du das Pack spielst. Visual Pakku zeigt dann, was ihr fehlt, und hält sie aktuell."),
                style = MaterialTheme.typography.bodySmall, color = extra.muted)
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BlockButton(variant = BlockVariant.Secondary, onClick = a.onLinkInstance) { IconLabel(Icons.Link2, tr("Link instance…", "Instanz verknüpfen…")) }
                BlockButton(variant = BlockVariant.Secondary, onClick = a.onInstallElsewhere) { IconLabel(Icons.Download, tr("Install in a launcher…", "In einem Launcher installieren…")) }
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
            tr("Instance settings", "Instanz-Einstellungen"), a.onInstanceSettings)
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
                val open = needs == null || needs > 0 || s.onlyInGame > 0 || s.duplicatesInGame > 0
                StateRow(listOf(when {
                    needs == null -> Part(tr("Comparing with the pack …", "Vergleiche mit dem Pack …"))
                    open -> Part(tr("Differs from the pack, see below", "Weicht vom Pack ab, siehe unten"))
                    else -> Part(tr("Matches the pack", "Entspricht dem Pack"), ok = true)
                }))
            }
            a.onPlay?.let { play ->
                BlockButton(onClick = play, modifier = Modifier.height(52.dp).widthIn(min = 132.dp), horizontalPadding = 20.dp,
                    variant = if ((needs ?: 0) > 0) BlockVariant.Secondary else BlockVariant.Primary) {
                    AppIcon(Icons.Play, size = 18.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(tr("Play", "Spielen"), style = dev.visualpakku.desktop.theme.PixelLabel.copy(fontSize = 17.sp))
                }
            }
        }
    }
}

/** A card's buttons; they wrap onto a second line in narrow windows. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun CardButtons(alignEnd: Boolean = false, content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(),
        horizontalArrangement = if (alignEnd) Arrangement.spacedBy(6.dp, Alignment.End) else Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

/** A written-out secondary action: a block button with its border, like the others. */
@Composable
private fun QuietButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    BlockButton(variant = BlockVariant.Secondary, onClick = onClick) { IconLabel(icon, label) }
}

/** A dashed rounded outline: the empty slot for an instance. */
private fun Modifier.drawBehindDashed(color: Color) = this.drawBehind {
    val r = 12.dp.toPx()
    drawRoundRect(color, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
        style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))))
}

// -- what needs attention, below the cards --

/** One thing to do, from either side. */
private data class Attention(val side: String, val text: String, val action: String?, val onClick: () -> Unit, val tone: Tone)

private fun attention(s: PackFlowState, a: PackFlowActions, details: PackDetails): List<Attention> = buildList {
    val pack = tr("Pack", "Pack")
    val launcher = s.launcher?.displayName?.substringBefore(' ') ?: tr("Launcher", "Launcher")
    // errors first, from both sides
    if (s.duplicatesInGame > 0) add(Attention(launcher, trn(s.duplicatesInGame, "1 mod is installed twice", "${s.duplicatesInGame} mods are installed twice",
        "1 Mod ist doppelt installiert", "${s.duplicatesInGame} Mods sind doppelt installiert"), tr("Fix duplicates", "Duplikate beheben"), a.onFixDuplicates, Tone.ERROR))
    packItems(s, a).filter { it.tone == Tone.ERROR }.forEach { add(Attention(pack, it.text, it.action, it.onClick, it.tone)) }
    if (s.instanceName != null) {
        val packMc = details.summary.mcVersions.firstOrNull()
        if (s.instanceMc != null && packMc != null && s.instanceMc != packMc) add(Attention(launcher,
            tr("The instance uses Minecraft ${s.instanceMc}, the pack $packMc", "Die Instanz nutzt Minecraft ${s.instanceMc}, das Pack $packMc"), null, {}, Tone.WARN))
        s.notInGame?.takeIf { it > 0 }?.let { n -> add(Attention(launcher, needsText(n), tr("Update instance", "Instanz aktualisieren"), a.onExport, Tone.NORMAL)) }
        if (s.onlyInGame > 0) add(Attention(launcher, extraText(s.onlyInGame, s.onlyInGameAreMods), tr("Review", "Ansehen"), a.onTakeIntoPack, Tone.WARN))
    }
    packItems(s, a).filter { it.tone != Tone.ERROR }.forEach { add(Attention(pack, it.text, it.action, it.onClick, it.tone)) }
}

/**
 * Everything that needs attention, from the pack and from the launcher, in one place between the
 * cards and the list: each with where it is and what to do. Nothing open: nothing shown.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun AttentionBanner(details: PackDetails, s: PackFlowState, a: PackFlowActions, modifier: Modifier = Modifier) {
    val list = attention(s, a, details)
    if (list.isEmpty()) return
    val extra = AppTheme.extra
    val worst = list.minOf { it.tone.ordinal.let { o -> 2 - o } }.let { Tone.entries[2 - it] }
    val accent = when (worst) { Tone.ERROR -> MaterialTheme.colorScheme.error; Tone.WARN -> extra.warning; Tone.NORMAL -> extra.pending }
    Column(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(accent.copy(alpha = 0.07f))
            .border(1.dp, accent.copy(alpha = 0.35f), MaterialTheme.shapes.large).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        var all by remember { mutableStateOf(false) }
        val shown = if (all || list.size <= 4) list else list.take(3)
        shown.forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.width(14.dp), contentAlignment = Alignment.Center) {
                    when (item.tone) {
                        Tone.ERROR -> AppIcon(Icons.TriangleAlert, MaterialTheme.colorScheme.error, 14.dp)
                        Tone.WARN -> AppIcon(Icons.TriangleAlert, extra.warning, 14.dp)
                        Tone.NORMAL -> Box(Modifier.size(6.dp).clip(CircleShape).background(extra.pending))
                    }
                }
                Text(item.side.uppercase(), style = MaterialTheme.typography.labelSmall, color = extra.subtle, letterSpacing = 1.sp,
                    modifier = Modifier.width(92.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(item.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = toneColor(item.tone), maxLines = 1, overflow = TextOverflow.Ellipsis)
                // one width for all, so the buttons form a clean column
                Box(Modifier.width(184.dp)) {
                    item.action?.let { BlockButton(variant = BlockVariant.Secondary, onClick = item.onClick, modifier = Modifier.fillMaxWidth()) { Text(it, maxLines = 1) } }
                }
            }
        }
        if (list.size > 4) Row(
            Modifier.clip(MaterialTheme.shapes.small).clickable { all = !all }.padding(start = 24.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(if (all) tr("Show less", "Weniger zeigen") else tr("+${list.size - 3} more", "+${list.size - 3} weitere"),
                style = MaterialTheme.typography.bodySmall, color = extra.muted)
            AppIcon(if (all) Icons.ChevronDown else Icons.ChevronRight, extra.muted, 12.dp)
        }
    }
}
