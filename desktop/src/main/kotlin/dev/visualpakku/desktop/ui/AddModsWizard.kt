package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.launch
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import androidx.compose.animation.AnimatedContent
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.text.style.TextOverflow
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.SearchHit
import dev.visualpakku.core.search.GitHubAsset
import dev.visualpakku.core.search.GitHubProject
import dev.visualpakku.core.search.GitHubRelease
import dev.visualpakku.core.search.GitHubReleases

/** "Add from GitHub": reads a repository's releases; the chosen file goes into the change list. */
class GitHubAdd(
    val lookup: suspend (String) -> Outcome<Pair<GitHubProject, String?>>,
    val onAdd: (SearchHit, ProjectKind) -> Unit,
)

private enum class AddPage { SOURCES, CURSEFORGE, GITHUB }

/**
 * "Add mods": first where from (Modrinth, CurseForge, GitHub, a file on this computer), then for
 * CurseForge a short explanation before the browser search opens, for GitHub the release to take.
 */
@Composable
fun AddModsWizard(
    onClose: () -> Unit, onModrinth: () -> Unit, onCurseForge: () -> Unit, onLocalFile: () -> Unit,
    startOnCurseForge: Boolean = false,
    gitHub: GitHubAdd? = null,
    /** The pack's Minecraft version and loader, to pick the fitting file of a release. */
    mcVersion: String? = null, loader: String? = null,
    /** For previews/tests: open the GitHub page and look this up right away. */
    gitHubInput: String? = null,
) {
    var page by remember { mutableStateOf(when { gitHubInput != null -> AddPage.GITHUB; startOnCurseForge -> AddPage.CURSEFORGE; else -> AddPage.SOURCES }) }
    Modal(onClose, width = if (page == AddPage.GITHUB) 640.dp else 680.dp) {
        AnimatedContent(page, transitionSpec = { with(Motion) { fadeThrough(if (targetState != AddPage.SOURCES) 1 else -1) } }) { current ->
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (current) {
                    AddPage.SOURCES -> {
                        Text(S.addMods, style = MaterialTheme.typography.titleLarge)
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Source(PixelIcons.Modrinth, AppTheme.extra.modrinth, "Modrinth",
                                S.searchHere, onModrinth)
                            Source(PixelIcons.CurseForge, AppTheme.extra.curseForge, "CurseForge",
                                S.searchCurseforgeCom, { page = AddPage.CURSEFORGE })
                            if (gitHub != null) Source(PixelIcons.GitHub, MaterialTheme.colorScheme.onSurface, "GitHub",
                                S.modPublished, { page = AddPage.GITHUB })
                        }
                        Row(
                            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onLocalFile).padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            AppIcon(Icons.FilePlus, AppTheme.extra.muted, 16.dp)
                            Text(S.addFileFrom, Modifier.weight(1f))
                            AppIcon(Icons.ChevronRight, AppTheme.extra.subtle, 14.dp)
                        }
                        DialogActions {
                            BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { Text(S.cancel) }
                        }
                    }
                    AddPage.CURSEFORGE -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PixelIcon(PixelIcons.CurseForge, 22.dp, color = AppTheme.extra.curseForge)
                            Text(S.addingMods, style = MaterialTheme.typography.titleLarge)
                        }
                        Text(S.curseForgeDoesnt,
                            color = AppTheme.extra.muted)
                        Step(1, S.visualPakkuOpens)
                        Step(2, S.clickDownload)
                        Step(3, S.visualPakkuPicks)
                        DialogActions(leading = {
                            BlockButton(variant = BlockVariant.Secondary, onClick = { page = AddPage.SOURCES }) { IconLabel(Icons.ArrowLeft, S.back) }
                        }) {
                            BlockButton(onClick = onCurseForge) { IconLabel(Icons.ExternalLink, S.openCurseForge) }
                        }
                    }
                    AddPage.GITHUB -> GitHubPage(gitHub!!, mcVersion, loader, gitHubInput.orEmpty(), onBack = { page = AddPage.SOURCES }, onDone = onClose)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.GitHubPage(gitHub: GitHubAdd, mcVersion: String?, loader: String?, initial: String, onBack: () -> Unit, onDone: () -> Unit) {
    val extra = AppTheme.extra
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf(initial) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var project by remember { mutableStateOf<GitHubProject?>(null) }
    var release by remember { mutableStateOf<GitHubRelease?>(null) }
    var file by remember { mutableStateOf<GitHubAsset?>(null) }
    var kind by remember { mutableStateOf(ProjectKind.MOD) }
    fun choose(r: GitHubRelease) {
        release = r
        file = GitHubReleases.suggest(r, mcVersion, loader)
        kind = if (file?.name?.endsWith(".zip", ignoreCase = true) == true) ProjectKind.RESOURCE_PACK else ProjectKind.MOD
    }
    fun look() {
        if (input.isBlank() || busy) return
        busy = true; error = null
        scope.launch {
            when (val r = gitHub.lookup(input)) {
                is Outcome.Ok -> {
                    val (p, tag) = r.value
                    project = p
                    if (p.releases.isEmpty()) { error = S.hasNoReleases(p.fullName); release = null; file = null }
                    else choose(p.releases.firstOrNull { it.tag == tag } ?: p.releases.firstOrNull { !it.preRelease } ?: p.releases.first())
                }
                is Outcome.Failure -> { project = null; release = null; file = null; error = r.error.message }
            }
            busy = false
        }
    }

    LaunchedEffect(Unit) { if (initial.isNotBlank()) look() }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PixelIcon(PixelIcons.GitHub, 22.dp, color = MaterialTheme.colorScheme.onSurface)
        Text(S.addFrom, style = MaterialTheme.typography.titleLarge)
    }
    Text(S.pasteLinkMods, color = extra.muted)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f).onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown && e.key == Key.Enter) { look(); true } else false
        }) { TextInput(input, { input = it; error = null }, placeholder = "https://github.com/owner/mod", enabled = !busy) }
        BlockButton(variant = BlockVariant.Secondary, onClick = ::look, enabled = input.isNotBlank() && !busy) {
            if (busy) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            else Text(S.look)
        }
    }
    error?.let { WarningText(it, color = MaterialTheme.colorScheme.error) }

    val p = project
    val r = release
    if (p != null && r != null) {
        SurfaceCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ProjectIcon(p.avatarUrl, p.name, 40.dp, 6.dp)
                Column(Modifier.weight(1f)) {
                    Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(p.description.ifBlank { p.fullName }, style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel(S.release)
                Select(r, p.releases, { x -> x.title + (if (x.title != x.tag) "  ·  ${x.tag}" else "") + (if (x.preRelease) S.pre else "") },
                    { choose(it) }, Modifier.fillMaxWidth())
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                FieldLabel(S.file)
                val suggested = GitHubReleases.suggest(r, mcVersion, loader)
                Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                    r.files.forEach { a ->
                        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { file = a }.padding(end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            RadioButton(a == file, onClick = { file = a })
                            Text(a.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                fontWeight = if (a == file) FontWeight.SemiBold else FontWeight.Normal)
                            if (a == suggested && r.files.size > 1) Pill(S.fitsPack, MaterialTheme.colorScheme.primary)
                            Text(sizeText(a.size), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FieldLabel(S.addAs)
                Segmented(listOf(ProjectKind.MOD, ProjectKind.RESOURCE_PACK, ProjectKind.SHADER), kind,
                    { k -> when (k) { ProjectKind.MOD -> S.mod; ProjectKind.SHADER -> "Shader"; else -> S.resource } },
                    { kind = it }, compact = true)
            }
        }
        Text(S.gitHubReleases(listOfNotNull(mcVersion, loader?.let { dev.visualpakku.core.model.Loader(it, "").displayName }).joinToString(" · ")),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle)
    }
    DialogActions(leading = {
        BlockButton(variant = BlockVariant.Secondary, onClick = onBack) { IconLabel(Icons.ArrowLeft, S.back) }
    }) {
        val f = file
        BlockButton(enabled = p != null && r != null && f != null, onClick = {
            if (p != null && r != null && f != null) { gitHub.onAdd(GitHubReleases.hitFor(p, r, f), kind); onDone() }
        }) { IconLabel(Icons.Plus, S.addPlannedChanges) }
    }
}

private fun sizeText(bytes: Long): String = when {
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000 -> "${bytes / 1_000} KB"
    else -> "$bytes B"
}

@Composable
private fun RowScope.Source(icon: PixelArt, color: Color, title: String, body: String, onClick: () -> Unit) {
    SurfaceCard(Modifier.weight(1f).fillMaxHeight(), onClick = onClick, contentPadding = PaddingValues(16.dp), spacing = 10.dp) {
        PixelSlot(44.dp) { PixelIcon(icon, 28.dp, color = color) }
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
    }
}

@Composable
private fun Step(n: Int, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(22.dp).clip(MaterialTheme.shapes.small).background(AppTheme.extra.card), contentAlignment = Alignment.Center) {
            Text("$n", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        }
        Text(text, Modifier.weight(1f).padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium)
    }
}
