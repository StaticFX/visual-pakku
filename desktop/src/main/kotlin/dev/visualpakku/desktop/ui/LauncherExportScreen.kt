package dev.visualpakku.desktop.ui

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
        tr("Export to launcher", "In Launcher exportieren"),
        listOf(tr("Launcher", "Launcher"), tr("Details", "Details"), tr("Install", "Installieren"), tr("Done", "Fertig")),
        s.step,
        backLabel = if (canStepBack(s)) tr("Back", "Zurück") else vm.pack.name,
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
    Text(tr("Where do you want to play ${vm.pack.name}?", "Wo möchtest du ${vm.pack.name} spielen?"), style = MaterialTheme.typography.titleMedium)
    Text(packFacts(vm), style = MaterialTheme.typography.bodySmall, color = extra.muted)
    val installed = s.installed
    if (installed == null) { CheckingState(tr("Looking for launchers …", "Suche Launcher …"), Modifier.fillMaxWidth().height(200.dp), compact = true); return }
    LauncherExportViewModel.KINDS.forEach { kind ->
        LauncherOption(kind, selected = s.launcher == kind, available = kind in installed, folder = s.found[kind]) { vm.choose(kind) }
    }
    if (installed.isNotEmpty()) Text(
        trn(installed.size, "1 launcher detected on this computer.", "${installed.size} launchers detected on this computer.",
            "1 Launcher auf diesem Computer gefunden.", "${installed.size} Launcher auf diesem Computer gefunden."),
        style = MaterialTheme.typography.bodySmall, color = extra.subtle)
    if (installed.isEmpty()) WarningText(tr("No launcher found on this computer. Install Prism Launcher, the Modrinth App, GDLauncher or CurseForge first.",
        "Auf diesem Computer wurde kein Launcher gefunden. Installiere zuerst Prism Launcher, die Modrinth App, GDLauncher oder CurseForge."))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(tr("Already have an instance for this pack?", "Schon eine Instanz für dieses Pack?"), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        TextLink(tr("Link to existing…", "Mit bestehender verknüpfen…"), { onClose(); onLinkExisting() })
    }
    WizardActions {
        BlockButton(onClick = vm::next, enabled = s.launcher != null && s.launcher in installed) {
            IconLabel(Icons.ArrowRight, tr("Next", "Weiter"))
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
                if (available) Pill(tr("Detected", "Gefunden"), extra.muted)
                if (kind == LauncherKind.PRISM) Pill(tr("Stays up to date", "Bleibt aktuell"), MaterialTheme.colorScheme.primary)
            }
            Text(launcherBlurb(kind), style = MaterialTheme.typography.bodySmall, color = if (available) extra.muted else extra.subtle)
            if (available) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AppIcon(Icons.FolderOpen, extra.subtle, 12.dp)
                Text(folder?.let(::shortPath) ?: tr("Its data folder wasn't found", "Sein Datenordner wurde nicht gefunden"),
                    style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis)
            }
        }
        if (available) LauncherStatePill(rememberLauncherState(kind))
        else Text(tr("Not installed", "Nicht installiert"), style = MaterialTheme.typography.labelSmall, color = extra.subtle)
    }
}


/** The home folder as ~, so paths stay short. */
private fun shortPath(p: Path): String {
    val home = System.getProperty("user.home")
    val s = p.toString()
    return if (s.startsWith(home)) "~" + s.removePrefix(home) else s
}

private fun launcherBlurb(kind: LauncherKind) = when (kind) {
    LauncherKind.PRISM -> tr("Visual Pakku creates the instance and installs the pack. It's linked right away, so later changes go straight in.",
        "Visual Pakku legt die Instanz an und installiert das Pack. Sie ist gleich verknüpft, spätere Änderungen gehen direkt hinein.")
    LauncherKind.CURSEFORGE -> tr("Exports a CurseForge zip that you import in the app. Link the profile afterwards to keep it up to date.",
        "Exportiert eine CurseForge-Zip, die du in der App importierst. Verknüpfe das Profil danach, um es aktuell zu halten.")
    else -> tr("Opens the pack in the app as an .mrpack, and the app creates the profile. Link it afterwards to keep it up to date.",
        "Öffnet das Pack als .mrpack in der App, und die App legt das Profil an. Verknüpfe es danach, um es aktuell zu halten.")
}

@Composable
private fun packFacts(vm: LauncherExportViewModel): String = listOfNotNull(
    vm.pack.mcVersions.firstOrNull()?.let { "Minecraft $it" },
    vm.pack.loaders.firstOrNull()?.let { "${it.displayName} ${it.version}" },
    vm.pack.projectCount.takeIf { it > 0 }?.let { trn(it, "1 project", "$it projects", "1 Projekt", "$it Projekte") },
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
            FieldLabel(tr("Instance name", "Name der Instanz"))
            TextInput(s.name, vm::setName, placeholder = vm.pack.name)
            Text(tr("If the name is taken, a number is added.", "Ist der Name vergeben, kommt eine Zahl dazu."), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(s.keepLinked, vm::setKeepLinked, Modifier.size(28.dp))
                Column {
                    Text(tr("Link it to the pack", "Mit dem Pack verknüpfen"))
                    Text(tr("Visual Pakku keeps the instance up to date when the pack changes.", "Visual Pakku hält die Instanz aktuell, wenn sich das Pack ändert."),
                        style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
            }
            Steps(listOf(
                tr("A new instance with ${packFacts(vm)} is created in Prism.", "In Prism wird eine neue Instanz mit ${packFacts(vm)} angelegt."),
                tr("The pack's mods and configs are downloaded into it.", "Die Mods und Configs des Packs werden hineingeladen."),
                tr("Prism installs Minecraft and the loader on the first start.", "Prism installiert Minecraft und den Loader beim ersten Start."),
            ))
        }
        LauncherKind.CURSEFORGE -> Steps(listOf(
            tr("Visual Pakku exports the pack as a CurseForge zip.", "Visual Pakku exportiert das Pack als CurseForge-Zip."),
            tr("CurseForge opens. You import the zip there: Create Custom Profile → Import.", "CurseForge öffnet sich. Dort importierst du die Zip: Eigenes Profil erstellen → Importieren."),
            tr("Link the new profile to keep it up to date.", "Verknüpfe das neue Profil, um es aktuell zu halten."),
        ))
        else -> Steps(listOf(
            tr("Visual Pakku exports the pack as an .mrpack.", "Visual Pakku exportiert das Pack als .mrpack."),
            tr("${kind.displayName} opens. You import the file there as a new instance.", "${kind.displayName} öffnet sich. Dort importierst du die Datei als neue Instanz."),
            tr("Link the new profile to keep it up to date.", "Verknüpfe das neue Profil, um es aktuell zu halten."),
        ))
    }
    if (kind == LauncherKind.PRISM) TargetFolder(vm, s, kind, window) else SaveTo(vm, s, window)
    WizardActions {
        BlockButton(onClick = vm::start, enabled = s.targetFolder != null) {
            IconLabel(Icons.Download, if (kind == LauncherKind.PRISM) tr("Create instance", "Instanz anlegen") else tr("Export", "Exportieren"))
        }
    }
}

/** Where it goes: the detected folder (Prism's instances, or the exports folder for a file), or one the user picks. */
@Composable
private fun TargetFolder(vm: LauncherExportViewModel, s: LauncherExportState, kind: LauncherKind, window: java.awt.Frame?) {
    val extra = AppTheme.extra
    val prism = kind == LauncherKind.PRISM
    val pick = {
        FolderPicker.pick(if (prism) tr("Choose the instances folder", "Instanz-Ordner wählen") else tr("Choose where to save the file", "Speicherort für die Datei wählen"),
            window, s.customFolder ?: s.defaultFolder)?.let(vm::setCustomFolder)
    }
    FieldLabel(if (prism) tr("Instances folder", "Instanz-Ordner") else tr("Save the file to", "Datei speichern in"))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(s.useDetectedFolder, { on -> if (on) vm.setUseDetectedFolder(true) else if (s.customFolder != null) vm.setUseDetectedFolder(false) else pick() }, Modifier.size(28.dp))
        Column(Modifier.weight(1f)) {
            Text(if (prism) tr("Prism's own instances folder", "Prisms eigener Instanz-Ordner") else tr("Visual Pakku's exports folder", "Export-Ordner von Visual Pakku"))
            Text(s.defaultFolder?.let(::shortPath) ?: tr("Not found. Choose a folder.", "Nicht gefunden. Wähle einen Ordner."),
                style = MaterialTheme.typography.bodySmall, color = if (s.defaultFolder == null) extra.warning else extra.subtle)
        }
    }
    if (!s.useDetectedFolder || s.defaultFolder == null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(s.customFolder?.let(::shortPath) ?: tr("No folder chosen", "Kein Ordner gewählt"), Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall, color = if (s.customFolder == null) extra.subtle else MaterialTheme.colorScheme.onSurface)
        BlockButton(variant = BlockVariant.Secondary, onClick = { pick() }) { IconLabel(Icons.FolderOpen, tr("Choose …", "Wählen …")) }
    }
    if (prism && !s.useDetectedFolder) Text(tr("Prism only shows instances from its own instances folder (Settings → Folders). Pick that one if you changed it.",
        "Prism zeigt nur Instanzen aus seinem Instanz-Ordner (Einstellungen → Ordner). Wähle den, falls du ihn geändert hast."),
        style = MaterialTheme.typography.bodySmall, color = extra.subtle)
}

/** Where each launcher imports a file. */
private fun importPath(kind: LauncherKind) = when (kind) {
    LauncherKind.CURSEFORGE -> tr("Click Create Custom Profile, then Import.", "Klicke auf Eigenes Profil erstellen, dann auf Importieren.")
    else -> tr("Add a new instance and import it from a file.", "Füge eine neue Instanz hinzu und importiere sie aus einer Datei.")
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
    FieldLabel(tr("Save the file to", "Datei speichern in"))
    Row(Modifier.fillMaxWidth().panel().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AppIcon(Icons.FolderOpen, AppTheme.extra.muted, 16.dp)
        Text(s.targetFolder?.let(::shortPath) ?: tr("No folder chosen", "Kein Ordner gewählt"), Modifier.weight(1f), maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis)
        BlockButton(variant = BlockVariant.Secondary, onClick = {
            FolderPicker.pick(tr("Choose where to save the file", "Speicherort für die Datei wählen"), window, s.targetFolder)?.let(vm::setCustomFolder)
        }) { Text(tr("Change …", "Ändern …")) }
    }
}

/** A short numbered list of what happens. */
@Composable
private fun Steps(lines: List<String>) {
    val extra = AppTheme.extra
    Column(Modifier.fillMaxWidth().panel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tr("WHAT HAPPENS", "WAS PASSIERT"), style = MaterialTheme.typography.labelSmall, color = extra.muted)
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
            CenteredMessage(tr("That didn't work", "Das hat nicht geklappt"), run.message, Icons.CircleX)
            WizardActions { BlockButton(onClick = vm::start) { IconLabel(Icons.RotateCcw, tr("Try again", "Erneut versuchen")) } }
        }
        is ExportRun.Working -> Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(run.label, style = MaterialTheme.typography.titleMedium)
            val f = run.fraction
            if (f != null) LinearProgressIndicator(progress = { f.coerceIn(0f, 1f) }, modifier = Modifier.width(420.dp))
            else LinearProgressIndicator(Modifier.width(420.dp))
        }
        else -> LoadingState(tr("Starting …", "Starte …"))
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
                tr("${run.instance.name} is ready in Prism", "${run.instance.name} ist bereit in Prism"),
                buildString {
                    append(trn(r.written, "1 file installed.", "${r.written} files installed.", "1 Datei installiert.", "${r.written} Dateien installiert."))
                    if (run.linked) append(tr(" It's linked: changes to the pack go into it.", " Sie ist verknüpft: Änderungen am Pack gehen hinein."))
                    r.errors.forEach { append("\n• $it") }
                },
                Icons.CircleCheck,
            )
            if (run.manualLeft > 0) Row(Modifier.fillMaxWidth().panel().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppIcon(Icons.TriangleAlert, extra.warning, 18.dp)
                Text(trn(run.manualLeft, "1 file has to be downloaded in the browser (its author doesn't allow other apps).",
                    "${run.manualLeft} files have to be downloaded in the browser (their authors don't allow other apps).",
                    "1 Datei muss im Browser geladen werden (der Autor erlaubt keine anderen Apps).",
                    "${run.manualLeft} Dateien müssen im Browser geladen werden (die Autoren erlauben keine anderen Apps)."),
                    Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                BlockButton(onClick = { onFinishDownloads(run.instance) }) { Text(tr("Download them", "Herunterladen")) }
            }
            WizardActions(start = {
                TextLink(tr("Open folder", "Ordner öffnen"), { onReveal(run.instance.gameDir) }, Icons.FolderOpen)
            }) {
                BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { Text(tr("Done", "Fertig")) }
                BlockButton(onClick = { vm.launchers.launch(run.instance); onClose() }) { IconLabel(Icons.Play, tr("Play", "Spielen")) }
            }
        }
        is ExportRun.FileReady -> {
            val name = run.launcher.displayName
            val file = run.file.fileName.toString()
            CenteredMessage(
                tr("Now import it in $name", "Jetzt in $name importieren"),
                tr("$file is ready. $name can't take it from Visual Pakku directly, so add it there yourself:", "$file ist fertig. $name kann es nicht direkt von Visual Pakku übernehmen, füge es dort selbst hinzu:"),
                Icons.CircleCheck,
            )
            Column(Modifier.fillMaxWidth().panel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val running = rememberLauncherState(run.launcher) == LauncherState.RUNNING
                GuideStep(1, tr("Open $name.", "Öffne $name."), if (running) tr("It's running.", "Läuft bereits.") else null) {
                    BlockButton(variant = BlockVariant.Secondary, onClick = { vm.launchers.open(run.launcher) }) { IconLabel(Icons.ExternalLink, tr("Open $name", "$name öffnen")) }
                }
                GuideStep(2, importPath(run.launcher))
                GuideStep(3, tr("Choose $file.", "Wähle $file."), run.file.parent.let(::shortPath)) {
                    BlockButton(variant = BlockVariant.Secondary, onClick = { onReveal(run.file.parent) }) { IconLabel(Icons.FolderOpen, tr("Show file", "Datei zeigen")) }
                }
                GuideStep(4, tr("Once the import is done, press Next: Visual Pakku finds the new instance and links it, so it stays up to date.",
                    "Ist der Import fertig, drücke Weiter: Visual Pakku findet die neue Instanz und verknüpft sie, damit sie aktuell bleibt."))
            }
            if (run.search == InstanceSearch.NotFound) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WarningText(tr("No new instance in $name yet. Finish the import there, then press Next again.",
                    "Noch keine neue Instanz in $name. Schließe den Import dort ab, dann drücke erneut Weiter."), modifier = Modifier.weight(1f))
                TextLink(tr("Choose it myself…", "Selbst auswählen…"), { onClose(); onLinkExisting() })
            }
            WizardActions(start = {
                TextLink(tr("Skip", "Überspringen"), onClose)
            }) {
                val searching = run.search == InstanceSearch.Searching
                BlockButton(onClick = vm::findNewInstance, enabled = !searching) {
                    if (searching) IconLabel(Icons.LoaderCircle, tr("Looking …", "Suche …"))
                    else IconLabel(Icons.ArrowRight, tr("Next", "Weiter"))
                }
            }
        }
        is ExportRun.Linked -> {
            val inst = run.instance
            CenteredMessage(
                tr("${inst.name} is linked", "${inst.name} ist verknüpft"),
                tr("Found in ${inst.launcher.displayName}. Visual Pakku keeps it up to date when the pack changes.",
                    "In ${inst.launcher.displayName} gefunden. Visual Pakku hält sie aktuell, wenn sich das Pack ändert."),
                Icons.CircleCheck,
            )
            WizardActions(start = {
                TextLink(tr("Open folder", "Ordner öffnen"), { onReveal(inst.gameDir) }, Icons.FolderOpen)
            }) {
                BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { Text(tr("Done", "Fertig")) }
                BlockButton(onClick = { vm.launchers.launch(inst); onClose() }) {
                    IconLabel(Icons.Play, if (vm.launchers.info(inst.launcher).canLaunchInstance) tr("Play", "Spielen") else tr("Open ${inst.launcher.displayName}", "${inst.launcher.displayName} öffnen"))
                }
            }
        }
        else -> {}
    }
}
