package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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

/** "Add from GitHub": reads a repository's releases; the chosen file goes into the change list. */
class GitHubAdd(
    val lookup: suspend (String) -> dev.visualpakku.core.Outcome<Pair<dev.visualpakku.core.search.GitHubProject, String?>>,
    val onAdd: (dev.visualpakku.core.model.SearchHit, dev.visualpakku.core.model.ProjectKind) -> Unit,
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
        androidx.compose.animation.AnimatedContent(page, transitionSpec = { with(Motion) { fadeThrough(if (targetState != AddPage.SOURCES) 1 else -1) } }) { current ->
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (current) {
                    AddPage.SOURCES -> {
                        Text(tr("Add mods", "Mods hinzufügen"), style = MaterialTheme.typography.titleLarge)
                        Text(tr("Where do you want to look? One pack can mix all of them.", "Wo möchtest du suchen? Ein Pack kann alles mischen."), color = AppTheme.extra.muted)
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Source(PixelIcons.Modrinth, AppTheme.extra.modrinth, "Modrinth",
                                tr("Search right here. Dependencies come along by themselves.", "Direkt hier suchen. Abhängigkeiten kommen von selbst mit."), onModrinth)
                            Source(PixelIcons.CurseForge, AppTheme.extra.curseForge, "CurseForge",
                                tr("Search on curseforge.com in your browser.", "Auf curseforge.com im Browser suchen."), { page = AddPage.CURSEFORGE })
                            if (gitHub != null) Source(PixelIcons.GitHub, MaterialTheme.colorScheme.onSurface, "GitHub",
                                tr("A mod published as a GitHub release.", "Ein Mod, der als GitHub-Release erscheint."), { page = AddPage.GITHUB })
                        }
                        Row(
                            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onLocalFile).padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            AppIcon(Icons.FilePlus, AppTheme.extra.muted, 16.dp)
                            Text(tr("Add a file from this computer…", "Datei von diesem Computer hinzufügen…"), Modifier.weight(1f))
                            AppIcon(Icons.ChevronRight, AppTheme.extra.subtle, 14.dp)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { Text(tr("Cancel", "Abbrechen")) }
                        }
                    }
                    AddPage.CURSEFORGE -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PixelIcon(PixelIcons.CurseForge, 22.dp, color = AppTheme.extra.curseForge)
                            Text(tr("Adding mods from CurseForge", "Mods von CurseForge hinzufügen"), style = MaterialTheme.typography.titleLarge)
                        }
                        Text(tr("CurseForge doesn't let other apps download most of its files, so you pick them on curseforge.com:",
                            "CurseForge lässt andere Apps die meisten Dateien nicht herunterladen. Deshalb wählst du sie auf curseforge.com aus:"),
                            color = AppTheme.extra.muted)
                        Step(1, tr("Visual Pakku opens CurseForge in your browser, already filtered to this pack's Minecraft version and loader.",
                            "Visual Pakku öffnet CurseForge im Browser, schon gefiltert auf Minecraft-Version und Loader dieses Packs."))
                        Step(2, tr("Click Download on the mods you want, like you normally would.", "Klicke bei den Mods, die du willst, wie gewohnt auf Download."))
                        Step(3, tr("Visual Pakku sees the files arrive in your Downloads folder and plans them for the pack. You review everything before it's applied.",
                            "Visual Pakku sieht die Dateien in deinem Download-Ordner ankommen und plant sie fürs Pack ein. Du prüfst alles, bevor es übernommen wird."))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            BlockButton(variant = BlockVariant.Secondary, onClick = { page = AddPage.SOURCES }) { IconLabel(Icons.ArrowLeft, tr("Back", "Zurück")) }
                            Spacer(Modifier.weight(1f))
                            BlockButton(onClick = onCurseForge) { IconLabel(Icons.ExternalLink, tr("Open CurseForge", "CurseForge öffnen")) }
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
    var project by remember { mutableStateOf<dev.visualpakku.core.search.GitHubProject?>(null) }
    var release by remember { mutableStateOf<dev.visualpakku.core.search.GitHubRelease?>(null) }
    var file by remember { mutableStateOf<dev.visualpakku.core.search.GitHubAsset?>(null) }
    var kind by remember { mutableStateOf(dev.visualpakku.core.model.ProjectKind.MOD) }
    fun choose(r: dev.visualpakku.core.search.GitHubRelease) {
        release = r
        file = dev.visualpakku.core.search.GitHubReleases.suggest(r, mcVersion, loader)
        kind = if (file?.name?.endsWith(".zip", ignoreCase = true) == true) dev.visualpakku.core.model.ProjectKind.RESOURCE_PACK else dev.visualpakku.core.model.ProjectKind.MOD
    }
    fun look() {
        if (input.isBlank() || busy) return
        busy = true; error = null
        scope.launch {
            when (val r = gitHub.lookup(input)) {
                is dev.visualpakku.core.Outcome.Ok -> {
                    val (p, tag) = r.value
                    project = p
                    if (p.releases.isEmpty()) { error = tr("${p.fullName} has no releases with a .jar or .zip file.", "${p.fullName} hat keine Releases mit einer .jar- oder .zip-Datei."); release = null; file = null }
                    else choose(p.releases.firstOrNull { it.tag == tag } ?: p.releases.firstOrNull { !it.preRelease } ?: p.releases.first())
                }
                is dev.visualpakku.core.Outcome.Failure -> { project = null; release = null; file = null; error = r.error.message }
            }
            busy = false
        }
    }

    LaunchedEffect(Unit) { if (initial.isNotBlank()) look() }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PixelIcon(PixelIcons.GitHub, 22.dp, color = MaterialTheme.colorScheme.onSurface)
        Text(tr("Add from GitHub", "Von GitHub hinzufügen"), style = MaterialTheme.typography.titleLarge)
    }
    Text(tr("For mods that are published as GitHub releases. Paste the repository's link, or a link to one release.",
        "Für Mods, die als GitHub-Release erscheinen. Füge den Link zum Repository ein, oder zu einem bestimmten Release."), color = extra.muted)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f).onPreviewKeyEvent { e ->
            if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.key == androidx.compose.ui.input.key.Key.Enter) { look(); true } else false
        }) { TextInput(input, { input = it; error = null }, placeholder = "https://github.com/owner/mod", enabled = !busy) }
        BlockButton(variant = BlockVariant.Secondary, onClick = ::look, enabled = input.isNotBlank() && !busy) {
            if (busy) androidx.compose.material3.CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            else Text(tr("Look up", "Nachsehen"))
        }
    }
    error?.let { WarningText(it, color = MaterialTheme.colorScheme.error) }

    val p = project
    val r = release
    if (p != null && r != null) {
        Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card)
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ProjectIcon(p.avatarUrl, p.name, 40.dp, 6.dp)
                Column(Modifier.weight(1f)) {
                    Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text(p.description.ifBlank { p.fullName }, style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel(tr("Release", "Release"))
                Select(r, p.releases, { x -> x.title + (if (x.title != x.tag) "  ·  ${x.tag}" else "") + (if (x.preRelease) tr("  ·  pre-release", "  ·  Vorabversion") else "") },
                    { choose(it) }, Modifier.fillMaxWidth())
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                FieldLabel(tr("File", "Datei"))
                val suggested = dev.visualpakku.core.search.GitHubReleases.suggest(r, mcVersion, loader)
                Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                    r.files.forEach { a ->
                        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { file = a }.padding(end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            RadioButton(a == file, onClick = { file = a })
                            Text(a.name, Modifier.weight(1f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                fontWeight = if (a == file) FontWeight.SemiBold else FontWeight.Normal)
                            if (a == suggested && r.files.size > 1) Pill(tr("fits this pack", "passt zum Pack"), MaterialTheme.colorScheme.primary)
                            Text(sizeText(a.size), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FieldLabel(tr("Add as", "Hinzufügen als"))
                Segmented(listOf(dev.visualpakku.core.model.ProjectKind.MOD, dev.visualpakku.core.model.ProjectKind.RESOURCE_PACK, dev.visualpakku.core.model.ProjectKind.SHADER), kind,
                    { k -> when (k) { dev.visualpakku.core.model.ProjectKind.MOD -> tr("Mod", "Mod"); dev.visualpakku.core.model.ProjectKind.SHADER -> "Shader"; else -> tr("Resource pack", "Resource Pack") } },
                    { kind = it }, compact = true)
            }
        }
        Text(tr("GitHub releases don't say which Minecraft version a file is for. Check that it fits ${listOfNotNull(mcVersion, loader?.let { dev.visualpakku.core.model.Loader(it, "").displayName }).joinToString(" · ")}.",
            "GitHub-Releases sagen nicht, für welche Minecraft-Version eine Datei ist. Prüfe, ob sie zu ${listOfNotNull(mcVersion, loader?.let { dev.visualpakku.core.model.Loader(it, "").displayName }).joinToString(" · ")} passt."),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        BlockButton(variant = BlockVariant.Secondary, onClick = onBack) { IconLabel(Icons.ArrowLeft, tr("Back", "Zurück")) }
        Spacer(Modifier.weight(1f))
        val f = file
        BlockButton(enabled = p != null && r != null && f != null, onClick = {
            if (p != null && r != null && f != null) { gitHub.onAdd(dev.visualpakku.core.search.GitHubReleases.hitFor(p, r, f), kind); onDone() }
        }) { IconLabel(Icons.Plus, tr("Add to changes", "Zu den Änderungen")) }
    }
}

private fun sizeText(bytes: Long): String = when {
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000 -> "${bytes / 1_000} KB"
    else -> "$bytes B"
}

@Composable
private fun RowScope.Source(icon: PixelArt, color: androidx.compose.ui.graphics.Color, title: String, body: String, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f).fillMaxHeight().hoverScale(1.02f).clip(MaterialTheme.shapes.large).background(AppTheme.extra.card)
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large).clickable(onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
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
