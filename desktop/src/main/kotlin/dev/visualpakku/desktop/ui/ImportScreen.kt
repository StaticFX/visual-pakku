package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import dev.visualpakku.desktop.i18n.trn

import dev.visualpakku.desktop.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import dev.visualpakku.core.curseforge.BlockedFile
import dev.visualpakku.core.git.GitHubRepo
import dev.visualpakku.core.model.Loader
import dev.visualpakku.core.model.Origin
import dev.visualpakku.core.model.Platform

@Composable
fun ImportScreen(vm: ImportViewModel, window: Frame?, onClose: () -> Unit, onOpenPakkuFolder: () -> Unit, onNewPack: () -> Unit = {}) {
    val step by vm.step.collectAsState()
    val index = when (step) {
        ImportStep.ChooseSource -> 0
        is ImportStep.ChooseInstance, is ImportStep.ChooseRepo, is ImportStep.SearchModpacks, is ImportStep.ChooseModpackVersion -> 1
        is ImportStep.Analyzing, is ImportStep.Failed -> 1
        is ImportStep.Preview -> 2
    }

    WizardScreen(
        title = S.createImportPack,
        steps = listOf(S.sourceQuelle, S.selection, S.preview), step = index,
        backLabel = if (vm.canGoBack) S.back else S.home,
        onBack = { if (vm.canGoBack) vm.back() else onClose() },
        onCancel = onClose,
        onStep = { if (it == 0) vm.toSource() else if (it < index) vm.back() },
    ) {
        when (val s = step) {
            ImportStep.ChooseSource -> SourceChoice(vm, window, onOpenPakkuFolder, onNewPack)
            is ImportStep.ChooseInstance -> Column {
                TargetChoice(vm)
                Spacer(Modifier.height(12.dp))
                if (s.instances == null) Text(S.lookingInstances, color = AppTheme.extra.muted)
                else InstanceList(
                    s.instances, S.whichInstanceShould, null, null, window,
                    onPickFolder = vm::pickInstanceFolder, onSelect = vm::analyzeInstance,
                )
            }
            is ImportStep.ChooseRepo -> RepoChoice(vm, s.repos)
            is ImportStep.SearchModpacks -> ModpackSearch(vm, s)
            is ImportStep.ChooseModpackVersion -> ModpackVersions(vm, s)
            is ImportStep.Analyzing -> LoadingState(s.label)
            is ImportStep.Failed -> CenteredMessage(S.importNot, s.message) {
                BlockButton(variant = BlockVariant.Secondary, onClick = vm::back) { Text(S.back) }
            }
            is ImportStep.Preview -> PreviewStep(vm, s, window)
        }
    }
}

@Composable
private fun SourceChoice(vm: ImportViewModel, window: Frame?, onOpenPakkuFolder: () -> Unit, onNewPack: () -> Unit) {
    Column(Modifier.centered(860.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        SourceGroup(S.startFresh) {
            SourceCard(Icons.Plus, S.newEmpty,
                S.pickMinecraft, onClick = onNewPack)
        }
        SourceGroup(S.fromInternet) {
            SourceCard(Icons.Search, S.searchModpacks,
                if (vm.hasCurseForgeKey) S.modrinthCurseForge
                else S.modrinthCurseForgeAPI,
                onClick = vm::chooseModpackSearch)
            SourceCard(Icons.Link2, S.downloadFrom,
                S.fromShared,
                enabled = vm.canClone, onClick = vm::chooseGitHubSource)
        }
        SourceGroup(S.fromComputer) {
            SourceCard(Icons.Monitor, S.launcherInstance,
                S.prism, onClick = vm::chooseInstanceSource)
            SourceCard(Icons.FilePlus, S.modpackFile,
                S.mrpack,
                onClick = { FolderPicker.pickFile(S.chooseModpack, window, setOf("mrpack", "zip"))?.let(vm::analyzeFile) })
            SourceCard(Icons.FolderOpen, S.pakku,
                S.openExistingPack, onClick = onOpenPakkuFolder)
        }
    }
}

/** A labelled row of source tiles. */
@Composable
private fun SourceGroup(title: String, content: @Composable RowScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(title)
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun RowScope.SourceCard(icon: ImageVector, title: String, body: String, enabled: Boolean = true, onClick: () -> Unit) {
    // disabled: a flat card with no hover, as nothing happens on click
    SurfaceCard(Modifier.weight(1f).fillMaxHeight(), onClick = if (enabled) onClick else null) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // disabled: dim icon and title only; the hint stays readable (it says what to do)
            Box(
                Modifier.alpha(if (enabled) 1f else 0.45f).size(38.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center,
            ) { AppIcon(icon, MaterialTheme.colorScheme.primary, 20.dp) }
            Text(title, fontWeight = FontWeight.SemiBold, modifier = Modifier.alpha(if (enabled) 1f else 0.45f))
            Text(body, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
        }
    }
}

@Composable
private fun TargetChoice(vm: ImportViewModel) {
    val target by vm.target.collectAsState()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FieldLabel(S.recognize)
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
        val ids = s.preview.recognized.mapNotNull { it.platformIds[Platform.MODRINTH] }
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
            FieldLabel(S.name)
            TextInput(s.name, vm::setName)
            FieldLabel(S.folderName)
            TextInput(s.folderName, vm::setFolderName)
            FieldLabel(S.location)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.parentDir.resolve(s.folderName.ifBlank { "…" }).toString(), Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                TextLink(S.changeDotsAendern, { FolderPicker.pick(S.chooseLocation, window, s.parentDir)?.let(vm::setParentDir) })
            }

            if (p.folders.isNotEmpty()) {
                FieldLabel(S.takeOver)
                p.folders.forEach { f ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(f.name in s.folders, { vm.toggleFolder(f.name) }, Modifier.size(28.dp))
                        Text("${f.name}/", Modifier.weight(1f))
                        Text(S.filesDateien(f.fileCount), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    }
                }
            }
            if (p.overrideFiles > 0) {
                Text(S.extraFiles(p.overrideFiles),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
            p.warnings.forEach { WarningText(it) }
            s.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }

            WizardActions {
                BlockButton(onClick = vm::import, enabled = !s.importing && s.name.isNotBlank() && s.folderName.isNotBlank()) {
                    if (s.importing) { CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                    IconLabel(Icons.Check, S.createPack)
                }
            }
        }

        // right: what was found
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill(S.recognized(p.recognized.size), MaterialTheme.colorScheme.secondary, filled = true)
                if (p.localFiles.isNotEmpty()) Pill(S.pCount(p.localFiles.size), extra.warning, filled = true)
            }
            Spacer(Modifier.height(10.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                if (p.curseForgeOnly.isNotEmpty()) item(key = "cf-only") {
                    CurseForgeOnly(p.curseForgeOnly, s.curseForgeAutomatic, s.collected, vm::setCurseForgeAutomatic, LocalOpenUrl.current)
                }
                items(p.recognized, key = { "r:" + it.name + it.fileName }) { r ->
                    Row(
                        Modifier.fillMaxWidth().card().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ProjectIcon(r.platformIds[Platform.MODRINTH]?.let { icons[it] }, r.name, 30.dp, 7.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(r.fileName ?: "", style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Box(Modifier.padding(start = 4.dp)) { OriginBadges(r.platforms.sortedBy { it.ordinal }.map(Origin::of)) }
                        Spacer(Modifier.width(6.dp))
                        // fixed slot: badges to the left line up whatever the side label says
                        Box(Modifier.width(112.dp), contentAlignment = Alignment.CenterEnd) { SideChip(r.side) }
                    }
                }
                if (p.localFiles.isNotEmpty()) item(key = "local-header") {
                    SectionLabel(S.notRecognized, Modifier.padding(top = 10.dp, bottom = 2.dp))
                }
                items(p.localFiles, key = { "l:$it" }) { f ->
                    Row(
                        Modifier.fillMaxWidth().card().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(f.substringAfterLast('/'), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        OriginBadge(Origin.LOCAL_FILE)
                    }
                }
            }
        }
    }
}


@Composable
private fun RepoChoice(vm: ImportViewModel, repos: List<GitHubRepo>?) {
    val extra = AppTheme.extra
    var link by remember { mutableStateOf("") }
    var linkError by remember { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.centered(760.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // A link someone shared with you; public repos work without signing in.
        item(key = "link") {
            Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldLabel(S.repository)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextInput(link, { link = it; linkError = null }, Modifier.weight(1f), placeholder = "https://github.com/owner/pack")
                    BlockButton(enabled = link.isNotBlank(), onClick = { linkError = vm.cloneLink(link) }) { IconLabel(Icons.Download, S.download) }
                }
                linkError?.let { WarningText(it, color = MaterialTheme.colorScheme.error) }
                Text(S.privateRepositories,
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
        item(key = "mine") {
            SectionLabel(S.repositories, Modifier.padding(top = 4.dp), count = repos?.size?.takeIf { it > 0 })
        }
        if (repos == null) item(key = "loading") { Text(S.loadingRepositories, color = extra.muted) }
        else if (repos.isEmpty()) item(key = "none") {
            Text(if (vm.signedIn) S.noRepositories else S.signGitHubSettingsSee,
                style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        }
        items(repos.orEmpty(), key = { it.fullName }) { repo ->
            SurfaceCard(onClick = { vm.cloneRepo(repo) }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(repo.fullName, fontWeight = FontWeight.Medium)
                        repo.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    if (repo.isPrivate) Pill(S.privateLower, extra.muted)
                    Spacer(Modifier.width(6.dp))
                    AppIcon(Icons.ChevronRight, extra.muted)
                }
            }
        }
    }
}


@Composable
private fun ModpackSearch(vm: ImportViewModel, s: ImportStep.SearchModpacks) {
    val extra = AppTheme.extra
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(Modifier.centered(900.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SearchField(s.query, vm::searchModpacks, S.searchDots,
                Modifier.weight(1f).focusRequester(focus), leadingIcon = Icons.Search)
            vm.modpackPlatforms.sortedBy { it.ordinal }.forEach { PlatformBadge(it) }
        }
        if (!vm.hasCurseForgeKey) Text(
            S.showing,
            style = MaterialTheme.typography.bodySmall, color = extra.subtle,
        )
        s.error?.let { WarningText(it) }
        when (val hits = s.hits) {
            null -> CheckingState(S.searchingModpacks)
            else -> if (hits.isEmpty()) Text(S.noModpacks, color = extra.muted)
            else LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(hits, key = { it.key }) { hit ->
                    SearchResultCard(hit, Modifier.animateItem(), onClick = { vm.pickModpack(hit) }) {
                        BlockButton(variant = BlockVariant.Secondary, onClick = { vm.pickModpack(hit) }) { IconLabel(Icons.ChevronRight, S.versions) }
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
                Text(S.pickVersion, color = extra.muted)
            }
            TextLink(S.otherModpack, vm::back, color = extra.muted)
        }
        s.error?.let { WarningText(it) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(stableOnly, { stableOnly = it }, Modifier.size(28.dp))
            Text(S.stable, style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
        when (val versions = s.versions) {
            null -> LoadingState(S.loadingVersionsDots)
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(versions.filter { !stableOnly || it.releaseType == "release" }, key = { it.id }) { v ->
                    SurfaceCard(onClick = { vm.pickModpackVersion(s.pack, v) }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(v.versionNumber, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            // fixed, left-aligned columns so each chip type lines up from row to row
                            Box(Modifier.width(60.dp)) { if (v.releaseType != "release") Pill(v.releaseType, extra.warning, filled = true) }
                            Box(Modifier.width(110.dp)) { PlatformBadge(v.platform) }
                            Box(Modifier.width(120.dp)) { v.gameVersions.lastOrNull()?.let { Pill(S.minecraftValue(it), MaterialTheme.colorScheme.onSurface) } }
                            Box(Modifier.width(90.dp)) { v.loaders.firstOrNull()?.let { Pill(Loader(it, "").displayName, MaterialTheme.colorScheme.primary) } }
                            Text(v.published.take(10), style = MaterialTheme.typography.bodySmall, color = extra.subtle, modifier = Modifier.width(76.dp))
                            BlockButton(variant = BlockVariant.Secondary, onClick = { vm.pickModpackVersion(s.pack, v) }) { IconLabel(Icons.Download, S.import) }
                        }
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
    files: List<BlockedFile>, automatic: Boolean, collected: Set<String>,
    onAutomatic: (Boolean) -> Unit, onOpenUrl: (String) -> Unit,
) {
    val extra = AppTheme.extra
    ProblemCard(
        S.filesOnly(files.size),
        S.withoutCurseForgeKey,
        ProblemTone.WARNING, Modifier.padding(bottom = 10.dp),
        body = {
            Segmented(listOf(false, true), automatic, { if (it) S.downloadAutomatically else S.downloadBrowserIm }, onAutomatic)
            if (automatic) {
                Text(S.filesDownloaded,
                    style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(S.downloadedFiles(collected.size, files.size),
                        style = MaterialTheme.typography.bodySmall, color = extra.subtle, modifier = Modifier.weight(1f))
                    BlockButton(onClick = { files.filter { it.fileName !in collected }.map { it.pageUrl }.distinct().forEach(onOpenUrl) }, enabled = collected.size < files.size) {
                        IconLabel(Icons.ExternalLink, S.openAll)
                    }
                }
            }
            // the files as one tight list (the card's 8dp gap is for its parts, not for list lines)
            Column(Modifier.fillMaxWidth()) { files.forEach { f ->
                // one row height in every state (button, "Downloaded", or nothing)
                Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(f.fileName, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    when {
                        automatic -> Unit
                        f.fileName in collected -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 14.dp)
                            Text(S.downloaded, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                        else -> TextLink(S.open, { onOpenUrl(f.pageUrl) }, Icons.ExternalLink)
                    }
                }
            } }
            // the files' pages and names come from cfwidget (the manifest only has ids)
            CfWidgetNote()
            if (!automatic && collected.size < files.size) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
                Text(S.watchingDownloads, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            }
        },
    )
}
