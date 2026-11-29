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
)

private enum class Tone { NORMAL, WARN, ERROR }

/** One open item: what, how many, what to do about it. */
private data class StatusItem(val text: String, val action: String, val onClick: () -> Unit, val tone: Tone = Tone.NORMAL)

/** The pack's open items in priority order: the first one is "the next thing to do". */
private fun packItems(s: PackFlowState, a: PackFlowActions): List<StatusItem> = buildList {
    if (s.errors > 0) add(StatusItem(trn(s.errors, "1 problem", "${s.errors} problems", "1 Problem", "${s.errors} Probleme"), tr("Show problems", "Probleme zeigen"), a.onOpenProblems, Tone.ERROR))
    if (s.planned > 0) add(StatusItem(
        trn(s.planned, "1 planned change", "${s.planned} planned changes", "1 geplante Änderung", "${s.planned} geplante Änderungen") +
            (if (s.plannedProblems > 0) tr(" · would cause ${s.plannedProblems} problem(s)", " · würde ${s.plannedProblems} Problem(e) verursachen") else ""),
        tr("Review changes", "Änderungen prüfen"), a.onReviewPlanned, if (s.plannedProblems > 0) Tone.WARN else Tone.NORMAL))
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
    if (s.warnings > 0) add(StatusItem(trn(s.warnings, "1 warning", "${s.warnings} warnings", "1 Warnung", "${s.warnings} Warnungen"), tr("Show", "Zeigen"), a.onOpenProblems, Tone.WARN))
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

/**
 * The top of a pack: left what Visual Pakku tracks, right how it looks in the launcher, the arrow
 * between them updates the instance. [packButtons] is the pack's "Add mods" control, [packMenu] its ⋯.
 */
@Composable
fun LinkedHeader(
    details: PackDetails, s: PackFlowState, a: PackFlowActions,
    onPackSettings: () -> Unit, onChangeIcon: () -> Unit,
    packButtons: @Composable RowScope.() -> Unit, packMenu: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        PackSide(details, s, a, onPackSettings, onChangeIcon, packButtons, packMenu, Modifier.weight(1f).fillMaxHeight())
        LinkArrow(s, a)
        InstanceSide(s, a, details, Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun SideLabel(text: String, lead: @Composable () -> Unit, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        lead()
        Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.muted, letterSpacing = 1.sp,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
        trailing()
    }
}

private val CardPadding = PaddingValues(start = 16.dp, end = 10.dp, top = 6.dp, bottom = 14.dp)

@Composable
private fun Card(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.clip(MaterialTheme.shapes.large).background(AppTheme.extra.card)
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
            .padding(CardPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content,
    )
}

/** One state line: "✓ Matches the pack", "Needs 7 changes from the pack", … */
@Composable
private fun StateLine(text: String, tone: Tone = Tone.NORMAL, ok: Boolean = false, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.clip(MaterialTheme.shapes.extraSmall).then(if (onClick != null) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick) else Modifier),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.width(14.dp), contentAlignment = Alignment.Center) {
            if (ok) AppIcon(Icons.Check, MaterialTheme.colorScheme.primary, 14.dp)
            else Box(Modifier.size(6.dp).clip(CircleShape).background(if (tone == Tone.NORMAL) AppTheme.extra.pending else toneColor(tone)))
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = if (ok) AppTheme.extra.muted else toneColor(tone), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PackSide(
    details: PackDetails, s: PackFlowState, a: PackFlowActions, onPackSettings: () -> Unit, onChangeIcon: () -> Unit,
    packButtons: @Composable RowScope.() -> Unit, packMenu: @Composable () -> Unit, modifier: Modifier,
) {
    val sum = details.summary
    val extra = AppTheme.extra
    val items = packItems(s, a)
    Card(modifier) {
        SideLabel("Visual Pakku", lead = { AppLogoIcon(14.dp) }) {
            IconAction(Icons.Settings, tr("Pack settings", "Pack-Einstellungen"), onClick = onPackSettings)
            packMenu()
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WithTooltip(tr("Change icon", "Icon ändern")) {
                Box(Modifier.hoverScale(1.05f).clip(RoundedCornerShape(10.dp)).clickable(onClick = onChangeIcon)) { PackAvatar(sum.id.path, sum.name, size = 44.dp, corner = 10.dp) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(sum.name, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (sum.version.isNotBlank()) Text("v${sum.version}", color = extra.muted, style = MaterialTheme.typography.bodyMedium)
                }
                Text((sum.mcVersions.map { "Minecraft $it" } + sum.loaders.map { "${it.displayName} ${it.version}".trim() })
                    .joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val mods = details.projects.count { it.kind == dev.visualpakku.core.model.ProjectKind.MOD }
            val counts = trn(mods, "1 mod", "$mods mods", "1 Mod", "$mods Mods") +
                (details.projects.size - mods).takeIf { it > 0 }?.let { tr(" · $it resources", " · $it Ressourcen") }.orEmpty()
            when {
                items.isNotEmpty() -> items.take(3).forEach { StateLine(it.text, it.tone, onClick = it.onClick) }
                !s.tracked -> StateLine(tr("$counts · no saved versions yet", "$counts · noch keine gesicherten Versionen"), onClick = a.onSetUpOnline)
                else -> StateLine("$counts · " + if (s.hasRemote) tr("saved and online", "gesichert und online") else tr("all saved", "alles gesichert"), ok = true)
            }
            if (items.size > 3) Text(tr("+${items.size - 3} more", "+${items.size - 3} weitere"), style = MaterialTheme.typography.bodySmall, color = extra.subtle, modifier = Modifier.padding(start = 22.dp))
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            packButtons()
            items.firstOrNull()?.let { next -> BlockButton(variant = BlockVariant.Secondary, onClick = next.onClick) { Text(next.action) } }
        }
    }
}

/** The link between the two sides: an arrow, which updates the instance when it's behind. */
@Composable
private fun LinkArrow(s: PackFlowState, a: PackFlowActions) {
    val extra = AppTheme.extra
    val linked = s.instanceName != null
    val behind = (s.notInGame ?: 0) > 0
    Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val color = when { !linked -> extra.subtle; behind -> extra.pending; else -> MaterialTheme.colorScheme.primary }
        val tip = when {
            !linked -> tr("Not linked to a launcher instance", "Mit keiner Launcher-Instanz verknüpft")
            behind -> tr("Update instance", "Instanz aktualisieren")
            s.notInGame == null -> tr("Comparing …", "Vergleiche …")
            else -> tr("The instance matches the pack", "Die Instanz entspricht dem Pack")
        }
        WithTooltip(tip) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(if (behind) extra.pending.copy(alpha = 0.16f) else Color.Transparent)
                    .border(1.dp, color.copy(alpha = if (linked) 0.7f else 0.4f), CircleShape)
                    .then(if (behind) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(onClick = a.onExport) else Modifier),
                contentAlignment = Alignment.Center,
            ) { AppIcon(if (linked) Icons.ArrowRight else Icons.Link2, color, 18.dp) }
        }
        if (behind) Text("${s.notInGame}", style = MaterialTheme.typography.labelSmall, color = extra.pending, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun InstanceSide(s: PackFlowState, a: PackFlowActions, details: PackDetails, modifier: Modifier) {
    val extra = AppTheme.extra
    if (s.instanceName == null) {
        // not linked: an empty slot that says what goes here
        val outline = MaterialTheme.colorScheme.outline
        Column(
            modifier.drawBehindDashed(outline).padding(CardPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SideLabel(tr("Launcher", "Launcher"), lead = { AppIcon(Icons.Monitor, extra.muted, 14.dp) })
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
    var menu by remember { mutableStateOf(false) }
    Card(modifier) {
        SideLabel(launcher?.displayName ?: tr("Launcher", "Launcher"),
            lead = { Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(launcher?.let { launcherColor(it) } ?: extra.muted)) }) {
            a.onInstanceSettings?.let { IconAction(Icons.Settings, tr("Instance settings", "Instanz-Einstellungen"), onClick = it) }
            Box {
                IconAction(Icons.Ellipsis, tr("More", "Mehr"), onClick = { menu = true })
                DropdownMenu(menu, { menu = false }) {
                    @Composable fun item(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) =
                        DropdownMenuItem(text = { Text(label) }, leadingIcon = { AppIcon(icon, size = 16.dp) }, onClick = { menu = false; onClick() })
                    item(Icons.Download, tr("Update instance", "Instanz aktualisieren"), a.onExport)
                    item(Icons.ListChecks, tr("Compare with the pack…", "Mit dem Pack vergleichen…"), a.onCheckInstance)
                    item(Icons.FolderOpen, tr("Open instance folder", "Instanz-Ordner öffnen"), a.onOpenInstanceFolder)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    item(Icons.Link2, tr("Link another instance…", "Andere Instanz verknüpfen…"), a.onLinkInstance)
                    item(Icons.Monitor, tr("Install in another launcher…", "In einem anderen Launcher installieren…"), a.onInstallElsewhere)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LocalImageIcon(s.instanceIcon, s.instanceName, 44.dp, 10.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(s.instanceName, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val facts = listOfNotNull(s.instanceMc?.let { "Minecraft $it" }, s.instanceLoader).joinToString("  ·  ")
                val packMc = details.summary.mcVersions.firstOrNull()
                val mismatch = s.instanceMc != null && packMc != null && s.instanceMc != packMc
                Text(if (mismatch) tr("$facts · the pack is for $packMc", "$facts · das Pack ist für $packMc") else facts.ifEmpty { tr("Linked instance", "Verknüpfte Instanz") },
                    style = MaterialTheme.typography.bodySmall, color = if (mismatch) extra.warning else extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val needs = s.notInGame
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            when {
                needs == null -> StateLine(tr("Comparing with the pack …", "Vergleiche mit dem Pack …"))
                needs > 0 -> StateLine(needsText(needs), onClick = a.onExport)
            }
            if (s.onlyInGame > 0) StateLine(extraText(s.onlyInGame, s.onlyInGameAreMods), Tone.WARN, onClick = a.onTakeIntoPack)
            if (needs == 0 && s.onlyInGame == 0) StateLine(tr("Matches the pack", "Entspricht dem Pack"), ok = true)
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            a.onPlay?.let { play ->
                BlockButton(variant = if ((needs ?: 0) > 0) BlockVariant.Secondary else BlockVariant.Primary, onClick = play) { IconLabel(Icons.Play, tr("Play", "Spielen")) }
            }
            if ((needs ?: 0) > 0) BlockButton(variant = BlockVariant.Secondary, onClick = a.onExport) { IconLabel(Icons.Download, tr("Update instance", "Instanz aktualisieren")) }
            if (s.onlyInGame > 0) BlockButton(variant = BlockVariant.Secondary, onClick = a.onTakeIntoPack) { Text(tr("Review extra mods", "Zusätzliche Mods ansehen")) }
        }
    }
}

/** A dashed rounded outline: the empty slot for an instance. */
private fun Modifier.drawBehindDashed(color: Color) = this.drawBehind {
    val r = 12.dp.toPx()
    drawRoundRect(color, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
        style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))))
}
