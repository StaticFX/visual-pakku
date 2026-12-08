package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import dev.visualpakku.desktop.i18n.trn

import dev.visualpakku.desktop.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.instances.LauncherKind
import dev.visualpakku.core.sync.ChangeKind
import dev.visualpakku.core.sync.SyncChange
import dev.visualpakku.core.sync.SyncPlan
import dev.visualpakku.desktop.state.SyncStep
import dev.visualpakku.desktop.state.SyncViewModel
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import java.awt.Frame
import java.nio.file.Path
import androidx.compose.runtime.CompositionLocalProvider
import dev.visualpakku.core.curseforge.BlockedFile
import dev.visualpakku.core.launchers.LauncherState
import dev.visualpakku.core.model.Origin
import dev.visualpakku.core.sync.LoaderSync

@Composable
fun SyncScreen(vm: SyncViewModel, window: Frame?, onClose: () -> Unit, onReveal: (Path) -> Unit, onOpenUrl: (String) -> Unit = {}) {
    val step by vm.step.collectAsState()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 28.dp, vertical = 24.dp)) {
        ScreenHeader(vm.pack.name, onClose, S.updateInstance)
        // the same action bar as the wizards
        val actionSlot = rememberWizardActionSlot()
        Spacer(Modifier.height(12.dp))
        WizardActionBar(actionSlot)
        Spacer(Modifier.height(16.dp))

        CompositionLocalProvider(LocalWizardActions provides actionSlot) { when (val s = step) {
            SyncStep.Discovering -> CheckingState(S.lookingInstances)
            is SyncStep.ChooseInstance -> InstancePicker(vm, s.instances, window)
            is SyncStep.Planning -> CheckingState(S.comparingDots(s.instance.name))
            is SyncStep.Creating -> Loading(s.label)
            is SyncStep.HandedOver -> CenteredMessage(
                if (s.opened) S.openedS(s.launcher.displayName) else S.readyS(s.launcher.displayName),
                if (s.opened) S.imports(s.launcher.displayName, s.file.fileName)
                else if (s.launcher == LauncherKind.CURSEFORGE) S.importCreate(s.file.fileName, s.launcher.displayName)
                else S.importAdd(s.file.fileName, s.launcher.displayName),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BlockButton(variant = BlockVariant.Secondary, onClick = { onReveal(s.file.parent) }) { Text(S.showFile) }
                    BlockButton(onClick = onClose) { Text(S.done) }
                }
            }
            is SyncStep.Review -> Review(vm, s.instance, s.plan, s.overwrite, onOpenUrl)
            is SyncStep.Applying -> Applying(s)
            is SyncStep.Done -> {
                val r = s.result
                CenteredMessage(
                    if (r.errors.isEmpty()) S.instanceName(s.instance.name) else S.finished,
                    buildString {
                        append(S.installedRemoved(r.written, r.removed))
                        if (r.skipped > 0) append(S.rSkipped(r.skipped))
                        append(".")
                        r.keybinds?.let(::keybindSummary)?.let { append("\n").append(it) }
                        r.errors.forEach { append("\n• $it") }
                    },
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        r.backupDir?.let { dir -> BlockButton(variant = BlockVariant.Secondary, onClick = { onReveal(dir) }) { Text(S.openBackup) } }
                        BlockButton(variant = BlockVariant.Secondary, onClick = { onReveal(s.instance.gameDir) }) { Text(S.openInstance) }
                        LocalLaunchers.current?.takeIf { s.instance.launcher != LauncherKind.FOLDER }?.let { control ->
                            // Prism starts the instance itself; the others open the app (no way to start an instance from outside).
                            val canPlay = control.info(s.instance.launcher).canLaunchInstance
                            BlockButton(variant = BlockVariant.Secondary, onClick = { control.launch(s.instance) }) {
                                IconLabel(if (canPlay) Icons.ChevronRight else Icons.ExternalLink,
                                    if (canPlay) S.playSpielen else S.openS(s.instance.launcher.displayName))
                            }
                        }
                        BlockButton(onClick = onClose) { Text(S.done) }
                    }
                }
            }
            is SyncStep.Failed -> CenteredMessage(S.updatingInstance, s.message) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BlockButton(variant = BlockVariant.Secondary, onClick = vm::chooseOther) { Text(S.otherInstance) }
                    if (s.instance != null) BlockButton(onClick = vm::replan) { Text(S.tryAgain) }
                }
            }
        } }
    }
}

@Composable
private fun Loading(text: String) = LoadingState(text)

@Composable
private fun InstancePicker(vm: SyncViewModel, instances: List<GameInstance>, window: Frame?) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        NewInLauncher(vm)
        InstanceList(
        instances = instances,
        hint = "",
        expectedMc = vm.pack.mcVersions.firstOrNull(),
        expectedLoader = vm.pack.loaders.firstOrNull()?.name,
        window = window,
        onPickFolder = vm::pickFolder,
        onSelect = vm::select,
    )
    }
}

/** "Create new in: Prism · Modrinth App · GDLauncher · CurseForge" (installed ones only). */
@Composable
private fun NewInLauncher(vm: SyncViewModel) {
    val control = vm.launchers ?: return
    val extra = AppTheme.extra
    val kinds = listOf(LauncherKind.PRISM, LauncherKind.MODRINTH_APP, LauncherKind.GDLAUNCHER, LauncherKind.CURSEFORGE)
    val installed = remember { kinds.filter { control.executable(it) != null } }
    if (installed.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(S.newLauncher)
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            installed.forEach { kind ->
                val (body, action) = when (kind) {
                    LauncherKind.PRISM -> S.creates to vm::newPrismInstance
                    LauncherKind.CURSEFORGE -> S.exportsCurseForge to { vm.newProfileIn(kind) }
                    else -> S.exportsMrpack to { vm.newProfileIn(kind) }
                }
                SurfaceCard(Modifier.weight(1f).fillMaxHeight(), onClick = action, contentPadding = PaddingValues(14.dp), spacing = 6.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppIcon(Icons.Plus, launcherColor(kind), 16.dp)
                        Text(kind.displayName, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        LauncherStatePill(rememberLauncherState(kind))
                    }
                    Text(body, style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
            }
        }
        SectionLabel(S.into, Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun Review(vm: SyncViewModel, instance: GameInstance, plan: SyncPlan, overwrite: Set<String>, onOpenUrl: (String) -> Unit) {
    val extra = AppTheme.extra
    val visible = plan.changes.filter { it.kind != ChangeKind.UNCHANGED }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(instance.name, style = MaterialTheme.typography.titleMedium)
                    LauncherStatePill(rememberLauncherState(instance.launcher))
                }
                WithTooltip(instance.gameDir.toString()) {
                    Text(instance.launcher.displayName, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                }
            }
            TextLink(S.otherInstance, vm::chooseOther, color = extra.muted)
        }
        Spacer(Modifier.height(10.dp))
        // one line, only what's actually going to happen
        Text(
            listOfNotNull(
                plan.loader?.let { l -> "${l.displayName} ${l.from ?: "?"} → ${l.to}" },
                plan.count(ChangeKind.NEW).takeIf { it > 0 }?.let { S.valueInstall(it) },
                plan.count(ChangeKind.UPDATED).takeIf { it > 0 }?.let { S.valueReplace(it) },
                plan.count(ChangeKind.REMOVED).takeIf { it > 0 }?.let { S.valueRemove(it) },
                plan.count(ChangeKind.CONFLICT).takeIf { it > 0 }?.let { S.changedInstanceDer(it) },
                plan.count(ChangeKind.MANUAL).takeIf { it > 0 }?.let { S.downloadByHand(it) },
            ).ifEmpty { listOf(S.nothingDo) }.joinToString("  ·  "),
            style = MaterialTheme.typography.bodyMedium,
        )
        plan.blockedReason?.let { reason ->
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WarningText(reason, color = MaterialTheme.colorScheme.error)
                TextLink(S.checkChanges, vm::replan)
            }
        }
        // live: disappears as soon as the launcher is closed
        plan.closeFirst?.let { kind ->
            val state = rememberLauncherState(kind)
            if (state == null || state == LauncherState.RUNNING)
                WarningText(S.openClose(kind.displayName),
                    modifier = Modifier.padding(top = 6.dp))
        }
        plan.loader?.let { LoaderRow(it, instance) }
        plan.warnings.forEach { WarningText(it, modifier = Modifier.padding(top = 6.dp)) }
        vm.blockedFiles(plan).takeIf { it.isNotEmpty() }?.let { BlockedDownloads(it, onOpenUrl) }
        Spacer(Modifier.height(12.dp))

        Box(Modifier.weight(1f)) {
            if (visible.isEmpty() && plan.loader != null) CenteredMessage(S.onlyLoader,
                S.filesAlready)
            else if (visible.isEmpty()) CenteredMessage(S.allUp)
            else LazyColumn(Modifier.card(), contentPadding = PaddingValues(vertical = 4.dp)) {
                // grouped under what happens to them, instead of a badge on every row
                visible.groupBy { it.kind }.toSortedMap(compareBy { it.ordinal }).forEach { (kind, list) ->
                    item(key = "h:$kind") {
                        SectionLabel(
                            when (kind) {
                                ChangeKind.NEW -> S.installZu
                                ChangeKind.UPDATED -> S.replaceZu
                                ChangeKind.REMOVED -> S.removeZu
                                ChangeKind.CONFLICT -> S.changedInstance
                                ChangeKind.MANUAL -> S.downloadBy
                                ChangeKind.UNCHANGED -> ""
                            },
                            Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 4.dp), count = list.size,
                        )
                    }
                    items(list, key = { it.kind.name + it.relPath }) { ChangeRow(it, it.relPath in overwrite) { vm.toggleOverwrite(it.relPath) } }
                }
            }
        }

        WizardActions(start = {
            Text(S.replaced, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        }) {
            BlockButton(onClick = vm::apply, enabled = plan.blockedReason == null && (plan.actionable.any { it.kind != ChangeKind.CONFLICT } || plan.loader?.canSet == true || overwrite.isNotEmpty())) {
                IconLabel(Icons.RefreshCw, S.updateInstance)
            }
        }
    }
}

/** The loader version the instance gets, or how to set it in launchers we can't write to. */
@Composable
private fun LoaderRow(l: LoaderSync, instance: GameInstance) {
    val extra = AppTheme.extra
    SurfaceCard(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppIcon(if (l.downgrade) Icons.TriangleAlert else Icons.ArrowUp, if (l.downgrade) extra.warning else MaterialTheme.colorScheme.secondary, 16.dp)
            Column(Modifier.weight(1f)) {
                Text(S.lC(l.displayName, l.from ?: "?", l.to), fontWeight = FontWeight.Medium)
                Text(when {
                    !l.canSet -> S.setInstances(l.to, instance.launcher.displayName)
                    l.downgrade -> S.instanceHasNewer(l.to, l.from)
                    else -> S.installs(instance.launcher.displayName)
                }, style = MaterialTheme.typography.bodySmall, color = if (l.downgrade) extra.warning else extra.muted)
            }
        }
    }
}

@Composable
private fun ChangeRow(change: SyncChange, overwrite: Boolean, onToggle: () -> Unit) {
    val extra = AppTheme.extra
    val (label, color) = when (change.kind) {
        ChangeKind.NEW -> S.new to MaterialTheme.colorScheme.secondary
        ChangeKind.UPDATED -> S.updated to MaterialTheme.colorScheme.primary
        ChangeKind.REMOVED -> S.removed to MaterialTheme.colorScheme.error
        ChangeKind.CONFLICT -> S.conflict to extra.warning
        ChangeKind.MANUAL -> S.manual to extra.warning
        ChangeKind.UNCHANGED -> "" to Color.Unspecified
    }
    @Suppress("UNUSED_VARIABLE") val unused = label to color
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(change.label, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val detail = when {
                change.kind == ChangeKind.UPDATED && change.oldRelPath != null && change.oldRelPath != change.relPath ->
                    "${change.oldRelPath.orEmpty().substringAfterLast('/')} → ${change.relPath.substringAfterLast('/')}"
                else -> change.relPath.substringAfterLast('/')
            }
            Text(detail, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        change.desired?.origin?.takeIf { it == Origin.LOCAL_FILE }?.let {
            Text(S.localLower, style = MaterialTheme.typography.bodySmall, color = extra.subtle, modifier = Modifier.padding(horizontal = 8.dp))
        }
        if (change.kind == ChangeKind.CONFLICT) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(overwrite, { onToggle() }, Modifier.size(28.dp))
                Text(S.overwrite, style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
    }
}

@Composable
private fun Applying(s: SyncStep.Applying) {
    Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(S.writing(s.instance.name), style = MaterialTheme.typography.titleMedium)
        if (s.total > 0) {
            LinearProgressIndicator(progress = { (s.done.toFloat() / s.total).coerceIn(0f, 1f) }, modifier = Modifier.width(420.dp))
            Text("%.1f / %.1f MB".format(s.done / 1e6, s.total / 1e6), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
        } else {
            LinearProgressIndicator(Modifier.width(420.dp))
        }
    }
}

/** Prism-style: files the author only allows to download on curseforge.com. */
@Composable
private fun BlockedDownloads(files: List<BlockedFile>, onOpenUrl: (String) -> Unit) {
    val extra = AppTheme.extra
    SurfaceCard(
        Modifier.padding(top = 10.dp),
        title = S.filesHave(files.size),
        icon = Icons.Download,
        tone = Tone.WARNING,
        trailing = { BlockButton(onClick = { files.forEach { onOpenUrl(it.pageUrl) } }) { IconLabel(Icons.ExternalLink, S.openAll) } },
    ) {
        Text(
            S.their,
            style = MaterialTheme.typography.bodySmall, color = extra.muted,
        )
        files.forEach { f ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(f.projectName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(f.fileName, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextLink(S.open, { onOpenUrl(f.pageUrl) }, Icons.ExternalLink)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
            Text(S.watchingDownloads, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        }
    }
}
