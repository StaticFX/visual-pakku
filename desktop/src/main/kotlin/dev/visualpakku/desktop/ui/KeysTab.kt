package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.config.PackKeybinds
import dev.visualpakku.core.config.Settings
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.keybinds.KeybindSync
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

/** Another pack to import keybinds from. */
data class KeySourcePack(val id: String, val name: String)

/** The keybinds this pack ships to every player (YOSBR / Default Options files in the pack). */
class PackDefaultKeys(
    /** What the pack ships now (after the planned changes); empty: nothing yet. */
    val binds: Map<String, String>,
    /** The mod that makes the game use them without overwriting players' own settings, if the pack lacks it. */
    val missingMod: String?,
    /** Where they go ("config/yosbr/options.txt"). */
    val where: String,
    /** The mod that applies them ("YOSBR"). */
    val mod: String,
)

/** The pack's Keybinds tab: its data and what it can do; wired in Main. */
class PackKeysUi(
    val packId: String,
    val packName: String,
    val settings: Settings,
    /** Changes the settings (read fresh, one change after another). */
    val update: ((Settings) -> Settings) -> Unit,
    val instance: GameInstance?,
    /** The keybinds in the game config (options.txt) now; null: none to read. */
    val instanceBinds: Map<String, String>?,
    /** What writing the pack's keybinds would change in the game config now (null: no instance). */
    val preview: KeybindSync.Report?,
    val onApply: () -> Unit,
    /** The other packs, to import their keybinds. */
    val otherPacks: List<KeySourcePack>,
    /** Another pack's current keybinds (its game config with what was set for it on top). */
    val keysOf: suspend (packId: String) -> Map<String, String>,
    val onOpenMyKeybinds: () -> Unit,
    val busy: Boolean,
    val packDefaults: PackDefaultKeys,
    /** Plans the pack's shipped keybinds as exactly these (a planned change of the pack). */
    val onSaveToPack: (Map<String, String>) -> Unit,
    /** Looks for the mod the shipped keybinds need. */
    val onFindMod: (String) -> Unit,
    /** A short message after an import or export (a toast). */
    val notify: (String) -> Unit = {},
)

/** The pack's current keybinds: the game config, with what was set in Visual Pakku on top. */
fun currentKeybinds(settings: Settings, packId: String, instanceBinds: Map<String, String>?): Map<String, String> =
    instanceBinds.orEmpty() + settings.keybindsFor(packId)

/** What the current keybinds are compared with, imported from and exported to. */
private sealed interface Partner {
    data object Mine : Partner
    data object Pack : Partner
    data class Other(val pack: KeySourcePack) : Partner
}

/** A copy waiting for the user: some keybinds on the receiving side are set differently. */
private class PendingCopy(
    val title: String,
    /** Where it goes ("options.txt · Willy Brandtmeister"). */
    val target: String,
    /** The confirm button ("Import", "Export", "Save"). */
    val verb: String,
    /** action -> (what it is there now, what it becomes); null: not set there yet. */
    val changes: List<Triple<String, String?, String>>,
    val apply: (replace: Boolean) -> Unit,
) {
    val overwrites: Int get() = changes.count { it.second != null }
    val adds: Int get() = changes.count { it.second == null }
}

/**
 * A pack's keybinds: always what's in its game config now ("Current keybinds", only on this computer).
 * Next to them a partner to compare with and copy from or to: the Global keybinds, the defaults the pack ships
 * to every player, or another pack. Nothing moves unless asked.
 */
@Composable
fun PackKeysTab(k: PackKeysUi) {
    val extra = AppTheme.extra
    var pending by remember { mutableStateOf<PendingCopy?>(null) }
    var partner by remember(k.packId) { mutableStateOf<Partner>(Partner.Mine) }
    val current = currentKeybinds(k.settings, k.packId, k.instanceBinds)
    val other by produceState<Map<String, String>?>(null, partner) {
        value = (partner as? Partner.Other)?.let { k.keysOf(it.pack.id) }
    }
    val theirs: Map<String, String> = when (val p = partner) {
        Partner.Mine -> k.settings.myKeybinds
        Partner.Pack -> k.packDefaults.binds
        is Partner.Other -> other.orEmpty()
    }
    val partnerName = when (val p = partner) {
        Partner.Mine -> S.global
        Partner.Pack -> S.packDefaults
        is Partner.Other -> p.pack.name
    }
    fun editPack(f: (PackKeybinds) -> PackKeybinds) = k.update { st ->
        st.copy(packKeybinds = st.packKeybinds + (k.packId to f(st.packKeybinds[k.packId] ?: PackKeybinds())))
    }
    /** Copies [from] into [into] (replace: everything; else only what [into] lacks); asks first when that changes something. */
    /**
     * Copies [from] into [into] (replace: everything; else only what [into] lacks); asks first when that
     * overwrites something. [done] says how many keybinds it changed.
     */
    fun copy(title: String, target: String, verb: String, from: Map<String, String>, into: Map<String, String>, done: (Int) -> String,
             write: (Map<String, String>) -> Unit) {
        val apply = { replace: Boolean ->
            val merged = if (replace) into + from else from + into
            write(merged)
            k.notify(done(merged.count { (a, v) -> into[a] != v }))
        }
        // always shown first: an accidental click must not overwrite anything
        val changes = from.filter { (a, v) -> into[a] != v }.map { (a, v) -> Triple(a, into[a], v) }
            .sortedWith(compareBy({ it.second == null }, { fullActionName(it.first).lowercase() }))
        if (changes.isNotEmpty()) pending = PendingCopy(title, target, verb, changes, apply)
    }
    // what each direction would change; nothing to do: the button says so and is off
    val toImport = theirs.count { (a, v) -> current[a] != v }
    val toExport = current.count { (a, v) -> theirs[a] != v }
    val importIt = {
        copy(S.importFrom(partnerName), k.instance?.let { "Current keybinds · options.txt · ${it.name}" } ?: "Current keybinds",
            S.import, theirs, current,
            { n -> S.imported(n, partnerName) }) { merged ->
            editPack { p -> p.copy(own = p.own + merged.filter { (a, v) -> current[a] != v }) }
        }
    }
    val exportIt: (() -> Unit)? = when (partner) {
        Partner.Mine -> ({ copy(S.exportGlobal, S.globalKeybinds,
            S.export, current, k.settings.myKeybinds,
            { n -> S.exportedKeybinds(n) }) { merged -> k.update { it.copy(myKeybinds = merged) } } })
        Partner.Pack -> ({ copy(S.saveAsPack, "${k.packDefaults.mod} · ${k.packDefaults.where}",
            S.save, current, k.packDefaults.binds,
            { n -> S.packDefaultsPlanned(n) }) { merged -> k.onSaveToPack(merged) } })
        is Partner.Other -> null
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 16.dp, bottom = 24.dp)) {
        Column(Modifier.centered(1180.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.fillMaxWidth().panel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    PartnerPicker(k, partner, theirs.size, Modifier.weight(1f)) { partner = it }
                    Column(Modifier.width(260.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BlockButton(variant = BlockVariant.Secondary, onClick = importIt, enabled = toImport > 0, modifier = Modifier.fillMaxWidth()) {
                            Text(if (toImport > 0) S.importToImport(toImport) else S.importIdentical, Modifier.weight(1f), maxLines = 1)
                            AppIcon(Icons.ArrowRight, size = 16.dp)
                        }
                        if (exportIt != null) BlockButton(variant = BlockVariant.Secondary, onClick = exportIt, enabled = toExport > 0, modifier = Modifier.fillMaxWidth()) {
                            AppIcon(Icons.ArrowLeft, size = 16.dp)
                            Text(when {
                                toExport == 0 -> if (partner == Partner.Pack) S.saveIdentical else S.exportIdentical
                                partner == Partner.Pack -> S.saveAsDefaults(toExport)
                                else -> S.exportToExport(toExport)
                            }, Modifier.weight(1f).padding(start = 8.dp), maxLines = 1)
                        }
                    }
                    FlowNode(Icons.Keyboard, MaterialTheme.colorScheme.primary, S.currentKeybinds,
                        k.instance?.let { "options.txt · ${it.name}" } ?: S.noInstance,
                        Modifier.weight(1f), highlighted = true) {
                        Text("${current.size}", style = MaterialTheme.typography.titleMedium, color = extra.muted)
                    }
                }
                // how the two sides compare
                val differ = current.count { (a, v) -> theirs[a] != null && theirs[a] != v }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        partner is Partner.Other && other == null -> Text(S.reading, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                        theirs.isEmpty() -> Text(when (partner) {
                            Partner.Pack -> S.noPackDefaults
                            else -> S.empty
                        }, style = MaterialTheme.typography.bodySmall, color = extra.muted)
                        differ == 0 -> { AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 14.dp)
                            Text(S.identicalPartnerName(partnerName), style = MaterialTheme.typography.bodySmall, color = extra.muted) }
                        else -> { Box(Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(PackOnlyColor))
                            Text(S.differ(differ, partnerName),
                                style = MaterialTheme.typography.bodySmall, color = PackOnlyColor) }
                    }
                }
                if (partner == Partner.Pack) k.packDefaults.missingMod?.let { mod ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AppIcon(Icons.TriangleAlert, extra.warning, 14.dp)
                        Text(S.requiresWithout(mod),
                            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = extra.warning)
                        TextLink(S.addModDots(mod), { k.onFindMod(mod) }, Icons.Plus)
                    }
                }
            }
            KeyboardEditor(
                current.map { (a, v) -> BoundAction(a, v, KeySource.GAME) },
                legendEnd = { KeysStatus(k) },
                onSet = { a, v -> editPack { it.copy(own = it.own + (a to v)) } },
                resetLabel = { null },
                onReset = {},
                compare = theirs.takeIf { it.isNotEmpty() }?.let { KeyCompare(partnerName, it) },
            )
        }
    }
    pending?.let { p ->
        Modal({ pending = null }, width = 600.dp) {
            DialogTitle(p.title, "→ ${p.target}")
            Text(listOfNotNull(
                p.overwrites.takeIf { it > 0 }?.let { S.overwritten(it) },
                p.adds.takeIf { it > 0 }?.let { S.addedHinzugefuegt(it) },
            ).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = extra.muted)
            // exactly what changes: action, before → after
            Column(Modifier.fillMaxWidth().heightIn(max = 300.dp).clip(MaterialTheme.shapes.medium).background(extra.slot)
                .verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
                p.changes.forEach { (a, before, after) ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(fullActionName(a), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        Text(before?.let(::keyValueLabel) ?: "—", style = MaterialTheme.typography.bodySmall,
                            color = if (before != null) extra.warning else extra.subtle)
                        AppIcon(Icons.ArrowRight, extra.subtle, 12.dp)
                        Text(keyValueLabel(after), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            DialogActions {
                BlockButton(variant = BlockVariant.Secondary, onClick = { pending = null }) { Text(S.cancel) }
                if (p.overwrites > 0 && p.adds > 0) BlockButton(variant = BlockVariant.Secondary, onClick = { p.apply(false); pending = null }) {
                    Text(S.onlyAdd(p.adds))
                }
                BlockButton(onClick = { p.apply(true); pending = null }) {
                    Text(p.verb + " " + S.keybinds3(p.changes.size))
                }
            }
        }
    }
}

/** The left side of the flow: which keybinds to compare with, as a big card with a menu. */
@Composable
private fun PartnerPicker(k: PackKeysUi, partner: Partner, count: Int, modifier: Modifier, onPick: (Partner) -> Unit) {
    val extra = AppTheme.extra
    var open by remember { mutableStateOf(false) }
    val (icon, title, sub) = when (partner) {
        Partner.Mine -> Triple(Icons.Globe, S.globalKeybinds, S.managed)
        Partner.Pack -> Triple(Icons.Package, S.packDefaults, "${k.packDefaults.mod} · ${k.packDefaults.where}")
        is Partner.Other -> Triple(Icons.Layers, partner.pack.name, S.currentKeybinds)
    }
    Box(modifier) {
        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.slot)
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), MaterialTheme.shapes.large)
            .pointerHoverIcon(PointerIcon.Hand).clickable { open = true }.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).clip(MaterialTheme.shapes.medium).background(PackOnlyColor.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                AppIcon(icon, PackOnlyColor, 22.dp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text("$count", style = MaterialTheme.typography.titleMedium, color = extra.muted)
            AppIcon(Icons.ChevronDown, extra.muted, 16.dp)
        }
        DropdownMenu(open, { open = false }, modifier = Modifier.width(360.dp).heightIn(max = 460.dp)) {
            @Composable fun item(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) = DropdownMenuItem(
                text = { Column { Text(title); Text(sub, style = MaterialTheme.typography.bodySmall, color = extra.muted) } },
                leadingIcon = { AppIcon(icon, PackOnlyColor, 16.dp) }, onClick = { open = false; onClick() })
            item(Icons.Globe, S.globalKeybinds, S.managedBy(k.settings.myKeybinds.size)) { onPick(Partner.Mine) }
            item(Icons.Package, S.packDefaults, "${k.packDefaults.mod} · ${k.packDefaults.binds.size}") { onPick(Partner.Pack) }
            if (k.otherPacks.isNotEmpty()) {
                SectionLabel(S.otherPacks, Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
                k.otherPacks.sortedBy { it.name.lowercase() }.forEach { p ->
                    item(Icons.Layers, p.name, S.currentKeybinds) { onPick(Partner.Other(p)) }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            DropdownMenuItem(text = { Text(S.editGlobal) }, leadingIcon = { AppIcon(Icons.Settings, size = 16.dp) },
                onClick = { open = false; k.onOpenMyKeybinds() })
        }
    }
}

@Composable
private fun FlowNode(icon: ImageVector, color: Color, title: String, subtitle: String, modifier: Modifier, highlighted: Boolean = false,
                     extra: @Composable () -> Unit) {
    val ex = AppTheme.extra
    Row(modifier.clip(MaterialTheme.shapes.large).background(if (highlighted) color.copy(alpha = 0.10f) else ex.slot).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(40.dp).clip(MaterialTheme.shapes.medium).background(color.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) { AppIcon(icon, color, 22.dp) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = ex.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        extra()
    }
}

/** Whether the linked instance has these keys: a short line, the details in its tooltip. */
@Composable
private fun KeysStatus(k: PackKeysUi) {
    val extra = AppTheme.extra
    val inst = k.instance
    val p = k.preview
    @Composable fun line(icon: androidx.compose.ui.graphics.vector.ImageVector, color: androidx.compose.ui.graphics.Color, text: String, tip: String) =
        WithTooltip(tip) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AppIcon(icon, color, 14.dp)
                Text(text, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1)
            }
        }
    when {
        inst == null -> line(Icons.Info, extra.subtle, S.noInstance,
            S.linkOne)
        p?.skipped != null -> line(Icons.TriangleAlert, extra.warning, S.optionsTxtNot, p.skipped!!)
        p != null && p.changed.isNotEmpty() -> {
            line(Icons.TriangleAlert, extra.warning, S.notWritten(p.changed.size),
                S.pendingWhile)
            BlockButton(onClick = k.onApply, enabled = !k.busy, variant = BlockVariant.Secondary) { Text(S.write) }
        }
        else -> line(Icons.CircleCheck, MaterialTheme.colorScheme.primary, S.written,
            S.changesWritten)
    }
}
