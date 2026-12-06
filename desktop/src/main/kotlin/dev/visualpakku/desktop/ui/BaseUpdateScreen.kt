package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.base.BaseItem
import dev.visualpakku.core.importing.ModpackVersion
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.state.BaseUpdateState
import dev.visualpakku.desktop.state.BaseUpdateViewModel
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.theme.PixelSection

/**
 * "Update <modpack>": Version → Changes, then the normal review of planned changes. Everything about
 * the modpack is drawn in the base's colour; the user's side (conflicts) in the warning colour.
 */
@Composable
fun BaseUpdateScreen(vm: BaseUpdateViewModel, packName: String, onClose: () -> Unit) {
    val s by vm.state.collectAsState()
    WizardScreen(
        tr("Update ${vm.base.name}", "${vm.base.name} aktualisieren"),
        listOf(tr("Version", "Version"), tr("Changes", "Änderungen"), tr("Review", "Prüfen")),
        s.step,
        backLabel = if (s.step == 1 && !s.preparing) tr("Back", "Zurück") else packName,
        onBack = { if (s.step == 1 && !s.preparing) vm.back() else onClose() },
        onCancel = onClose,
        onStep = { if (it == 0) vm.back() },
    ) {
        WizardBody(s.step) { step ->
            when (step) {
                0 -> ChooseVersion(vm, s)
                else -> Changes(vm, s)
            }
        }
    }
}

@Composable
private fun ChooseVersion(vm: BaseUpdateViewModel, s: BaseUpdateState) {
    val extra = AppTheme.extra
    Column(Modifier.centered(720.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ProjectIcon(vm.base.iconUrl, vm.base.name, 32.dp, 6.dp)
            Column {
                Text(tr("Your pack is based on ${vm.base.name} ${vm.base.versionNumber}", "Dein Pack basiert auf ${vm.base.name} ${vm.base.versionNumber}"), style = MaterialTheme.typography.titleMedium)
                Text(tr("Pick the version to move to. Your own mods and changes stay.", "Wähle die Version, auf die du wechseln willst. Deine eigenen Mods und Änderungen bleiben."),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
        Spacer(Modifier.height(4.dp))
        s.versions.forEachIndexed { i, v -> VersionRow(v, selected = v.id == s.version.id, newest = i == 0) { vm.pick(v) } }
    }
    WizardActions {
        BlockButton(onClick = vm::prepare) { IconLabel(Icons.ArrowRight, tr("See what changes", "Änderungen ansehen")) }
    }
}

@Composable
private fun VersionRow(v: ModpackVersion, selected: Boolean, newest: Boolean, onClick: () -> Unit) {
    val extra = AppTheme.extra
    val shape = MaterialTheme.shapes.large
    Row(
        Modifier.fillMaxWidth().clip(shape).background(if (selected) extra.cardActive else extra.card)
            .then(if (selected) Modifier.border(1.dp, extra.base, shape) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(v.versionNumber, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (newest) Pill(tr("Newest", "Neueste"), extra.base)
        if (v.releaseType != "release") Pill(v.releaseType, extra.warning)
        Spacer(Modifier.weight(1f))
        Text(listOfNotNull(v.gameVersions.firstOrNull()?.let { "Minecraft $it" }, v.published.take(10).ifBlank { null }).joinToString("  ·  "),
            style = MaterialTheme.typography.bodySmall, color = extra.muted)
    }
}

@Composable
private fun Changes(vm: BaseUpdateViewModel, s: BaseUpdateState) {
    val extra = AppTheme.extra
    val u = s.update
    when {
        s.preparing -> Column(Modifier.fillMaxSize()) {
            CheckingState(
                if (s.progress != null && s.progress < 1f) tr("Downloading ${vm.base.name} ${s.version.versionNumber} …", "Lade ${vm.base.name} ${s.version.versionNumber} …")
                else tr("Comparing ${vm.base.name} ${s.version.versionNumber} with your pack …", "Vergleiche ${vm.base.name} ${s.version.versionNumber} mit deinem Pack …"),
                Modifier.weight(1f).fillMaxWidth(),
            ) { ProjectIcon(vm.base.iconUrl, vm.base.name, 72.dp, 10.dp) }
        }
        s.error != null -> {
            CenteredMessage(tr("That didn't work", "Das hat nicht geklappt"), s.error, Icons.CircleX)
            WizardActions { BlockButton(onClick = vm::prepare) { IconLabel(Icons.RotateCcw, tr("Try again", "Erneut versuchen")) } }
        }
        u != null -> {
            val items = u.plan.items
            val fromModpack = items.filter { it.takenByDefault }
            val decide = items.filter { !it.takenByDefault }
            Column(Modifier.centered(860.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (items.isEmpty()) tr("${u.plan.to} changes nothing in your pack", "${u.plan.to} ändert nichts an deinem Pack")
                    else listOfNotNull(
                        trn(fromModpack.size, "1 change from ${vm.base.name}", "${fromModpack.size} changes from ${vm.base.name}", "1 Änderung von ${vm.base.name}", "${fromModpack.size} Änderungen von ${vm.base.name}").takeIf { fromModpack.isNotEmpty() },
                        trn(decide.size, "1 needs your decision", "${decide.size} need your decision", "1 braucht deine Entscheidung", "${decide.size} brauchen deine Entscheidung").takeIf { decide.isNotEmpty() },
                    ).joinToString("  ·  "),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(tr("${u.plan.from} → ${u.plan.to}. What only ${vm.base.name} changed is ticked. Where you changed something too, it stays yours unless you tick it.",
                    "${u.plan.from} → ${u.plan.to}. Was nur ${vm.base.name} geändert hat, ist angehakt. Wo du auch etwas geändert hast, bleibt es deins, außer du hakst es an."),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
                u.warnings.forEach { WarningText(it) }
                if (items.isEmpty()) CenteredMessage(tr("Nothing to take over", "Nichts zu übernehmen"),
                    tr("Your pack already has everything ${u.plan.to} changes. Taking it only records the new version as the base.",
                        "Dein Pack hat schon alles, was ${u.plan.to} ändert. Übernehmen hält nur die neue Version als Basis fest."), Icons.Check)
                else LazyColumn(Modifier.weight(1f).fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card), contentPadding = PaddingValues(vertical = 6.dp)) {
                    if (decide.isNotEmpty()) {
                        item { GroupHeader(tr("Needs your decision", "Braucht deine Entscheidung"), extra.warning, decide, s.accepted, vm, Icons.TriangleAlert) }
                        items(decide, key = { it.key }) { ItemRow(it, it.key in s.accepted) { vm.toggle(it.key) } }
                    }
                    if (fromModpack.isNotEmpty()) {
                        item { GroupHeader(tr("From ${vm.base.name}", "Von ${vm.base.name}"), extra.base, fromModpack, s.accepted, vm, Icons.Layers) }
                        items(fromModpack, key = { it.key }) { ItemRow(it, it.key in s.accepted) { vm.toggle(it.key) } }
                    }
                }
            }
            WizardActions(start = {
                Text(trn(s.accepted.size, "1 change taken", "${s.accepted.size} changes taken", "1 Änderung übernommen", "${s.accepted.size} Änderungen übernommen"),
                    style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            }) {
                BlockButton(onClick = vm::stage) { IconLabel(Icons.ListChecks, tr("Add to planned changes", "Zu geplanten Änderungen")) }
            }
        }
    }
}

@Composable
private fun GroupHeader(title: String, color: Color, items: List<BaseItem>, accepted: Set<String>, vm: BaseUpdateViewModel, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    val on = items.count { it.key in accepted }
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 14.dp, top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Checkbox(on == items.size, { all -> vm.setAll(items.map { it.key }, all) }, Modifier.size(28.dp), partial = on in 1 until items.size)
        AppIcon(icon, color, 14.dp)
        Text(title.uppercase(), style = PixelSection, color = color)
        Text("${items.size}", style = PixelSection, color = AppTheme.extra.subtle)
    }
}

@Composable
private fun ItemRow(item: BaseItem, on: Boolean, onToggle: () -> Unit) {
    val extra = AppTheme.extra
    val (glyph, color) = when (item.kind) {
        BaseItem.Kind.ADD, BaseItem.Kind.FILE_ADD -> "+" to MaterialTheme.colorScheme.secondary
        BaseItem.Kind.REMOVE, BaseItem.Kind.FILE_REMOVE -> "−" to MaterialTheme.colorScheme.error
        else -> "↑" to MaterialTheme.colorScheme.primary
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(start = 8.dp, end = 14.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(on, { onToggle() }, Modifier.size(28.dp))
        Text(glyph, color = color, fontWeight = FontWeight.Bold, modifier = Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (item.isFile) item.name.substringAfterLast('/') else item.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                Text(kindLabel(item), style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1)
            }
            val detail = when {
                item.isFile -> item.name.substringBeforeLast('/', "")
                item.from != null && item.to != null -> "${item.from} → ${item.to}"
                else -> item.to ?: item.from
            }
            if (!detail.isNullOrBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            item.conflictText?.let { Text(it + if (on) tr(" Taking the modpack's.", " Die Version des Modpacks wird übernommen.") else tr(" Yours stays.", " Deine bleibt."),
                style = MaterialTheme.typography.bodySmall, color = extra.warning, maxLines = 2) }
        }
    }
}

private fun kindLabel(i: BaseItem) = when (i.kind) {
    BaseItem.Kind.ADD -> tr("new mod", "neuer Mod")
    BaseItem.Kind.UPDATE -> tr("updated", "aktualisiert")
    BaseItem.Kind.REMOVE -> tr("removed", "entfernt")
    BaseItem.Kind.FILE_ADD -> tr("new file", "neue Datei")
    BaseItem.Kind.FILE_CHANGE -> tr("changed file", "geänderte Datei")
    BaseItem.Kind.FILE_REMOVE -> tr("removed file", "entfernte Datei")
    BaseItem.Kind.LOADER -> tr("loader version", "Loader-Version")
    BaseItem.Kind.MINECRAFT -> tr("Minecraft version", "Minecraft-Version")
}
