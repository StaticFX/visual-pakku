package dev.visualpakku.desktop.ui

import androidx.compose.material3.CircularProgressIndicator
import dev.visualpakku.desktop.i18n.trn

import dev.visualpakku.desktop.i18n.tr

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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.focusRequester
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
fun ImportScreen(vm: ImportViewModel, window: Frame?, onClose: () -> Unit, onOpenPakkuFolder: () -> Unit, onNewPack: () -> Unit = {}) {
    val step by vm.step.collectAsState()
    val index = when (step) {
        ImportStep.ChooseSource -> 0
        is ImportStep.ChooseInstance, is ImportStep.ChooseRepo, is ImportStep.SearchModpacks, is ImportStep.ChooseModpackVersion -> 1
        is ImportStep.Analyzing, is ImportStep.Failed -> 1
        is ImportStep.Preview -> 2
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 28.dp, vertical = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Fixed slots on every step, so title and stepper never move.
            Box(Modifier.widthIn(min = 110.dp)) {
                if (vm.canGoBack) BackLink(tr("Back", "Zurück"), vm::back) else BackLink(tr("Home", "Start"), onClose)
            }
            Text(tr("Create or import a pack", "Pack erstellen oder importieren"), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.weight(1f))
            Stepper(listOf(tr("Source", "Quelle"), tr("Selection", "Auswahl"), tr("Preview", "Vorschau")), index, onStep = { if (it == 0) vm.toSource() else if (it < index) vm.back() })
            Spacer(Modifier.width(12.dp))
            TextButton(onClick = onClose) { Text(tr("Cancel", "Abbrechen")) }
        }
        Spacer(Modifier.height(20.dp))

        when (val s = step) {
            ImportStep.ChooseSource -> SourceChoice(vm, window, onOpenPakkuFolder, onNewPack)
            is ImportStep.ChooseInstance -> Column {
                TargetChoice(vm)
                Spacer(Modifier.height(12.dp))
                if (s.instances == null) Text(tr("Looking for instances …", "Suche Instanzen …"), color = AppTheme.extra.muted)
                else InstanceList(
                    s.instances, tr("Which instance should the pack be created from?", "Aus welcher Instanz soll das Pack entstehen?"), null, null, window,
                    onPickFolder = vm::pickInstanceFolder, onSelect = vm::analyzeInstance,
                )
            }
            is ImportStep.ChooseRepo -> RepoChoice(vm, s.repos)
            is ImportStep.SearchModpacks -> ModpackSearch(vm, s)
            is ImportStep.ChooseModpackVersion -> ModpackVersions(vm, s)
            is ImportStep.Analyzing -> Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(s.label, color = AppTheme.extra.muted)
            }
            is ImportStep.Failed -> CenteredMessage(tr("Import not possible", "Import nicht möglich"), s.message) {
                BlockButton(variant = BlockVariant.Secondary, onClick = vm::back) { Text(tr("Back", "Zurück")) }
            }
            is ImportStep.Preview -> PreviewStep(vm, s, window)
        }
    }
}

@Composable
internal fun Stepper(steps: List<String>, current: Int, onStep: (Int) -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        steps.forEachIndexed { i, label ->
            val active = i <= current
            val color = if (active) MaterialTheme.colorScheme.primary else AppTheme.extra.subtle
            // Finished steps can be clicked to go back.
            Row(
                Modifier.clip(MaterialTheme.shapes.small).then(if (i < current) Modifier.hoverScale(1.05f).clickable { onStep(i) } else Modifier).padding(2.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
            Box(
                Modifier.size(22.dp).clip(CircleShape)
                    .background(if (i == current) color.copy(alpha = 0.22f) else MaterialTheme.colorScheme.background)
                    .border(1.dp, color, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                // trimmed line height: the digit sits in the optical center of the circle
                Text("${i + 1}", color = color, style = MaterialTheme.typography.labelSmall.copy(
                    lineHeight = MaterialTheme.typography.labelSmall.fontSize,
                    lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
                        androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center, androidx.compose.ui.text.style.LineHeightStyle.Trim.Both),
                ))
            }
            Text(label, style = MaterialTheme.typography.labelMedium, color = color)
            }
            if (i < steps.lastIndex) Box(Modifier.width(18.dp).height(1.dp).background(AppTheme.extra.subtle.copy(alpha = 0.4f)))
        }
    }
}

@Composable
private fun SourceChoice(vm: ImportViewModel, window: Frame?, onOpenPakkuFolder: () -> Unit, onNewPack: () -> Unit) {
    Column(Modifier.centered(860.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        SourceGroup(tr("Start fresh", "Neu anfangen")) {
            SourceCard(Icons.Plus, tr("New empty pack", "Neues leeres Pack"),
                tr("Pick Minecraft version, loader and platform.", "Minecraft-Version, Loader und Plattform wählen."), onClick = onNewPack)
        }
        SourceGroup(tr("From the internet", "Aus dem Internet")) {
            SourceCard(Icons.Search, tr("Search modpacks", "Modpacks suchen"),
                if (vm.hasCurseForgeKey) tr("Modrinth and CurseForge.", "Modrinth und CurseForge.")
                else tr("Modrinth. CurseForge with an API key.", "Modrinth. CurseForge mit API-Key."),
                onClick = vm::chooseModpackSearch)
            SourceCard(Icons.Link2, tr("Clone from GitHub", "Von GitHub klonen"),
                tr("From a link someone shared, or one of your repos.", "Per geteiltem Link oder aus deinen Repos."),
                enabled = vm.canClone, onClick = vm::chooseGitHubSource)
        }
        SourceGroup(tr("From your computer", "Von deinem Computer")) {
            SourceCard(Icons.Monitor, tr("Launcher instance", "Launcher-Instanz"),
                tr("Prism, CurseForge, GDLauncher, Modrinth App.", "Prism, CurseForge, GDLauncher, Modrinth App."), onClick = vm::chooseInstanceSource)
            SourceCard(Icons.FilePlus, tr("Modpack file", "Modpack-Datei"),
                tr(".mrpack or CurseForge .zip", ".mrpack oder CurseForge-.zip"),
                onClick = { FolderPicker.pickFile(tr("Choose modpack file", "Modpack-Datei wählen"), window, setOf("mrpack", "zip"))?.let(vm::analyzeFile) })
            SourceCard(Icons.FolderOpen, tr("Pakku folder", "Pakku-Ordner"),
                tr("Open an existing pack as is.", "Ein bestehendes Pack direkt öffnen."), onClick = onOpenPakkuFolder)
        }
    }
}

/** A labelled row of source tiles. */
@Composable
private fun SourceGroup(title: String, content: @Composable RowScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.muted)
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun RowScope.SourceCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String, enabled: Boolean = true, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f).fillMaxHeight().then(if (enabled) Modifier.hoverScale(1.02f) else Modifier)
            .clip(MaterialTheme.shapes.large).background(AppTheme.extra.card)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // disabled: dim icon and title only; the hint stays readable (it says what to do)
        Box(
            Modifier.alpha(if (enabled) 1f else 0.45f).size(38.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)),
            contentAlignment = Alignment.Center,
        ) { AppIcon(icon, MaterialTheme.colorScheme.primary, 20.dp) }
        Text(title, fontWeight = FontWeight.SemiBold, modifier = Modifier.alpha(if (enabled) 1f else 0.45f))
        Text(body, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
    }
}

@Composable
private fun TargetChoice(vm: ImportViewModel) {
    val target by vm.target.collectAsState()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FieldLabel(tr("Recognize mods via", "Mods erkennen über"))
        Segmented(
            listOf(PackTarget.MODRINTH, PackTarget.MULTIPLATFORM), target, { it.displayName }, vm::setTarget,
            enabled = { !it.needsCurseForgeKey || vm.hasCurseForgeKey },
        )
    }
}

@Composable
private fun PreviewStep(vm: ImportViewModel, s: ImportStep.Preview, window: Frame?) {
    val metadata = LocalMetadata.current
    val icons by produceState(emptyMap<String, String?>(), s.preview.token) {
        val ids = s.preview.recognized.mapNotNull { it.platformIds[dev.visualpakku.core.model.Platform.MODRINTH] }
        if (metadata != null && ids.isNotEmpty()) value = metadata.projectIcons(ids)
    }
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
            FieldLabel(tr("Name", "Name"))
            TextInput(s.name, vm::setName)
            FieldLabel(tr("Folder name", "Ordnername"))
            TextInput(s.folderName, vm::setFolderName)
            FieldLabel(tr("Location", "Speicherort"))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.parentDir.resolve(s.folderName.ifBlank { "…" }).toString(), Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = { FolderPicker.pick(tr("Choose location", "Speicherort wählen"), window, s.parentDir)?.let(vm::setParentDir) }) { Text(tr("Change …", "Ändern …")) }
            }

            if (p.folders.isNotEmpty()) {
                FieldLabel(tr("Take over folders", "Ordner übernehmen"))
                p.folders.forEach { f ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(f.name in s.folders, { vm.toggleFolder(f.name) }, Modifier.size(28.dp))
                        Text("${f.name}/", Modifier.weight(1f))
                        Text(trn(f.fileCount, "1 file", "${f.fileCount} files", "1 Datei", "${f.fileCount} Dateien"), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    }
                }
            }
            if (p.overrideFiles > 0) {
                Text(tr("${p.overrideFiles} files from the overrides (configs, scripts) are taken over.", "${p.overrideFiles} Dateien aus den Overrides (Configs, Skripte) werden übernommen."),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
            p.warnings.forEach { WarningText(it) }
            s.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }

            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                BlockButton(onClick = vm::import, enabled = !s.importing && s.name.isNotBlank() && s.folderName.isNotBlank()) {
                    if (s.importing) { CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                    Text(tr("Create pack", "Pack anlegen"))
                }
            }
        }

        // right: what was found
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill(tr("${p.recognized.size} recognized", "${p.recognized.size} erkannt"), MaterialTheme.colorScheme.secondary, filled = true)
                if (p.localFiles.isNotEmpty()) Pill(tr("${p.localFiles.size} local", "${p.localFiles.size} lokal"), extra.warning, filled = true)
            }
            Spacer(Modifier.height(10.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                if (p.curseForgeOnly.isNotEmpty()) item(key = "cf-only") {
                    CurseForgeOnly(p.curseForgeOnly, s.curseForgeAutomatic, s.collected, vm::setCurseForgeAutomatic, LocalOpenUrl.current)
                }
                items(p.recognized, key = { "r:" + it.name + it.fileName }) { r ->
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.card).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ProjectIcon(r.platformIds[dev.visualpakku.core.model.Platform.MODRINTH]?.let { icons[it] }, r.name, 30.dp, 7.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(r.fileName ?: "", style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Box(Modifier.padding(start = 4.dp)) { OriginBadges(r.platforms.sortedBy { it.ordinal }.map(dev.visualpakku.core.model.Origin::of)) }
                        Spacer(Modifier.width(6.dp))
                        // fixed slot: badges to the left line up whatever the side label says
                        Box(Modifier.width(112.dp), contentAlignment = Alignment.CenterEnd) { SideChip(r.side) }
                    }
                }
                if (p.localFiles.isNotEmpty()) item(key = "local-header") {
                    Text(tr("Not recognized: kept as a local file", "Nicht erkannt: wird als lokale Datei übernommen"), style = MaterialTheme.typography.labelMedium,
                        color = extra.muted, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
                }
                items(p.localFiles, key = { "l:$it" }) { f ->
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.card).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(f.substringAfterLast('/'), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        OriginBadge(dev.visualpakku.core.model.Origin.LOCAL_FILE)
                    }
                }
            }
        }
    }
}


@Composable
private fun RepoChoice(vm: ImportViewModel, repos: List<dev.visualpakku.core.git.GitHubRepo>?) {
    val extra = AppTheme.extra
    var link by remember { mutableStateOf("") }
    var linkError by remember { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.centered(760.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // A link someone shared with you; public repos work without signing in.
        item(key = "link") {
            Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldLabel(tr("Repository link", "Repo-Link"))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextInput(link, { link = it; linkError = null }, Modifier.weight(1f), placeholder = "https://github.com/owner/pack")
                    BlockButton(enabled = link.isNotBlank(), onClick = { linkError = vm.cloneLink(link) }) { IconLabel(Icons.Download, tr("Clone", "Klonen")) }
                }
                linkError?.let { WarningText(it, color = MaterialTheme.colorScheme.error) }
                Text(tr("Got a link from a friend? Paste it here. Private repos need you to be signed in and invited.",
                    "Link von jemandem bekommen? Hier einfügen. Für private Repos musst du angemeldet und eingeladen sein."),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
        item(key = "mine") {
            Text(tr("YOUR REPOSITORIES", "DEINE REPOS"), style = MaterialTheme.typography.labelSmall, color = extra.muted, modifier = Modifier.padding(top = 4.dp))
        }
        if (repos == null) item(key = "loading") { Text(tr("Loading repos …", "Lade Repos …"), color = extra.muted) }
        else if (repos.isEmpty()) item(key = "none") {
            Text(if (vm.signedIn) tr("No repositories found.", "Keine Repos gefunden.") else tr("Sign in with GitHub (Settings) to see your repositories.", "Mit GitHub anmelden (Einstellungen), um deine Repos zu sehen."),
                style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        }
        items(repos.orEmpty(), key = { it.fullName }) { repo ->
            Row(
                Modifier.fillMaxWidth().hoverScale(1.008f).clip(MaterialTheme.shapes.large).background(extra.card)
                    .clickable { vm.cloneRepo(repo) }.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(repo.fullName, fontWeight = FontWeight.Medium)
                    repo.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                if (repo.isPrivate) Pill(tr("private", "privat"), extra.muted)
                Spacer(Modifier.width(6.dp))
                AppIcon(Icons.ChevronRight, extra.muted)
            }
        }
    }
}


@Composable
private fun ModpackSearch(vm: ImportViewModel, s: ImportStep.SearchModpacks) {
    val extra = AppTheme.extra
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(Modifier.centered(900.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SearchField(s.query, vm::searchModpacks, tr("Search modpacks …", "Modpacks suchen …"),
                Modifier.weight(1f).focusRequester(focus), leadingIcon = Icons.Search)
            vm.modpackPlatforms.sortedBy { it.ordinal }.forEach { PlatformBadge(it) }
        }
        if (!vm.hasCurseForgeKey) Text(
            tr("Showing Modrinth only. Add a CurseForge API key in Settings to search CurseForge too.",
                "Nur Modrinth. Mit einem CurseForge-API-Key (Einstellungen) wird auch CurseForge durchsucht."),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle,
        )
        s.error?.let { WarningText(it) }
        when (val hits = s.hits) {
            null -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else -> if (hits.isEmpty()) Text(tr("No modpacks found.", "Keine Modpacks gefunden."), color = extra.muted)
            else LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(hits, key = { it.key }) { hit ->
                    SearchResultCard(hit, Modifier.animateItem(), onClick = { vm.pickModpack(hit) }) {
                        BlockButton(variant = BlockVariant.Secondary, onClick = { vm.pickModpack(hit) }) { IconLabel(Icons.ChevronRight, tr("Versions", "Versionen")) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModpackVersions(vm: ImportViewModel, s: ImportStep.ChooseModpackVersion) {
    val extra = AppTheme.extra
    var stableOnly by remember { mutableStateOf(true) }
    Column(Modifier.centered(900.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ProjectIcon(s.pack.iconUrl, s.pack.name, 44.dp, 10.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(s.pack.name, style = MaterialTheme.typography.titleLarge)
                Text(tr("Pick the version to import", "Wähle die Version zum Importieren"), color = extra.muted)
            }
            TextButton(onClick = vm::back) { Text(tr("Other modpack", "Anderes Modpack")) }
        }
        s.error?.let { WarningText(it) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(stableOnly, { stableOnly = it }, Modifier.size(28.dp))
            Text(tr("Stable versions only", "Nur stabile Versionen"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
        when (val versions = s.versions) {
            null -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(versions.filter { !stableOnly || it.releaseType == "release" }, key = { it.id }) { v ->
                    Row(
                        Modifier.fillMaxWidth().hoverScale(1.004f).clip(MaterialTheme.shapes.medium).background(extra.card)
                            .clickable { vm.pickModpackVersion(s.pack, v) }.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(v.versionNumber, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        // fixed, left-aligned columns so each chip type lines up from row to row
                        Box(Modifier.width(60.dp)) { if (v.releaseType != "release") Pill(v.releaseType, extra.warning, filled = true) }
                        Box(Modifier.width(110.dp)) { PlatformBadge(v.platform) }
                        Box(Modifier.width(120.dp)) { v.gameVersions.lastOrNull()?.let { Pill(tr("Minecraft $it", "Minecraft $it"), MaterialTheme.colorScheme.onSurface) } }
                        Box(Modifier.width(90.dp)) { v.loaders.firstOrNull()?.let { Pill(dev.visualpakku.core.model.Loader(it, "").displayName, MaterialTheme.colorScheme.primary) } }
                        Text(v.published.take(10), style = MaterialTheme.typography.bodySmall, color = extra.subtle, modifier = Modifier.width(76.dp))
                        BlockButton(variant = BlockVariant.Secondary, onClick = { vm.pickModpackVersion(s.pack, v) }) { IconLabel(Icons.Download, tr("Import", "Importieren")) }
                    }
                }
            }
        }
    }
}

private fun compactCount(n: Long): String = when {
    n >= 1_000_000 -> "%.1fM".format(n / 1_000_000.0)
    n >= 1_000 -> "%.0fk".format(n / 1_000.0)
    else -> n.toString()
}

/**
 * Files of a CurseForge modpack that only CurseForge has. Without a key we can't see whether their
 * authors allow other apps, so the user decides: browser download (Prism-style) or automatic.
 */
@Composable
internal fun CurseForgeOnly(
    files: List<dev.visualpakku.core.curseforge.BlockedFile>, automatic: Boolean, collected: Set<String>,
    onAutomatic: (Boolean) -> Unit, onOpenUrl: (String) -> Unit,
) {
    val extra = AppTheme.extra
    Column(
        Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(MaterialTheme.shapes.medium)
            .background(extra.warning.copy(alpha = 0.08f)).border(1.dp, extra.warning.copy(alpha = 0.4f), MaterialTheme.shapes.medium)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(trn(files.size, "1 file is only on CurseForge", "${files.size} files are only on CurseForge",
            "1 Datei gibt es nur auf CurseForge", "${files.size} Dateien gibt es nur auf CurseForge"), fontWeight = FontWeight.SemiBold)
        Text(
            tr("Without a CurseForge key Visual Pakku can't see whether their authors allow downloads through other apps. Choose how they get into the pack:",
                "Ohne CurseForge-Key sieht Visual Pakku nicht, ob die Autoren Downloads über andere Apps erlauben. Wähle, wie sie ins Pack kommen:"),
            style = MaterialTheme.typography.bodySmall, color = extra.muted,
        )
        Segmented(listOf(false, true), automatic, { if (it) tr("Download automatically", "Automatisch laden") else tr("Download in the browser", "Im Browser laden") }, onAutomatic)
        if (automatic) {
            Text(tr("The files are taken from CurseForge's CDN and added to the pack as local files.",
                "Die Dateien werden von CurseForges CDN geladen und als lokale Dateien ins Pack übernommen."),
                style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("${collected.size} of ${files.size} downloaded. Files still missing are left out of the pack.",
                    "${collected.size} von ${files.size} heruntergeladen. Fehlende Dateien bleiben draußen."),
                    style = MaterialTheme.typography.bodySmall, color = extra.subtle, modifier = Modifier.weight(1f))
                BlockButton(onClick = { files.filter { it.fileName !in collected }.map { it.pageUrl }.distinct().forEach(onOpenUrl) }, enabled = collected.size < files.size) {
                    IconLabel(Icons.ExternalLink, tr("Open all", "Alle öffnen"))
                }
            }
        }
        files.forEach { f ->
            // one row height in every state (button, "Downloaded", or nothing)
            Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(f.fileName, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                when {
                    automatic -> Unit
                    f.fileName in collected -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 14.dp)
                        Text(tr("Downloaded", "Geladen"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    else -> TextButton(onClick = { onOpenUrl(f.pageUrl) }) { IconLabel(Icons.ExternalLink, tr("Open", "Öffnen")) }
                }
            }
        }
        if (!automatic && collected.size < files.size) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
            Text(tr("Watching your Downloads folder …", "Beobachte deinen Downloads-Ordner …"), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        }
    }
}
