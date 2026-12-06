package dev.visualpakku.desktop.ui

import dev.visualpakku.desktop.i18n.trn

import dev.visualpakku.desktop.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.git.FileChange
import dev.visualpakku.core.git.GitStatus
import dev.visualpakku.desktop.state.GitHubSession
import dev.visualpakku.desktop.state.GitState
import dev.visualpakku.desktop.state.GitViewModel
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import dev.visualpakku.core.changes.ProjectChange
import dev.visualpakku.core.git.GitCli
import dev.visualpakku.core.git.GitProblem
import dev.visualpakku.core.git.PackGit
import dev.visualpakku.desktop.state.GitHubAccount
import dev.visualpakku.desktop.state.LinkPlan
import dev.visualpakku.desktop.state.NewPackViewModel

@Composable
fun GitPanel(
    vm: GitViewModel, session: GitHubSession?, onLogin: () -> Unit, onOpenProject: (ProjectChange) -> Unit = {},
    /** The linked launcher instance ("GDLauncher: My Instance"), null if none: offered for an update after a reset. */
    linkedInstance: String? = null, onSyncLauncher: () -> Unit = {},
) {
    val state by vm.state.collectAsState()
    when (val s = state) {
        GitState.Loading -> CenteredMessage(tr("Reading the history …", "Lese den Verlauf …"), icon = Icons.Link2)
        is GitState.Error -> CenteredMessage(tr("Couldn't read the history", "Verlauf konnte nicht gelesen werden"), s.message, icon = Icons.TriangleAlert) {
            BlockButton(variant = BlockVariant.Secondary, onClick = { vm.refresh(false) }) { IconLabel(Icons.RefreshCw, tr("Try again", "Erneut versuchen")) }
        }
        is GitState.Ready -> if (!s.status.isRepo) Box(Modifier.fillMaxSize()) {
            Connect(vm, session, onLogin, s.working)
            val plan by vm.link.collectAsState()
            (plan as? LinkPlan.Choose)?.let { LinkChoice(it, vm::linkKeepingMine, vm::linkTakingTheirs, vm::cancelLink) }
        } else Repo(vm, s.status, s.working, session, onLogin, onOpenProject, linkedInstance, onSyncLauncher)
    }
}

/** The repo already holds a pack: whose version should the folder use? */
@Composable
internal fun LinkChoice(plan: LinkPlan.Choose, onMine: () -> Unit, onTheirs: () -> Unit, onCancel: () -> Unit) {
    val extra = AppTheme.extra
    val r = plan.remote
    val branch = r.defaultBranch ?: "main"
    Modal(onCancel, width = 640.dp) {
        Text(tr("${plan.repo.fullName} already has a pack", "${plan.repo.fullName} enthält schon ein Pack"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(
            listOfNotNull(
                r.packName?.let { "\"$it\"" },
                tr("${r.theirMods} projects there, ${r.myMods} here, ${r.same} in both", "${r.theirMods} Projekte dort, ${r.myMods} hier, ${r.same} in beiden"),
            ).joinToString(" · "),
            color = extra.muted,
        )
        if (r.onlyMine.isNotEmpty() || r.onlyTheirs.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DiffList(tr("Only in yours", "Nur bei dir"), r.onlyMine, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
            DiffList(tr("Only there", "Nur dort"), r.onlyTheirs, extra.warning, Modifier.weight(1f))
        }
        if (!plan.repo.canPush) WarningText(tr("You can't upload to this repository, so it's linked read-only. Ask the owner to invite you.",
            "Du darfst in dieses Repository nichts hochladen, deshalb wird es nur lesend verknüpft. Bitte den Besitzer um eine Einladung."))
        LinkOption(
            Icons.GitBranch, tr("Keep my version as a new variant", "Meine Version als neue Variante behalten"),
            if (plan.repo.canPush) tr("Your files are saved as a new variant based on $branch and uploaded. Nothing of theirs changes. Bring it into $branch from the History tab when you're ready.",
                "Deine Dateien werden als neue Variante auf Basis von $branch gesichert und hochgeladen. An ihrem Stand ändert sich nichts. Übernimm sie später im Verlauf-Tab in $branch.")
            else tr("Your files are saved as a new variant based on $branch, only on this computer. Nothing is uploaded.", "Deine Dateien werden als neue Variante auf Basis von $branch gesichert, nur auf diesem Computer. Es wird nichts hochgeladen."),
            recommended = true, onClick = onMine,
        )
        LinkOption(
            Icons.Download, tr("Use their version", "Ihre Version nehmen"),
            tr("This folder is replaced by their $branch. Your current files are copied to a backup first.",
                "Dieser Ordner wird durch ihr $branch ersetzt. Deine aktuellen Dateien werden vorher in ein Backup kopiert."),
            recommended = false, onClick = onTheirs,
        )
        Row { Spacer(Modifier.weight(1f)); BlockButton(variant = BlockVariant.Secondary, onClick = onCancel) { Text(tr("Cancel", "Abbrechen")) } }
    }
}

@Composable
private fun DiffList(title: String, names: List<String>, color: Color, modifier: Modifier) {
    Column(modifier.clip(MaterialTheme.shapes.medium).background(AppTheme.extra.card).padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("$title (${names.size})", style = MaterialTheme.typography.labelMedium, color = AppTheme.extra.muted)
        names.take(6).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (names.size > 6) Text(tr("and ${names.size - 6} more", "und ${names.size - 6} weitere"), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle)
        if (names.isEmpty()) Text("–", style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle)
    }
}

@Composable
private fun LinkOption(icon: ImageVector, title: String, body: String, recommended: Boolean, onClick: () -> Unit) {
    val extra = AppTheme.extra
    Row(
        Modifier.fillMaxWidth().hoverScale(1.01f).clip(MaterialTheme.shapes.large).background(extra.card)
            .clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppIcon(icon, if (recommended) MaterialTheme.colorScheme.primary else extra.muted, 20.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                if (recommended) Pill(tr("recommended", "empfohlen"), MaterialTheme.colorScheme.primary)
            }
            Text(body, style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
        AppIcon(Icons.ChevronRight, extra.muted)
    }
}

@Composable
private fun LoginHint(session: GitHubSession?, onLogin: () -> Unit) {
    if (session != null) return
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(Icons.Link2, MaterialTheme.colorScheme.primary, 18.dp)
        Spacer(Modifier.width(10.dp))
        Text(tr("Sign in with GitHub to put packs online.", "Mit GitHub anmelden, um Packs online zu stellen."), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        BlockButton(onClick = onLogin) { Text(tr("Sign in with GitHub", "Mit GitHub anmelden")) }
    }
}

@Composable
private fun Connect(vm: GitViewModel, session: GitHubSession?, onLogin: () -> Unit, working: String? = null) {
    val repos by vm.repos.collectAsState()
    val link by vm.link.collectAsState()
    val lookupError by vm.lookupError.collectAsState()
    var other by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(NewPackViewModel.folderNameFor(vm.pack.name)) }
    var private by remember { mutableStateOf(true) }
    LaunchedEffect(session) { if (session != null) vm.loadRepos() }
    val extra = AppTheme.extra

    Column(Modifier.centered(760.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(tr("Put this pack online to back it up and share it.", "Stell das Pack online, um es zu sichern und zu teilen."),
            color = extra.muted)
        LoginHint(session, onLogin)

        Column(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(tr("Put online on GitHub", "Auf GitHub online stellen"), fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextInput(name, { name = it }, Modifier.weight(1f), placeholder = "pack-name", enabled = session != null)
                Segmented(listOf(true, false), private, { if (it) tr("Private", "Privat") else tr("Public", "Öffentlich") }, { private = it }, enabled = { session != null })
                BlockButton(
                    modifier = Modifier.hoverScale(1.03f), enabled = session != null && name.isNotBlank(),
                    onClick = { vm.createAndConnect(name.trim(), private) },
                ) { IconLabel(Icons.Plus, tr("Put online", "Online stellen")) }
            }
            // the whole history goes up: files in older versions too
            if (!private) Text(tr("Mods whose own information doesn't allow sharing aren't uploaded to public repositories, also from older versions. You're asked what to do with them.",
                "Mods, die laut eigenen Angaben kein Teilen erlauben, werden nicht in öffentliche Repositories hochgeladen, auch nicht aus älteren Versionen. Du wirst gefragt, was mit ihnen passieren soll."),
                style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
        // not GitHub: any Git server by its address, with a token or SSH
        var otherOpen by remember { mutableStateOf(false) }
        TextLink(tr("Use another Git server…", "Anderen Git-Server verwenden…"), { otherOpen = true }, Icons.Server)
        if (otherOpen) OtherRemoteDialog(vm, current = null) { otherOpen = false }

        val busy = working ?: (link as? LinkPlan.Checking)?.let { tr("Looking at ${it.repo.fullName} …", "Schaue mir ${it.repo.fullName} an …") }
        busy?.let { label ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Text(label, color = extra.muted, style = MaterialTheme.typography.bodySmall)
            }
        }

        if (session != null) {
            Column(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(tr("Link to an existing repository", "Mit einem bestehenden Repository verknüpfen"), fontWeight = FontWeight.SemiBold)
                Text(tr("Yours or a friend's. If it already has a pack, you choose which version to keep.",
                    "Deins oder das von Freunden. Enthält es schon ein Pack, wählst du, welche Version bleibt."),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextInput(other, { other = it }, Modifier.weight(1f), placeholder = tr("owner/name or GitHub link", "owner/name oder GitHub-Link"), enabled = busy == null)
                    BlockButton(enabled = other.isNotBlank() && busy == null, onClick = { vm.lookUp(other) }) { IconLabel(Icons.Link2, tr("Link", "Verknüpfen")) }
                }
                lookupError?.let { WarningText(it, color = MaterialTheme.colorScheme.error) }
            }
            Text(tr("Or pick one of yours", "Oder eins von deinen auswählen"), style = MaterialTheme.typography.labelMedium, color = extra.muted)
            when (val list = repos) {
                null -> Text(tr("Loading your repositories …", "Lade deine Repositorys …"), color = extra.subtle, style = MaterialTheme.typography.bodySmall)
                else -> LazyColumn(Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(list, key = { it.fullName }) { repo ->
                        Row(
                            Modifier.fillMaxWidth().hoverScale(1.006f).clip(MaterialTheme.shapes.medium).background(extra.card)
                                .clickable(enabled = busy == null) { vm.connectExisting(repo) }.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(repo.fullName, fontWeight = FontWeight.Medium)
                                repo.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                            if (!repo.canPush) { Pill(tr("read-only", "nur lesen"), extra.warning); Spacer(Modifier.width(6.dp)) }
                            if (repo.isPrivate) Pill(tr("private", "privat"), extra.muted)
                            Spacer(Modifier.width(6.dp))
                            AppIcon(Icons.ChevronRight, extra.muted)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Local commits that can't get to GitHub (no permission, or they conflict with newer commits there).
 * Also shown without a failed attempt when the branch has diverged.
 */
@Composable
internal fun StuckCommits(
    problem: Pair<GitProblem, String>?, status: GitStatus, busy: Boolean,
    onMove: () -> Unit, onDismiss: () -> Unit, repoUrl: String?, host: String = "GitHub",
    /** Get the new versions, then upload (the usual way out); null hides it. */
    onGetNewThenUpload: (() -> Unit)? = null,
    /** Replace what's online with the local versions (after a confirmation); null hides it. */
    onOverwrite: (() -> Unit)? = null,
) {
    val diverged = status.ahead > 0 && status.behind > 0
    if (problem == null && !diverged) return
    val kind = problem?.first ?: GitProblem.DIVERGED
    val extra = AppTheme.extra
    val openUrl = LocalOpenUrl.current
    val error = MaterialTheme.colorScheme.error
    var confirmOverwrite by remember { mutableStateOf(false) }
    if (confirmOverwrite) Modal({ confirmOverwrite = false }, width = 520.dp) {
        DialogTitle(tr("Overwrite what's online?", "Online überschreiben?"),
            tr("$host then has exactly your versions. Versions that are only online are gone there (anyone who has them keeps their copy). If someone uploaded since you last looked, this stops instead.",
                "Auf $host liegen danach genau deine Versionen. Versionen, die nur online sind, sind dort weg (wer sie hat, behält seine Kopie). Hat seit deinem letzten Blick jemand hochgeladen, bricht das ab."))
        DialogButtons(tr("Overwrite", "Überschreiben"), { confirmOverwrite = false; onOverwrite?.invoke() }, { confirmOverwrite = false }, destructive = true)
    }
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(error.copy(alpha = 0.10f)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppIcon(Icons.TriangleAlert, error, 18.dp)
            Text(
                when (kind) {
                    GitProblem.NO_PERMISSION -> trn(status.ahead, "Your version can't be uploaded", "Your ${status.ahead} versions can't be uploaded",
                        "Deine Version kann nicht hochgeladen werden", "Deine ${status.ahead} Versionen können nicht hochgeladen werden")
                    GitProblem.CONFLICT -> tr("Your versions and the ones online change the same files", "Deine Versionen und die online ändern dieselben Dateien")
                    GitProblem.DIVERGED -> tr("The upload was rejected: there are newer versions online", "Hochladen abgelehnt: Online gibt es neuere Versionen")
                },
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
            )
            if (problem != null) TextLink(tr("Hide", "Ausblenden"), onDismiss, color = extra.muted)
        }
        Text(
            when (kind) {
                GitProblem.NO_PERMISSION -> tr("You can't upload to this pack. Keep your versions as a separate variant to get new ones again.",
                    "Du darfst in dieses Pack nichts hochladen. Behalte deine Versionen als eigene Variante, um wieder neue zu holen.")
                GitProblem.CONFLICT -> tr("Getting them would change lines you changed too. Keep yours as a separate variant, or replace what's online with yours. Nothing was changed yet.",
                    "Sie zu holen würde Zeilen ändern, die du auch geändert hast. Behalte deine als eigene Variante oder ersetze, was online ist. Noch wurde nichts verändert.")
                else -> tr("Someone else uploaded changes in the meantime. Get those first. Yours are uploaded right after. Nothing has been changed yet.",
                    "Inzwischen hat jemand anderes Änderungen hochgeladen. Hol die zuerst. Deine werden direkt danach hochgeladen. Noch wurde nichts verändert.")
            },
            style = MaterialTheme.typography.bodySmall, color = extra.muted,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            when (kind) {
                GitProblem.NO_PERMISSION -> {
                    BlockButton(onClick = onMove, enabled = !busy) { IconLabel(Icons.GitBranch, tr("Keep mine as a separate variant", "Meine als eigene Variante behalten")) }
                    if (repoUrl != null) TextLink(tr("Ask for access on $host", "Zugriff auf $host anfragen"), { openUrl(repoUrl) }, Icons.ExternalLink)
                }
                else -> {
                    // the usual way out first; the conflict case can't merge, so it starts with keeping a branch
                    if (kind == GitProblem.DIVERGED && onGetNewThenUpload != null)
                        BlockButton(onClick = onGetNewThenUpload, enabled = !busy) { IconLabel(Icons.RefreshCw, tr("Get the new versions, then upload", "Neue Versionen holen, dann hochladen")) }
                    BlockButton(variant = if (kind == GitProblem.DIVERGED) BlockVariant.Secondary else BlockVariant.Primary, onClick = onMove, enabled = !busy) {
                        IconLabel(Icons.GitBranch, tr("Keep mine as a separate variant", "Meine als eigene Variante behalten"))
                    }
                    Spacer(Modifier.weight(1f))
                    if (onOverwrite != null) TextLink(tr("Overwrite online…", "Online überschreiben…"), { confirmOverwrite = true }, enabled = !busy, color = error)
                }
            }
        }
    }
}

/**
 * A pack that's online: one status card (where it is, how it stands, the branch, mirrors; one main
 * action and everything else in a menu), then Unsaved | Versions, then that list filling the rest.
 */
@Composable
private fun Repo(vm: GitViewModel, status: GitStatus, working: String?, session: GitHubSession?, onLogin: () -> Unit,
                 onOpenProject: (ProjectChange) -> Unit, linkedInstance: String?, onSyncLauncher: () -> Unit) {
    val extra = AppTheme.extra
    val busy = working != null
    var confirmReset by remember { mutableStateOf(false) }
    var otherOpen by remember { mutableStateOf(false) }
    var mirrorOpen by remember { mutableStateOf(false) }
    var branchOpen by remember { mutableStateOf(false) }
    if (otherOpen) OtherRemoteDialog(vm, current = status.remoteUrl) { otherOpen = false }
    if (mirrorOpen) OtherRemoteDialog(vm, current = null, asMirror = true) { mirrorOpen = false }
    if (branchOpen) NewBranchDialog(status, onCreate = { vm.createBranch(it); branchOpen = false }) { branchOpen = false }
    val history by vm.history.collectAsState()
    var resetTarget by remember { mutableStateOf<dev.visualpakku.core.git.HistoryEntry?>(null) }
    var showHistory by remember(vm) { mutableStateOf(status.isClean) }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        val problem by vm.problem.collectAsState()
        StuckCommits(problem, status, busy, onMove = vm::moveLocalCommits, onDismiss = vm::dismissProblem, host = vm.hostName,
            repoUrl = PackGit.webUrl(status.remoteUrl), onGetNewThenUpload = vm::getNewThenUpload, onOverwrite = vm::overwriteRemote)
        StatusCard(vm, status, session, busy, working,
            onReset = { confirmReset = true }, onChangeRemote = { otherOpen = true }, onAddMirror = { mirrorOpen = true }, onNewBranch = { branchOpen = true }, onLogin = onLogin)
        // one switch, the same control as elsewhere in the app
        Segmented(listOf(false, true), showHistory, { h ->
            if (h) tr("Versions", "Versionen") + (history?.size?.let { " $it" } ?: "")
            else tr("Unsaved", "Ungesichert") + status.changes.size.takeIf { it > 0 }?.let { " $it" }.orEmpty()
        }, { showHistory = it })
        if (showHistory) GitHistory(history, Modifier.weight(1f).fillMaxWidth(), onOpenProject = onOpenProject, hostIsGitHub = vm.hostName == "GitHub",
            onResetTo = if (working == null) { e -> resetTarget = e } else null)
        else Unsaved(vm, status, session, busy, working, Modifier.weight(1f).fillMaxWidth())
    }
    resetTarget?.let { t ->
        // the versions above it on this branch leave it
        val later = history.orEmpty().takeWhile { it.id != t.id }.count { it.onCurrentBranch }
        ResetToDialog(t, status, later, host = vm.hostName, canUpload = session != null || vm.worksWithoutLogin, onClose = { resetTarget = null }) { upload ->
            resetTarget = null
            vm.resetTo(t.id, t.subject, upload)
        }
    }
    if (confirmReset) ResetDialog(status, linkedInstance, onClose = { confirmReset = false }, host = vm.hostName) { thenSync ->
        confirmReset = false
        vm.resetToRemote(onDone = { if (thenSync) onSyncLauncher() })
    }
}

/** "owner/name" on GitHub, "host · group/name" elsewhere, the folder's name for a remote on this computer. */
private fun repoLabel(url: String?): String {
    val u = url?.removeSuffix("/")?.removeSuffix(".git") ?: return tr("Not online", "Nicht online")
    if ("github.com" in u) return u.substringAfter("github.com").trimStart('/', ':')
    if (u.startsWith("file:") || u.startsWith("/")) return u.substringAfterLast('/')
    val host = GitHubAccount.hostOf(u)
    val path = u.substringAfter("://").substringAfter('@').substringAfter(host ?: "").trimStart('/', ':').split('/').takeLast(2).joinToString("/")
    return listOfNotNull(host, path.takeIf { it.isNotEmpty() }).joinToString(" · ")
}

@Composable
private fun StatusCard(
    vm: GitViewModel, status: GitStatus, session: GitHubSession?, busy: Boolean, working: String?,
    onReset: () -> Unit, onChangeRemote: () -> Unit, onAddMirror: () -> Unit, onNewBranch: () -> Unit, onLogin: () -> Unit,
) {
    val extra = AppTheme.extra
    val host = vm.hostName
    val openUrl = LocalOpenUrl.current
    val remotes by vm.remotes.collectAsState()
    val mirrors = remotes.filter { !it.main }
    val canSync = !busy && (session != null || vm.worksWithoutLogin) && status.remoteUrl != null
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (host == "GitHub") PixelIcon(PixelIcons.GitHub, 22.dp, color = MaterialTheme.colorScheme.onSurface)
            else AppIcon(Icons.Server, MaterialTheme.colorScheme.onSurface, 22.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    WithTooltip(status.remoteUrl ?: "") {
                        Text(repoLabel(status.remoteUrl), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    when {
                        status.ahead > 0 && status.behind > 0 -> Pill(tr("↑${status.ahead} ↓${status.behind}", "↑${status.ahead} ↓${status.behind}"), extra.warning, filled = true)
                        status.ahead > 0 -> Pill(tr("↑${status.ahead} to upload", "↑${status.ahead} hochzuladen"), MaterialTheme.colorScheme.primary, filled = true)
                        status.behind > 0 -> Pill(tr("↓${status.behind} new", "↓${status.behind} neu"), MaterialTheme.colorScheme.secondary, filled = true)
                        status.hasUpstream -> Pill(tr("up to date", "aktuell"), extra.muted)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BranchMenu(vm, status, busy, onNewBranch)
                    if (mirrors.isNotEmpty()) Text("·  " + trn(mirrors.size, "1 mirror", "${mirrors.size} mirrors", "1 Spiegel", "${mirrors.size} Spiegel"),
                        style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
            }
            working?.let {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Text("$it …", style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1)
            }
            // not signed in on a GitHub pack: the way in, instead of a dead Sync
            if (session == null && !vm.worksWithoutLogin && host == "GitHub") BlockButton(variant = BlockVariant.Secondary, onClick = onLogin) {
                IconLabel(Icons.User, tr("Sign in to sync", "Zum Abgleichen anmelden"))
            } else {
                // the main action when everything is saved and something is waiting; else a quiet one (saving comes first)
                val primary = status.isClean && (status.ahead > 0 || status.behind > 0)
                BlockButton(variant = if (primary) BlockVariant.Primary else BlockVariant.Secondary, enabled = canSync, onClick = vm::sync) {
                    IconLabel(Icons.RefreshCw, tr("Sync", "Abgleichen"))
                }
            }
            MoreMenu(vm, status, busy, mirrors.isNotEmpty(), onOpen = { PackGit.webUrl(status.remoteUrl)?.let(openUrl) },
                onChangeRemote, onAddMirror, onReset)
        }
        // mirrors: only listed when one needs a look (or on request)
        if (mirrors.isNotEmpty()) MirrorList(vm, mirrors, busy)
    }
}

@Composable
private fun MoreMenu(vm: GitViewModel, status: GitStatus, busy: Boolean, hasMirrors: Boolean, onOpen: () -> Unit,
                     onChangeRemote: () -> Unit, onAddMirror: () -> Unit, onReset: () -> Unit) {
    val host = vm.hostName
    var open by remember { mutableStateOf(false) }
    Box {
        IconAction(Icons.Ellipsis, tr("More", "Mehr"), enabled = !busy) { open = true }
        DropdownMenu(open, { open = false }) {
            @Composable fun item(icon: ImageVector, label: String, color: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) =
                DropdownMenuItem(text = { Text(label, color = color) }, leadingIcon = { AppIcon(icon, color, 16.dp) }, onClick = { open = false; onClick() })
            if (PackGit.webUrl(status.remoteUrl) != null) item(Icons.ExternalLink, tr("Open on $host", "Auf $host öffnen"), onClick = onOpen)
            item(Icons.Link2, tr("Change server address…", "Serveradresse ändern…"), onClick = onChangeRemote)
            item(Icons.Plus, tr("Add mirror…", "Spiegel hinzufügen…"), onClick = onAddMirror)
            if (hasMirrors) item(Icons.RefreshCw, tr("Check mirrors", "Spiegel prüfen"), onClick = vm::checkMirrors)
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            item(Icons.Undo2, tr("Reset to $host…", "Auf Stand von $host zurücksetzen…"), MaterialTheme.colorScheme.error, onClick = onReset)
        }
    }
}

/** "Branch main ▾": switch, merge or delete branches, make a new one. */
@Composable
private fun BranchMenu(vm: GitViewModel, status: GitStatus, busy: Boolean, onNewBranch: () -> Unit) {
    val extra = AppTheme.extra
    val info by vm.branches.collectAsState()
    var open by remember { mutableStateOf(false) }
    val dirty = status.changes.values.any { it != FileChange.UNTRACKED }
    Box {
        Row(Modifier.clip(MaterialTheme.shapes.small).clickable(enabled = !busy) { open = true }.padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            AppIcon(Icons.GitBranch, extra.muted, 13.dp)
            Text(tr("Variant ${status.branch}", "Variante ${status.branch}"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
            AppIcon(Icons.ChevronDown, extra.subtle, 12.dp)
        }
        DropdownMenu(open, { open = false }) {
            val b = info
            b?.local?.forEach { name ->
                val current = name == b.current
                DropdownMenuItem(
                    text = { Text(name, fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal) },
                    leadingIcon = { AppIcon(if (current) Icons.Check else Icons.GitBranch, if (current) MaterialTheme.colorScheme.primary else extra.subtle, 14.dp) },
                    trailingIcon = if (current) null else { {
                        Row {
                            IconAction(Icons.GitMerge, tr("Bring into ${b.current}", "In ${b.current} übernehmen"), enabled = !busy) { open = false; vm.merge(name) }
                            IconAction(Icons.Trash2, tr("Delete", "Löschen"), enabled = !busy) { open = false; vm.deleteBranch(name) }
                        }
                    } },
                    enabled = !current && !dirty,
                    onClick = { open = false; vm.checkout(name) },
                )
            }
            b?.remoteOnly?.forEach { name ->
                DropdownMenuItem(text = { Text(name, color = extra.muted) },
                    leadingIcon = { AppIcon(Icons.Download, extra.subtle, 14.dp) },
                    trailingIcon = { Text(tr("only on ${vm.hostName}", "nur auf ${vm.hostName}"), style = MaterialTheme.typography.labelSmall, color = extra.subtle) },
                    enabled = !dirty, onClick = { open = false; vm.checkout(name) })
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            DropdownMenuItem(text = { Text(tr("New variant…", "Neue Variante…")) }, leadingIcon = { AppIcon(Icons.Plus, MaterialTheme.colorScheme.onSurface, 14.dp) },
                enabled = !dirty, onClick = { open = false; onNewBranch() })
            if (dirty) Text(tr("Save or discard your changes to switch variants.", "Sichere oder verwirf deine Änderungen, um die Variante zu wechseln."),
                style = MaterialTheme.typography.labelSmall, color = extra.subtle, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }
}

@Composable
private fun NewBranchDialog(status: GitStatus, onCreate: (String) -> Unit, onClose: () -> Unit) {
    var name by remember { mutableStateOf("") }
    Modal(onClose, width = 440.dp) {
        DialogTitle(tr("New variant", "Neue Variante"), tr("Starts as a copy of ${status.branch}. You switch to it right away.", "Startet als Kopie von ${status.branch}. Du wechselst direkt dorthin."))
        TextInput(name, { name = it }, placeholder = tr("e.g. shader-test", "z. B. shader-test"))
        DialogButtons(tr("Create", "Anlegen"), { onCreate(name.trim()) }, onClose, enabled = name.isNotBlank())
    }
}

/** The mirrors: listed when one is behind or unreachable, else behind a "Show mirrors" link. */
@Composable
private fun MirrorList(vm: GitViewModel, mirrors: List<GitViewModel.RemoteRow>, busy: Boolean) {
    val extra = AppTheme.extra
    val trouble = mirrors.any { it.state == PackGit.MirrorState.BEHIND || it.state == PackGit.MirrorState.UNREACHABLE }
    var shown by remember { mutableStateOf(false) }
    if (!trouble && !shown) { TextLink(tr("Show mirrors", "Spiegel zeigen"), { shown = true }, modifier = Modifier.height(24.dp)); return }
    Column(Modifier.fillMaxWidth().padding(start = 34.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        fun short(url: String) = url.removeSuffix(".git").substringAfter("://").substringAfter('@').replaceFirst(':', '/')
        mirrors.forEach { r ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                when (r.state) {
                    PackGit.MirrorState.IN_SYNC -> Pill(tr("up to date", "aktuell"), extra.muted)
                    PackGit.MirrorState.BEHIND -> Pill(tr("behind", "veraltet"), extra.warning)
                    PackGit.MirrorState.UNREACHABLE -> Pill(tr("unreachable", "nicht erreichbar"), MaterialTheme.colorScheme.error)
                    null -> Pill(tr("mirror", "Spiegel"), extra.subtle)
                }
                Text(short(r.url), style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                TextLink(tr("Make main", "Zum Hauptserver machen"), { vm.makeMain(r.name) }, enabled = !busy)
                Spacer(Modifier.width(12.dp))
                TextLink(tr("Remove", "Entfernen"), { vm.removeMirror(r.name) }, enabled = !busy, color = extra.muted)
            }
        }
        if (!trouble) TextLink(tr("Hide mirrors", "Spiegel ausblenden"), { shown = false }, color = extra.muted, modifier = Modifier.height(24.dp))
    }
}

/** What isn't saved yet: the changed files, what changed, and saving it as a version. */
@Composable
private fun Unsaved(vm: GitViewModel, status: GitStatus, session: GitHubSession?, busy: Boolean, working: String?, modifier: Modifier) {
    val extra = AppTheme.extra
    var message by remember { mutableStateOf("") }
    // prefilled from what the changes do; typing first wins
    LaunchedEffect(status.changes) { vm.suggestedMessage()?.let { m -> if (message.isEmpty()) message = m } }
    if (status.isClean) {
        Box(modifier.clip(MaterialTheme.shapes.large).background(extra.card)) {
            CenteredMessage(tr("All saved", "Alles gesichert"), icon = Icons.CircleCheck)
        }
        return
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card), contentPadding = PaddingValues(vertical = 6.dp)) {
            items(status.changes.entries.sortedBy { it.key }, key = { it.key }) { (path, change) ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val (label, color) = when (change) {
                        FileChange.ADDED, FileChange.UNTRACKED -> tr("new", "neu") to MaterialTheme.colorScheme.secondary
                        FileChange.MODIFIED -> tr("modified", "geändert") to MaterialTheme.colorScheme.primary
                        FileChange.REMOVED -> tr("deleted", "gelöscht") to MaterialTheme.colorScheme.error
                        FileChange.CONFLICT -> tr("conflict", "Konflikt") to extra.warning
                    }
                    Pill(label, color, filled = true)
                    Text(path, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        TextInput(message, { message = it }, placeholder = tr("What changed? e.g. Updated Sodium", "Was hat sich geändert? z. B. Sodium aktualisiert"))
        // saving uploads right away when the pack is online; most people never want a local-only version
        val online = status.remoteUrl != null && status.hasUpstream
        val can = !busy && message.isNotBlank() && (session != null || vm.worksWithoutLogin)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Spacer(Modifier.weight(1f))
            if (online) TextLink(tr("Save without uploading", "Ohne Hochladen sichern"), { vm.commit(message, andPush = false); message = "" }, enabled = can)
            BlockButton(enabled = can, onClick = { vm.commit(message, andPush = online); message = "" }) { IconLabel(Icons.Check, tr("Save version", "Version sichern")) }
        }
    }
}

/** "Reset to GitHub": what gets thrown away, what's kept, and optionally updating the launcher afterwards. */
/** "Reset main to this version?": what leaves the branch (kept as a backup), what's thrown away, and online. */
@Composable
private fun ResetToDialog(
    target: dev.visualpakku.core.git.HistoryEntry, status: GitStatus, later: Int, host: String, canUpload: Boolean,
    onClose: () -> Unit, onReset: (upload: Boolean) -> Unit,
) {
    val extra = AppTheme.extra
    val branch = status.branch ?: "main"
    val online = status.remoteUrl != null && status.hasUpstream
    Modal(onClose, width = 580.dp) {
        DialogTitle(tr("Reset $branch to this version?", "$branch auf diese Version zurücksetzen?"), "${target.shortId} · ${target.subject}")
        Column(Modifier.fillMaxWidth().slot().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("The pack's files become exactly what they were in this version.", "Die Dateien des Packs werden genau wie in dieser Version."),
                style = MaterialTheme.typography.bodySmall)
            if (later > 0) Text(trn(later, "1 later version leaves $branch. It's kept in a backup variant.",
                "$later later versions leave $branch. They're kept in a backup variant.",
                "1 spätere Version verlässt $branch. Sie bleibt in einer Backup-Variante erhalten.",
                "$later spätere Versionen verlassen $branch. Sie bleiben in einer Backup-Variante erhalten."), style = MaterialTheme.typography.bodySmall)
            val lost = status.changes.size
            if (lost > 0) WarningText(trn(lost, "1 unsaved change is thrown away.", "$lost unsaved changes are thrown away.",
                "1 nicht gesicherte Änderung wird verworfen.", "$lost nicht gesicherte Änderungen werden verworfen."), color = MaterialTheme.colorScheme.error)
            if (online) Text(tr("Uploading overwrites $branch on $host with this version. Anyone else who has the later versions should reset too.",
                "Hochladen überschreibt $branch auf $host mit dieser Version. Wer die späteren Versionen schon hat, sollte auch zurücksetzen."),
                style = MaterialTheme.typography.bodySmall, color = extra.warning)
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
            BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { Text(tr("Cancel", "Abbrechen")) }
            if (online && canUpload) {
                BlockButton(variant = BlockVariant.Secondary, onClick = { onReset(false) }) { Text(tr("Only here", "Nur hier")) }
                BlockButton(variant = BlockVariant.Danger, onClick = { onReset(true) }) { IconLabel(Icons.RotateCcw, tr("Reset and upload", "Zurücksetzen und hochladen")) }
            } else BlockButton(variant = BlockVariant.Danger, onClick = { onReset(false) }) { IconLabel(Icons.RotateCcw, tr("Reset", "Zurücksetzen")) }
        }
    }
}

@Composable
private fun ResetDialog(status: GitStatus, linkedInstance: String?, onClose: () -> Unit, host: String = "GitHub", onReset: (thenSync: Boolean) -> Unit) {
    val extra = AppTheme.extra
    var thenSync by remember { mutableStateOf(linkedInstance != null) }
    Modal(onClose, width = 560.dp) {
        Text(tr("Reset to $host?", "Auf $host-Stand zurücksetzen?"), style = MaterialTheme.typography.titleLarge)
        Text(tr("The pack becomes exactly what's on $host.", "Das Pack wird genau das, was auf $host liegt."), color = extra.muted)
        Column(Modifier.fillMaxWidth().slot().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val lost = status.changes.size
            if (lost > 0) WarningText(trn(lost, "1 unsaved change is thrown away.", "$lost unsaved changes are thrown away.",
                "1 nicht gesicherte Änderung wird verworfen.", "$lost nicht gesicherte Änderungen werden verworfen."), color = MaterialTheme.colorScheme.error)
            if (status.ahead > 0) Text(trn(status.ahead, "1 saved version that isn't on $host is kept as a backup variant.",
                "${status.ahead} saved versions that aren't on $host are kept as a backup variant.",
                "1 gesicherte Version, die nicht auf $host ist, bleibt als Backup-Variante erhalten.",
                "${status.ahead} gesicherte Versionen, die nicht auf $host sind, bleiben als Backup-Variante erhalten."), style = MaterialTheme.typography.bodySmall)
            if (status.branch != null && status.branch !in setOf("main", "master")) Text(tr("Switches from ${status.branch} to main. ${status.branch} stays as it is.",
                "Wechselt von ${status.branch} zu main. ${status.branch} bleibt, wie er ist."), style = MaterialTheme.typography.bodySmall)
            if (lost == 0 && status.ahead == 0) Text(tr("Nothing unsaved here: this just takes what's new on $host.",
                "Hier ist nichts ungesichert: Das holt nur, was auf $host neu ist."), style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
        if (linkedInstance != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.clip(MaterialTheme.shapes.small).clickable { thenSync = !thenSync }.padding(end = 8.dp)) {
            Checkbox(thenSync, { thenSync = it })
            Column {
                Text(tr("Then update the instance", "Danach die Instanz aktualisieren"))
                Text(linkedInstance, style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
            BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { Text(tr("Cancel", "Abbrechen")) }
            BlockButton(variant = BlockVariant.Danger, onClick = { onReset(thenSync && linkedInstance != null) }) {
                IconLabel(Icons.Undo2, tr("Reset", "Zurücksetzen"))
            }
        }
    }
}


/**
 * Any Git server by its address. HTTPS asks for a token (saved in the system's password store, for
 * every pack on that server; optional when one is saved already); SSH goes through the installed git
 * and the user's keys. "Connect" checks that the server answers before anything changes.
 */
@Composable
internal fun OtherRemoteDialog(vm: GitViewModel, current: String?, asMirror: Boolean = false, onClose: () -> Unit) {
    val extra = AppTheme.extra
    val state by vm.other.collectAsState()
    LaunchedEffect(state) { if (state is GitViewModel.OtherRemote.Done) { vm.resetOther(); onClose() } }
    DisposableEffect(Unit) { onDispose { vm.resetOther() } }
    var url by remember { mutableStateOf(current.orEmpty()) }
    var token by remember { mutableStateOf("") }
    val host = GitHubAccount.hostOf(url.trim())
    val ssh = GitCli.isSsh(url.trim())
    val needsToken = !ssh && host != null && host != "github.com"
    val saved = needsToken && remember(host) { vm.hasTokenFor(host!!) }
    val checking = state is GitViewModel.OtherRemote.Checking
    WindowModal(onClose, width = 560.dp) {
        DialogTitle(when { asMirror -> tr("Add a mirror", "Spiegel hinzufügen"); current != null -> tr("Change the server", "Server ändern")
                else -> tr("Use another Git server", "Anderen Git-Server verwenden") },
            if (asMirror) tr("Every upload also goes here, e.g. a backup on your own server. Create an empty repository there first, then paste its address.",
                "Jedes Hochladen geht auch hierhin, z. B. als Backup auf deinem eigenen Server. Leg dort ein leeres Repository an und füge seine Adresse ein.")
            else tr("Gitea, Forgejo, GitLab or any other server. Create the repository there first, then paste its address.",
                "Gitea, Forgejo, GitLab oder jeder andere Server. Leg das Repository dort an und füge seine Adresse ein."))
        TextInput(url, { url = it; vm.resetOther() }, placeholder = "https://git.example.com/me/pack.git", enabled = !checking)
        if (url.isBlank()) Text(tr("or over SSH: git@git.example.com:me/pack.git", "oder über SSH: git@git.example.com:me/pack.git"),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        when {
            ssh -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppIcon(if (vm.hasGit) Icons.CircleCheck else Icons.TriangleAlert, if (vm.hasGit) MaterialTheme.colorScheme.primary else extra.warning, 14.dp)
                Text(if (vm.hasGit) tr("Uses your installed git and SSH keys. Nothing is saved here.", "Nutzt dein installiertes git und deine SSH-Keys. Hier wird nichts gespeichert.")
                    else tr("SSH needs git installed on this computer. Use the HTTPS address with a token instead.", "SSH braucht ein installiertes git. Nutze stattdessen die HTTPS-Adresse mit Token."),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
            needsToken -> {
                TextInput(token, { token = it; vm.resetOther() }, secret = true, enabled = !checking,
                    placeholder = if (saved) tr("Saved token for $host is used", "Gespeicherter Token für $host wird genutzt") else tr("Personal access token", "Persönlicher Zugriffstoken"))
                Text(tr("Needs read and write access to the repository. Saved in your system's password store for every pack on $host.",
                    "Braucht Lese- und Schreibrechte für das Repository. Wird im Passwortspeicher deines Systems abgelegt, für alle Packs auf $host."),
                    style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            }
        }
        (state as? GitViewModel.OtherRemote.Failed)?.let { WarningText(it.message, color = MaterialTheme.colorScheme.error) }
        DialogButtons(if (asMirror) tr("Add mirror", "Spiegel hinzufügen") else tr("Connect", "Verbinden"), { vm.useOtherRemote(url, token, asMirror) }, onClose,
            enabled = host != null && (!needsToken || saved || token.isNotBlank()) && (!ssh || vm.hasGit) && url.trim() != current, busy = checking)
    }
}
