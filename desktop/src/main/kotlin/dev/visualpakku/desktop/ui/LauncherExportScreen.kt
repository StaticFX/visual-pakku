package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.instances.LauncherKind
import dev.visualpakku.core.launchers.LauncherState
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.state.ExportRun
import dev.visualpakku.desktop.state.InstanceSearch
import dev.visualpakku.desktop.state.LauncherExportState
import dev.visualpakku.desktop.state.LauncherExportViewModel
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import java.nio.file.Path

/**
 * "Export to launcher" wizard: Launcher → Details → Install → Done.
 * [onLinkExisting] opens the link flow (for a profile the launcher made itself, or an instance the
 * user already has); [onFinishDownloads] continues in "Update instance" for files that need the browser.
 */
@Composable
fun LauncherExportScreen(
    vm: LauncherExportViewModel,
    window: java.awt.Frame?,
    onClose: () -> Unit,
    onReveal: (Path) -> Unit,
    onLinkExisting: () -> Unit,
    onFinishDownloads: (GameInstance) -> Unit,
) {
    val s by vm.state.collectAsState()
    WizardScreen(
        S.exportLauncher,
        listOf(S.launcher, S.details, S.install, S.done),
        s.step,
        backLabel = if (canStepBack(s)) S.back else vm.pack.name,
        onBack = { if (canStepBack(s)) vm.goTo(s.step - 1) else onClose() },
        onCancel = if (s.step < 3) onClose else null,
        onStep = vm::goTo,
    ) {
        WizardBody(s.step) { step ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Column(Modifier.centered(760.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (step) {
                        0 -> ChooseLauncher(vm, s, onLinkExisting, onClose)
                        1 -> Details(vm, s, window)
                        2 -> Install(vm, s)
                        else -> Done(vm, s, onClose, onReveal, onLinkExisting, onFinishDownloads)
                    }
                }
            }
        }
    }
}

/** Details and a failed install go back a step; the first step, a running install and Done leave the wizard. */
private fun canStepBack(s: LauncherExportState) = s.step == 1 || (s.step == 2 && s.run is ExportRun.Failed)

// -- 1: which launcher --

@Composable
private fun ChooseLauncher(vm: LauncherExportViewModel, s: LauncherExportState, onLinkExisting: () -> Unit, onClose: () -> Unit) {
    val extra = AppTheme.extra
    Text(S.whereDo(vm.pack.name), style = MaterialTheme.typography.titleMedium)
    Text(packFacts(vm), style = MaterialTheme.typography.bodySmall, color = extra.muted)
    val installed = s.installed
    if (installed == null) { CheckingState(S.lookingLaunchers, Modifier.fillMaxWidth().height(200.dp), compact = true); return }
    LauncherExportViewModel.KINDS.forEach { kind ->
        LauncherOption(kind, selected = s.launcher == kind, available = kind in installed, folder = s.found[kind]) { vm.choose(kind) }
    }
    if (installed.isNotEmpty()) Text(
        S.launchers(installed.size),
        style = MaterialTheme.typography.bodySmall, color = extra.subtle)
    if (installed.isEmpty()) WarningText(S.noLauncherFound)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(S.alreadyHaveInstance, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        TextLink(S.linkExisting, { onClose(); onLinkExisting() })
    }
    WizardActions {
        BlockButton(onClick = vm::next, enabled = s.launcher != null && s.launcher in installed) {
            IconLabel(Icons.ArrowRight, S.nextWeiter)
        }
    }
}

@Composable
private fun LauncherOption(kind: LauncherKind, selected: Boolean, available: Boolean, folder: Path?, onClick: () -> Unit) {
    val extra = AppTheme.extra
    val shape = MaterialTheme.shapes.large
    Row(
        Modifier.fillMaxWidth().clip(shape).background(if (selected) extra.cardActive else extra.card)
            .then(if (selected) Modifier.border(1.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .clickable(enabled = available, onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.alpha(if (available) 1f else 0.4f)) { LauncherLogo(kind, 32.dp) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(kind.displayName, fontWeight = FontWeight.SemiBold, color = if (available) MaterialTheme.colorScheme.onSurface else extra.subtle)
                if (available) Pill(S.detected, extra.muted)
                if (kind == LauncherKind.PRISM) Pill(S.stays, MaterialTheme.colorScheme.primary)
            }
            Text(launcherBlurb(kind), style = MaterialTheme.typography.bodySmall, color = if (available) extra.muted else extra.subtle)
            if (available) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AppIcon(Icons.FolderOpen, extra.subtle, 12.dp)
                Text(folder?.let(::shortPath) ?: S.dataFolder,
                    style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis)
            }
        }
        if (available) LauncherStatePill(rememberLauncherState(kind))
        else Text(S.notInstalled, style = MaterialTheme.typography.labelSmall, color = extra.subtle)
    }
}


/** The home folder as ~, so paths stay short. */
private fun shortPath(p: Path): String {
    val home = System.getProperty("user.home")
    val s = p.toString()
    return if (s.startsWith(home)) "~" + s.removePrefix(home) else s
}

private fun launcherBlurb(kind: LauncherKind) = when (kind) {
    LauncherKind.PRISM -> S.visualPakkuCreates
    LauncherKind.CURSEFORGE -> S.exportsCurseForgeZip
    else -> S.opensPack
}

@Composable
private fun packFacts(vm: LauncherExportViewModel): String = listOfNotNull(
    vm.pack.mcVersions.firstOrNull()?.let { "Minecraft $it" },
    vm.pack.loaders.firstOrNull()?.let { "${it.displayName} ${it.version}" },
    vm.pack.projectCount.takeIf { it > 0 }?.let { S.projects(it) },
).joinToString("  ·  ")

// -- 2: details --

@Composable
private fun Details(vm: LauncherExportViewModel, s: LauncherExportState, window: java.awt.Frame?) {
    val extra = AppTheme.extra
    val kind = s.launcher ?: return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        LauncherLogo(kind, 28.dp)
        Text(kind.displayName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        LauncherStatePill(rememberLauncherState(kind))
    }
    when (kind) {
        LauncherKind.PRISM -> {
            FieldLabel(S.instance)
            TextInput(s.name, vm::setName, placeholder = vm.pack.name)
            Text(S.ifName, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(s.keepLinked, vm::setKeepLinked, Modifier.size(28.dp))
                Column {
                    Text(S.linkPackMit)
                    Text(S.visualPakkuKeeps,
                        style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
            }
            Steps(listOf(
                S.newInstanceCreated(packFacts(vm)),
                S.packsMods,
                S.prismInstalls,
            ))
        }
        LauncherKind.CURSEFORGE -> Steps(listOf(
            S.visualPakkuExports,
            S.curseForgeOpens,
            S.linkNew,
        ))
        else -> Steps(listOf(
            S.visualPakku,
            S.opens(kind.displayName),
            S.linkNew,
        ))
    }
    if (kind == LauncherKind.PRISM) TargetFolder(vm, s, kind, window) else SaveTo(vm, s, window)
    WizardActions {
        BlockButton(onClick = vm::start, enabled = s.targetFolder != null) {
            IconLabel(Icons.Download, if (kind == LauncherKind.PRISM) S.createInstance else S.export)
        }
    }
}

/** Where it goes: the detected folder (Prism's instances, or the exports folder for a file), or one the user picks. */
@Composable
private fun TargetFolder(vm: LauncherExportViewModel, s: LauncherExportState, kind: LauncherKind, window: java.awt.Frame?) {
    val extra = AppTheme.extra
    val prism = kind == LauncherKind.PRISM
    val pick = {
        FolderPicker.pick(if (prism) S.chooseInstances else S.chooseWhere,
            window, s.customFolder ?: s.defaultFolder)?.let(vm::setCustomFolder)
    }
    FieldLabel(if (prism) S.instancesFolder else S.saveFile)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(s.useDetectedFolder, { on -> if (on) vm.setUseDetectedFolder(true) else if (s.customFolder != null) vm.setUseDetectedFolder(false) else pick() }, Modifier.size(28.dp))
        Column(Modifier.weight(1f)) {
            Text(if (prism) S.prisms else S.visualPakkus)
            Text(s.defaultFolder?.let(::shortPath) ?: S.notFound,
                style = MaterialTheme.typography.bodySmall, color = if (s.defaultFolder == null) extra.warning else extra.subtle)
        }
    }
    if (!s.useDetectedFolder || s.defaultFolder == null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(s.customFolder?.let(::shortPath) ?: S.noFolder, Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall, color = if (s.customFolder == null) extra.subtle else MaterialTheme.colorScheme.onSurface)
        BlockButton(variant = BlockVariant.Secondary, onClick = { pick() }) { IconLabel(Icons.FolderOpen, S.choose) }
    }
    if (prism && !s.useDetectedFolder) Text(S.prismOnly,
        style = MaterialTheme.typography.bodySmall, color = extra.subtle)
}

/** Where each launcher imports a file. */
private fun importPath(kind: LauncherKind) = when (kind) {
    LauncherKind.CURSEFORGE -> S.clickCreate
    else -> S.addNew
}

/** One numbered step of a guide, with its button on the right. */
@Composable
private fun GuideStep(n: Int, text: String, hint: String? = null, action: (@Composable () -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("$n.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle)
        }
        action?.invoke()
    }
}

/** Where the file for the launcher to import is saved; Downloads unless the user picks another folder. */
@Composable
private fun SaveTo(vm: LauncherExportViewModel, s: LauncherExportState, window: java.awt.Frame?) {
    FieldLabel(S.saveFile)
    SurfaceCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppIcon(Icons.FolderOpen, AppTheme.extra.muted, 16.dp)
            Text(s.targetFolder?.let(::shortPath) ?: S.noFolder, Modifier.weight(1f), maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis)
            BlockButton(variant = BlockVariant.Secondary, onClick = {
                FolderPicker.pick(S.chooseWhere, window, s.targetFolder)?.let(vm::setCustomFolder)
            }) { Text(S.changeDotsAendern) }
        }
    }
}

/** A short numbered list of what happens. */
@Composable
private fun Steps(lines: List<String>) {
    SurfaceCard(title = S.whatHappens) {
        lines.forEachIndexed { i, line ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${i + 1}.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(18.dp))
                Text(line, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

// -- 3: install --

@Composable
private fun Install(vm: LauncherExportViewModel, s: LauncherExportState) {
    when (val run = s.run) {
        is ExportRun.Failed -> {
            CenteredMessage(S.didnt, run.message, Icons.CircleX)
            WizardActions { BlockButton(onClick = vm::start) { IconLabel(Icons.RotateCcw, S.tryAgain) } }
        }
        is ExportRun.Working -> Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(run.label, style = MaterialTheme.typography.titleMedium)
            val f = run.fraction
            if (f != null) LinearProgressIndicator(progress = { f.coerceIn(0f, 1f) }, modifier = Modifier.width(420.dp))
            else LinearProgressIndicator(Modifier.width(420.dp))
        }
        else -> LoadingState(S.starting)
    }
}

// -- 4: done --

@Composable
private fun Done(
    vm: LauncherExportViewModel, s: LauncherExportState, onClose: () -> Unit, onReveal: (Path) -> Unit,
    onLinkExisting: () -> Unit, onFinishDownloads: (GameInstance) -> Unit,
) {
    val extra = AppTheme.extra
    when (val run = s.run) {
        is ExportRun.InstanceReady -> {
            val r = run.result
            CenteredMessage(
                S.readyPrism(run.instance.name),
                buildString {
                    append(S.filesInstalled(r.written))
                    if (run.linked) append(S.linkedChanges)
                    r.errors.forEach { append("\n• $it") }
                },
                Icons.CircleCheck,
            )
            if (run.manualLeft > 0) SurfaceCard(contentPadding = PaddingValues(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppIcon(Icons.TriangleAlert, extra.warning, 18.dp)
                    Text(S.filesHaveDownloaded(run.manualLeft),
                        Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    BlockButton(onClick = { onFinishDownloads(run.instance) }) { Text(S.downloadThem) }
                }
            }
            WizardActions(start = {
                TextLink(S.openFolder, { onReveal(run.instance.gameDir) }, Icons.FolderOpen)
            }) {
                BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { Text(S.done) }
                BlockButton(onClick = { vm.launchers.launch(run.instance); onClose() }) { IconLabel(Icons.Play, S.playSpielen) }
            }
        }
        is ExportRun.FileReady -> {
            val name = run.launcher.displayName
            val file = run.file.fileName.toString()
            CenteredMessage(
                S.now(name),
                S.readyCant(file, name),
                Icons.CircleCheck,
            )
            SurfaceCard {
                val running = rememberLauncherState(run.launcher) == LauncherState.RUNNING
                GuideStep(1, S.openName(name), if (running) S.runningLaeuft else null) {
                    BlockButton(variant = BlockVariant.Secondary, onClick = { vm.launchers.open(run.launcher) }) { IconLabel(Icons.ExternalLink, S.openS(name)) }
                }
                GuideStep(2, importPath(run.launcher))
                GuideStep(3, S.chooseFile(file), run.file.parent.let(::shortPath)) {
                    BlockButton(variant = BlockVariant.Secondary, onClick = { onReveal(run.file.parent) }) { IconLabel(Icons.FolderOpen, S.showFile) }
                }
                GuideStep(4, S.once)
            }
            if (run.search == InstanceSearch.NotFound) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WarningText(S.noNew(name), modifier = Modifier.weight(1f))
                TextLink(S.chooseMyself, { onClose(); onLinkExisting() })
            }
            WizardActions(start = {
                TextLink(S.skip, onClose)
            }) {
                val searching = run.search == InstanceSearch.Searching
                BlockButton(onClick = vm::findNewInstance, enabled = !searching) {
                    if (searching) IconLabel(Icons.LoaderCircle, S.looking)
                    else IconLabel(Icons.ArrowRight, S.nextWeiter)
                }
            }
        }
        is ExportRun.Linked -> {
            val inst = run.instance
            CenteredMessage(
                S.instName(inst.name),
                S.foundVisual(inst.launcher.displayName),
                Icons.CircleCheck,
            )
            WizardActions(start = {
                TextLink(S.openFolder, { onReveal(inst.gameDir) }, Icons.FolderOpen)
            }) {
                BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { Text(S.done) }
                BlockButton(onClick = { vm.launchers.launch(inst); onClose() }) {
                    IconLabel(Icons.Play, if (vm.launchers.info(inst.launcher).canLaunchInstance) S.playSpielen else S.openS(inst.launcher.displayName))
                }
            }
        }
        else -> {}
    }
}
