package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.model.PackTarget
import dev.visualpakku.desktop.state.ImportStep
import dev.visualpakku.desktop.state.ImportViewModel
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import java.awt.Frame

@Composable
fun ImportScreen(vm: ImportViewModel, window: Frame?, onClose: () -> Unit, onOpenPakkuFolder: () -> Unit) {
    val step by vm.step.collectAsState()
    val index = when (step) {
        ImportStep.ChooseSource -> 0
        is ImportStep.ChooseInstance, is ImportStep.ChooseRepo -> 1
        is ImportStep.Analyzing, is ImportStep.Failed -> 1
        is ImportStep.Preview -> 2
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 28.dp, vertical = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackLink("Abbrechen", onClose)
            Spacer(Modifier.width(8.dp))
            Text("Pack importieren", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.weight(1f))
            Stepper(listOf("Quelle", "Auswahl", "Vorschau"), index)
        }
        Spacer(Modifier.height(20.dp))

        when (val s = step) {
            ImportStep.ChooseSource -> SourceChoice(vm, window, onOpenPakkuFolder)
            is ImportStep.ChooseInstance -> Column {
                TargetChoice(vm)
                Spacer(Modifier.height(12.dp))
                if (s.instances == null) Text("Suche Instanzen …", color = AppTheme.extra.muted)
                else InstanceList(
                    s.instances, "Aus welcher Instanz soll das Pack entstehen?", null, null, window,
                    onPickFolder = vm::pickInstanceFolder, onSelect = vm::analyzeInstance,
                )
            }
            is ImportStep.ChooseRepo -> RepoChoice(vm, s.repos)
            is ImportStep.Analyzing -> Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(s.label, color = AppTheme.extra.muted)
            }
            is ImportStep.Failed -> CenteredMessage("Import nicht möglich", s.message) {
                OutlinedButton(modifier = Modifier.hoverScale(1.03f), onClick = vm::back) { Text("Zurück") }
            }
            is ImportStep.Preview -> PreviewStep(vm, s, window)
        }
    }
}

@Composable
private fun Stepper(steps: List<String>, current: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        steps.forEachIndexed { i, label ->
            val active = i <= current
            val color = if (active) MaterialTheme.colorScheme.primary else AppTheme.extra.subtle
            Box(
                Modifier.size(22.dp).clip(CircleShape)
                    .background(if (i == current) color.copy(alpha = 0.22f) else MaterialTheme.colorScheme.background)
                    .border(1.dp, color, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Text("${i + 1}", style = MaterialTheme.typography.labelSmall, color = color) }
            Text(label, style = MaterialTheme.typography.labelMedium, color = color)
            if (i < steps.lastIndex) Box(Modifier.width(18.dp).height(1.dp).background(AppTheme.extra.subtle.copy(alpha = 0.4f)))
        }
    }
}

@Composable
private fun SourceChoice(vm: ImportViewModel, window: Frame?, onOpenPakkuFolder: () -> Unit) {
    Column(Modifier.widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SourceCard(
            Icons.Monitor,
            "Aus einer Launcher-Instanz",
            "Prism, CurseForge, GDLauncher, Modrinth App oder ein Ordner. Mods werden per Prüfsumme auf Modrinth erkannt, unbekannte Dateien bleiben als lokale Dateien erhalten.",
            onClick = vm::chooseInstanceSource,
        )
        SourceCard(
            Icons.FilePlus,
            "Aus einer Modpack-Datei",
            "Eine .mrpack-Datei oder ein CurseForge-Modpack (.zip)" +
                if (vm.hasCurseForgeKey) "." else ". CurseForge-Zips brauchen einen API-Key.",
            onClick = { FolderPicker.pickFile("Modpack-Datei wählen", window, setOf("mrpack", "zip"))?.let(vm::analyzeFile) },
        )
        SourceCard(
            Icons.Link2,
            "Von GitHub klonen",
            if (vm.canClone) "Ein Pakku-Pack aus einem deiner GitHub-Repos holen. Danach ist es direkt mit dem Repo verknüpft."
            else "Zuerst in den Einstellungen mit GitHub anmelden.",
            onClick = { if (vm.canClone) vm.chooseGitHubSource() },
        )
        SourceCard(
            Icons.FolderOpen,
            "Bestehenden Pakku-Ordner öffnen",
            "Ein Ordner mit pakku.json und pakku-lock.json wird direkt übernommen, ohne Kopie.",
            onClick = onOpenPakkuFolder,
        )
    }
}

@Composable
private fun SourceCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().hoverScale(1.01f).clip(MaterialTheme.shapes.large).background(AppTheme.extra.card)
            .clickable(onClick = onClick).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)),
            contentAlignment = Alignment.Center,
        ) { AppIcon(icon, MaterialTheme.colorScheme.primary, 22.dp) }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(body, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
        }
        AppIcon(Icons.ChevronRight, MaterialTheme.colorScheme.primary, 20.dp)
    }
}

@Composable
private fun TargetChoice(vm: ImportViewModel) {
    val target by vm.target.collectAsState()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FieldLabel("Mods erkennen über")
        Segmented(
            listOf(PackTarget.MODRINTH, PackTarget.MULTIPLATFORM), target, { it.displayName }, vm::setTarget,
            enabled = { !it.needsCurseForgeKey || vm.hasCurseForgeKey },
        )
    }
}

@Composable
private fun PreviewStep(vm: ImportViewModel, s: ImportStep.Preview, window: Frame?) {
    val p = s.preview
    val extra = AppTheme.extra
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        // left: settings
        Column(Modifier.width(380.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(p.sourceLabel, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                p.mcVersion?.let { Pill("Minecraft $it", MaterialTheme.colorScheme.onSurface) }
                p.loader?.let { Pill("${it.displayName} ${it.version}".trim(), MaterialTheme.colorScheme.primary) }
                Pill(p.target.displayName, extra.muted)
            }
            FieldLabel("Name")
            TextInput(s.name, vm::setName)
            FieldLabel("Speicherort")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.parentDir.resolve(s.folderName.ifBlank { "…" }).toString(), Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
                TextButton(onClick = { FolderPicker.pick("Speicherort wählen", window, s.parentDir)?.let(vm::setParentDir) }) { Text("Ändern …") }
            }
            TextInput(s.folderName, vm::setFolderName)

            if (p.folders.isNotEmpty()) {
                FieldLabel("Ordner übernehmen")
                p.folders.forEach { f ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(f.name in s.folders, { vm.toggleFolder(f.name) }, Modifier.size(28.dp))
                        Text("${f.name}/", Modifier.weight(1f))
                        Text(if (f.fileCount == 1) "1 Datei" else "${f.fileCount} Dateien", style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    }
                }
            }
            if (p.overrideFiles > 0) {
                Text("${p.overrideFiles} Dateien aus den Overrides (Configs, Skripte) werden übernommen.",
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
            p.warnings.forEach { WarningText(it) }
            s.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }

            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = vm::back) { Text("Zurück") }
                Spacer(Modifier.width(8.dp))
                Button(modifier = Modifier.hoverScale(1.03f), onClick = vm::import, enabled = !s.importing && s.name.isNotBlank() && s.folderName.isNotBlank()) {
                    if (s.importing) { CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                    Text("Pack anlegen")
                }
            }
        }

        // right: what was found
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill("${p.recognized.size} erkannt", MaterialTheme.colorScheme.secondary, filled = true)
                if (p.localFiles.isNotEmpty()) Pill("${p.localFiles.size} lokal", extra.warning, filled = true)
            }
            Spacer(Modifier.height(10.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(p.recognized, key = { "r:" + it.name + it.fileName }) { r ->
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.card).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(r.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(r.fileName ?: "", style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        r.platforms.sortedBy { it.ordinal }.forEach { Box(Modifier.padding(start = 4.dp)) { PlatformBadge(it) } }
                        Spacer(Modifier.width(6.dp))
                        SideChip(r.side)
                    }
                }
                if (p.localFiles.isNotEmpty()) item(key = "local-header") {
                    Text("Nicht erkannt: wird als lokale Datei übernommen", style = MaterialTheme.typography.labelMedium,
                        color = extra.muted, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
                }
                items(p.localFiles, key = { "l:$it" }) { f ->
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.card).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(f.substringAfterLast('/'), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Pill("Lokal", extra.muted, filled = true)
                    }
                }
            }
        }
    }
}


@Composable
private fun RepoChoice(vm: ImportViewModel, repos: List<dev.visualpakku.core.git.GitHubRepo>?) {
    val extra = AppTheme.extra
    if (repos == null) {
        Text("Lade Repos …", color = extra.muted); return
    }
    LazyColumn(Modifier.widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(repos, key = { it.fullName }) { repo ->
            Row(
                Modifier.fillMaxWidth().hoverScale(1.008f).clip(MaterialTheme.shapes.large).background(extra.card)
                    .clickable { vm.cloneRepo(repo) }.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(repo.fullName, fontWeight = FontWeight.Medium)
                    repo.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                if (repo.isPrivate) Pill("privat", extra.muted)
                Spacer(Modifier.width(6.dp))
                AppIcon(Icons.ChevronRight, extra.muted)
            }
        }
    }
}
