package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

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

/**
 * "Update <modpack>": Version → Changes, then the normal review of planned changes. Everything about
 * the modpack is drawn in the base's colour; the user's side (conflicts) in the warning colour.
 */
@Composable
fun BaseUpdateScreen(vm: BaseUpdateViewModel, packName: String, onClose: () -> Unit) {
    val s by vm.state.collectAsState()
    WizardScreen(
        S.updateCName(vm.base.name),
        listOf(S.version, S.changes, S.review),
        s.step,
        backLabel = if (s.step == 1 && !s.preparing) S.back else packName,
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
                Text(S.packBased(vm.base.name, vm.base.versionNumber), style = MaterialTheme.typography.titleMedium)
                Text(S.pickVersionMove,
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
        Spacer(Modifier.height(4.dp))
        s.versions.forEachIndexed { i, v -> VersionRow(v, selected = v.id == s.version.id, newest = i == 0) { vm.pick(v) } }
    }
    WizardActions {
        BlockButton(onClick = vm::prepare) { IconLabel(Icons.ArrowRight, S.seeWhat) }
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
        if (newest) Pill(S.newest, extra.base)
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
                if (s.progress != null && s.progress < 1f) S.downloadingVmDots(vm.base.name, s.version.versionNumber)
                else S.comparingPack(vm.base.name, s.version.versionNumber),
                Modifier.weight(1f).fillMaxWidth(),
            ) { ProjectIcon(vm.base.iconUrl, vm.base.name, 72.dp, 10.dp) }
        }
        s.error != null -> {
            CenteredMessage(S.didnt, s.error, Icons.CircleX)
            WizardActions { BlockButton(onClick = vm::prepare) { IconLabel(Icons.RotateCcw, S.tryAgain) } }
        }
        u != null -> {
            val items = u.plan.items
            val fromModpack = items.filter { it.takenByDefault }
            val decide = items.filter { !it.takenByDefault }
            Column(Modifier.centered(860.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (items.isEmpty()) S.changesNothing(u.plan.to)
                    else listOfNotNull(
                        S.changesFrom(fromModpack.size, vm.base.name).takeIf { fromModpack.isNotEmpty() },
                        S.needDecision(decide.size).takeIf { decide.isNotEmpty() },
                    ).joinToString("  ·  "),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(S.whatOnly(u.plan.from, u.plan.to, vm.base.name),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
                u.warnings.forEach { WarningText(it) }
                if (items.isEmpty()) CenteredMessage(S.nothingTake,
                    S.packAlreadyHas(u.plan.to), Icons.Check)
                else LazyColumn(Modifier.weight(1f).fillMaxWidth().card(), contentPadding = PaddingValues(vertical = 6.dp)) {
                    if (decide.isNotEmpty()) {
                        item { BaseItemGroupLabel(S.needsDecision, extra.warning, decide, s.accepted, vm, Icons.TriangleAlert) }
                        items(decide, key = { it.key }) { ItemRow(it, it.key in s.accepted) { vm.toggle(it.key) } }
                    }
                    if (fromModpack.isNotEmpty()) {
                        item { BaseItemGroupLabel(S.fromNames(vm.base.name), extra.base, fromModpack, s.accepted, vm, Icons.Layers) }
                        items(fromModpack, key = { it.key }) { ItemRow(it, it.key in s.accepted) { vm.toggle(it.key) } }
                    }
                }
            }
            WizardActions(start = {
                Text(S.changesTaken(s.accepted.size),
                    style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            }) {
                BlockButton(onClick = vm::stage) { IconLabel(Icons.ListChecks, S.addPlanned) }
            }
        }
    }
}

@Composable
private fun BaseItemGroupLabel(title: String, color: Color, items: List<BaseItem>, accepted: Set<String>, vm: BaseUpdateViewModel, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    val on = items.count { it.key in accepted }
    SectionLabel(title, Modifier.padding(start = 8.dp, end = 14.dp, top = 10.dp, bottom = 4.dp), count = items.size, color = color, leading = {
        Checkbox(on == items.size, { all -> vm.setAll(items.map { it.key }, all) }, Modifier.size(28.dp), partial = on in 1 until items.size)
        AppIcon(icon, color, 14.dp)
    })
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
            item.conflictText?.let { Text(it + if (on) S.taking else S.yours,
                style = MaterialTheme.typography.bodySmall, color = extra.warning, maxLines = 2) }
        }
    }
}

private fun kindLabel(i: BaseItem) = when (i.kind) {
    BaseItem.Kind.ADD -> S.newMod
    BaseItem.Kind.UPDATE -> S.updatedLower
    BaseItem.Kind.REMOVE -> S.removedLower
    BaseItem.Kind.FILE_ADD -> S.newFile
    BaseItem.Kind.FILE_CHANGE -> S.changedFile
    BaseItem.Kind.FILE_REMOVE -> S.removedFile
    BaseItem.Kind.LOADER -> S.loaderLower
    BaseItem.Kind.MINECRAFT -> S.minecraftVersion
}
