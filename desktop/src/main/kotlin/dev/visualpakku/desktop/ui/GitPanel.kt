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

@Composable
fun GitPanel(
    vm: GitViewModel, session: GitHubSession?, onLogin: () -> Unit, onOpenProject: (dev.visualpakku.core.changes.ProjectChange) -> Unit = {},
    /** The linked launcher instance ("GDLauncher: Willy Brandtmeister"), null if none: offered for an update after a reset. */
    linkedInstance: String? = null, onSyncLauncher: () -> Unit = {},
) {
    val state by vm.state.collectAsState()
    when (val s = state) {
        GitState.Loading -> CenteredMessage(tr("Reading Git status …", "Lese Git-Status …"), icon = Icons.Link2)
        is GitState.Error -> CenteredMessage(tr("Git error", "Git-Fehler"), s.message, icon = Icons.TriangleAlert) {
            BlockButton(variant = BlockVariant.Secondary, onClick = { vm.refresh(false) }) { IconLabel(Icons.RefreshCw, tr("Try again", "Erneut versuchen")) }
        }
        is GitState.Ready -> if (!s.status.isRepo) Box(Modifier.fillMaxSize()) {
            Connect(vm, session, onLogin, s.working)
            val plan by vm.link.collectAsState()
            (plan as? dev.visualpakku.desktop.state.LinkPlan.Choose)?.let { LinkChoice(it, vm::linkKeepingMine, vm::linkTakingTheirs, vm::cancelLink) }
        } else Repo(vm, s.status, s.working, session, onLogin, onOpenProject, linkedInstance, onSyncLauncher)
    }
}

/** The repo already holds a pack: whose version should the folder use? */
@Composable
internal fun LinkChoice(plan: dev.visualpakku.desktop.state.LinkPlan.Choose, onMine: () -> Unit, onTheirs: () -> Unit, onCancel: () -> Unit) {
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
            DiffList(tr("Only in the repo", "Nur im Repo"), r.onlyTheirs, extra.warning, Modifier.weight(1f))
        }
        if (!plan.repo.canPush) WarningText(tr("You can't push to this repo. It's linked read-only; ask the owner to invite you to push.",
            "Du darfst in dieses Repo nicht pushen. Es wird nur lesend verknüpft; bitte den Besitzer um eine Einladung."))
        LinkOption(
            Icons.GitBranch, tr("Keep my version, as a new branch", "Meine Version behalten, als neuen Branch"),
            if (plan.repo.canPush) tr("Your files become a commit on top of $branch, on your own branch, and get pushed. Nothing of theirs changes. Merge it into $branch in the Git tab when you're ready.",
                "Deine Dateien werden ein Commit auf $branch, in einem eigenen Branch, und werden gepusht. An ihrem Stand ändert sich nichts. Später im Git-Tab in $branch mergen.")
            else tr("Your files become a commit on top of $branch on a local branch. Nothing is pushed.", "Deine Dateien werden ein Commit auf $branch in einem lokalen Branch. Es wird nichts gepusht."),
            recommended = true, onClick = onMine,
        )
        LinkOption(
            Icons.Download, tr("Use the repo's version", "Die Version aus dem Repo nehmen"),
            tr("This folder is replaced by $branch from the repo. Your current files are copied to a backup first.",
                "Dieser Ordner wird durch $branch aus dem Repo ersetzt. Deine aktuellen Dateien werden vorher in ein Backup kopiert."),
            recommended = false, onClick = onTheirs,
        )
        Row { Spacer(Modifier.weight(1f)); TextButton(onClick = onCancel) { Text(tr("Cancel", "Abbrechen")) } }
    }
}

@Composable
private fun DiffList(title: String, names: List<String>, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Column(modifier.clip(MaterialTheme.shapes.medium).background(AppTheme.extra.card).padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("$title (${names.size})", style = MaterialTheme.typography.labelMedium, color = AppTheme.extra.muted)
        names.take(6).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (names.size > 6) Text(tr("and ${names.size - 6} more", "und ${names.size - 6} weitere"), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle)
        if (names.isEmpty()) Text("–", style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle)
    }
}

@Composable
private fun LinkOption(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String, recommended: Boolean, onClick: () -> Unit) {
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
        Text(tr("Sign in with GitHub to put packs online and keep them in sync.", "Mit GitHub anmelden, um Packs online zu stellen und abzugleichen."), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        BlockButton(onClick = onLogin) { Text(tr("Sign in with GitHub", "Mit GitHub anmelden")) }
    }
}

@Composable
private fun Connect(vm: GitViewModel, session: GitHubSession?, onLogin: () -> Unit, working: String? = null) {
    val repos by vm.repos.collectAsState()
    val link by vm.link.collectAsState()
    val lookupError by vm.lookupError.collectAsState()
    var other by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(dev.visualpakku.desktop.state.NewPackViewModel.folderNameFor(vm.pack.name)) }
    var private by remember { mutableStateOf(true) }
    LaunchedEffect(session) { if (session != null) vm.loadRepos() }
    val extra = AppTheme.extra

    Column(Modifier.centered(760.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(tr("Put this pack online to back it up, keep versions and share it.", "Stell das Pack online, um es zu sichern, Versionen zu behalten und es zu teilen."),
            color = extra.muted)
        LoginHint(session, onLogin)

        Column(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(tr("Put online on GitHub", "Auf GitHub online stellen"), fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextInput(name, { name = it }, Modifier.weight(1f), placeholder = "repo-name", enabled = session != null)
                Segmented(listOf(true, false), private, { if (it) tr("Private", "Privat") else tr("Public", "Öffentlich") }, { private = it }, enabled = { session != null })
                BlockButton(
                    modifier = Modifier.hoverScale(1.03f), enabled = session != null && name.isNotBlank(),
                    onClick = { vm.createAndConnect(name.trim(), private) },
                ) { IconLabel(Icons.Plus, tr("Put online", "Online stellen")) }
            }
        }
        // not GitHub: any Git server by its address, with a token or SSH
        var otherOpen by remember { mutableStateOf(false) }
        TextLink(tr("Use another Git server…", "Anderen Git-Server verwenden…"), { otherOpen = true }, Icons.Server)
        if (otherOpen) OtherRemoteDialog(vm, current = null) { otherOpen = false }

        val busy = working ?: (link as? dev.visualpakku.desktop.state.LinkPlan.Checking)?.let { tr("Looking at ${it.repo.fullName} …", "Schaue mir ${it.repo.fullName} an …") }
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
                Text(tr("Link to an existing repo", "Mit einem bestehenden Repo verknüpfen"), fontWeight = FontWeight.SemiBold)
                Text(tr("Also someone else's, e.g. a friend's pack. If it already has a pack, you choose whose version to keep.",
                    "Auch fremde, z. B. das Pack von Freunden. Enthält es schon ein Pack, wählst du, welche Version bleibt."),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextInput(other, { other = it }, Modifier.weight(1f), placeholder = tr("owner/name or GitHub link", "owner/name oder GitHub-Link"), enabled = busy == null)
                    BlockButton(enabled = other.isNotBlank() && busy == null, onClick = { vm.lookUp(other) }) { IconLabel(Icons.Link2, tr("Link", "Verknüpfen")) }
                }
                lookupError?.let { WarningText(it, color = MaterialTheme.colorScheme.error) }
            }
            Text(tr("Or pick one of yours", "Oder eins von deinen auswählen"), style = MaterialTheme.typography.labelMedium, color = extra.muted)
            when (val list = repos) {
                null -> Text(tr("Loading repos …", "Lade Repos …"), color = extra.subtle, style = MaterialTheme.typography.bodySmall)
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
    problem: Pair<dev.visualpakku.core.git.GitProblem, String>?, status: GitStatus, busy: Boolean,
    onMove: () -> Unit, onDismiss: () -> Unit, repoUrl: String?, host: String = "GitHub",
) {
    val diverged = status.ahead > 0 && status.behind > 0
    if (problem == null && !diverged) return
    val kind = problem?.first ?: dev.visualpakku.core.git.GitProblem.DIVERGED
    val extra = AppTheme.extra
    val openUrl = LocalOpenUrl.current
    val error = MaterialTheme.colorScheme.error
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(error.copy(alpha = 0.10f)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppIcon(Icons.TriangleAlert, error, 18.dp)
            Text(
                when (kind) {
                    dev.visualpakku.core.git.GitProblem.NO_PERMISSION -> trn(status.ahead, "Your version can't be uploaded", "Your ${status.ahead} versions can't be uploaded",
                        "Deine Version kann nicht hochgeladen werden", "Deine ${status.ahead} Versionen können nicht hochgeladen werden")
                    dev.visualpakku.core.git.GitProblem.CONFLICT -> tr("Your versions and the ones online change the same files", "Deine Versionen und die online ändern dieselben Dateien")
                    dev.visualpakku.core.git.GitProblem.DIVERGED -> tr("Your versions and the ones online went separate ways", "Deine Versionen und die online sind auseinandergelaufen")
                },
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
            )
            if (problem != null) TextButton(onClick = onDismiss) { Text(tr("Hide", "Ausblenden")) }
        }
        Text(
            when (kind) {
                dev.visualpakku.core.git.GitProblem.NO_PERMISSION -> tr("You can't upload to this pack online. Keep your versions apart to get new ones again.",
                    "Du darfst in dieses Pack online nichts hochladen. Leg deine Versionen beiseite, um wieder neue zu holen.")
                else -> tr("${status.ahead} only here, ${status.behind} only online. Nothing was changed.",
                    "${status.ahead} nur hier, ${status.behind} nur online. Es wurde nichts verändert.")
            },
            style = MaterialTheme.typography.bodySmall, color = extra.muted,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            BlockButton(onClick = onMove, enabled = !busy) { IconLabel(Icons.GitBranch, tr("Keep mine as a separate branch", "Meine als eigenen Zweig behalten")) }
            if (kind == dev.visualpakku.core.git.GitProblem.NO_PERMISSION && repoUrl != null) TextButton(onClick = { openUrl(repoUrl) }) {
                IconLabel(Icons.ExternalLink, tr("Ask for access on $host", "Zugriff auf $host anfragen"))
            }
        }
    }
}

@Composable
private fun Repo(vm: GitViewModel, status: GitStatus, working: String?, session: GitHubSession?, onLogin: () -> Unit,
                 onOpenProject: (dev.visualpakku.core.changes.ProjectChange) -> Unit, linkedInstance: String?, onSyncLauncher: () -> Unit) {
    val host = vm.hostName
    val extra = AppTheme.extra
    var message by remember { mutableStateOf("") }
    val busy = working != null
    var confirmReset by remember { mutableStateOf(false) }
    var otherOpen by remember { mutableStateOf(false) }
    var mirrorOpen by remember { mutableStateOf(false) }
    if (otherOpen) OtherRemoteDialog(vm, current = status.remoteUrl) { otherOpen = false }
    if (mirrorOpen) OtherRemoteDialog(vm, current = null, asMirror = true) { mirrorOpen = false }
    Box(Modifier.fillMaxSize()) {

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!vm.worksWithoutLogin) LoginHint(session, onLogin)
            val problem by vm.problem.collectAsState()
            StuckCommits(problem, status, busy, onMove = vm::moveLocalCommits, onDismiss = vm::dismissProblem, host = vm.hostName,
                repoUrl = dev.visualpakku.core.git.PackGit.webUrl(status.remoteUrl))
            // status bar
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if ("github.com" in status.remoteUrl.orEmpty()) PixelIcon(PixelIcons.GitHub, 18.dp, color = MaterialTheme.colorScheme.primary)
                else AppIcon(Icons.Link2, MaterialTheme.colorScheme.primary, 18.dp)
                Column(Modifier.weight(1f)) {
                    Text(status.remoteUrl?.removeSuffix(".git")?.let { u -> if ("github.com" in u) u.substringAfter("github.com").drop(1) else u.substringAfter("://").substringAfter('@') }
                        ?: tr("No remote", "Kein Remote"), fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Branch ${status.branch}", style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                }
                if (status.ahead > 0) Pill(tr("↑${status.ahead} to upload", "↑${status.ahead} hochzuladen"), MaterialTheme.colorScheme.primary, filled = true)
                if (status.behind > 0) Pill(tr("↓${status.behind} new", "↓${status.behind} neu"), MaterialTheme.colorScheme.secondary, filled = true)
                if (status.ahead == 0 && status.behind == 0 && status.hasUpstream) Pill(tr("up to date", "aktuell"), extra.muted)
                val openUrl = LocalOpenUrl.current
                dev.visualpakku.core.git.PackGit.webUrl(status.remoteUrl)?.let { web ->
                    BlockButton(variant = BlockVariant.Secondary, onClick = { openUrl(web) }) {
                        IconLabel(Icons.ExternalLink, tr("Open on $host", "Auf $host öffnen"))
                    }
                }
                if (status.remoteUrl != null) WithTooltip(tr("Throw away what's only here and take $host's main branch", "Verwerfen, was nur hier ist, und den main-Branch von $host nehmen")) {
                    BlockButton(variant = BlockVariant.Secondary, enabled = !busy, onClick = { confirmReset = true }) {
                        IconLabel(Icons.Undo2, tr("Reset to $host…", "Auf $host-Stand…"))
                    }
                }
                BlockButton(variant = if (status.ahead > 0 || status.behind > 0) BlockVariant.Primary else BlockVariant.Secondary,
                    enabled = !busy && (session != null || vm.worksWithoutLogin) && status.remoteUrl != null, onClick = vm::sync) {
                    IconLabel(Icons.RefreshCw, tr("Sync", "Abgleichen"))
                }
            }

            RemotesCard(vm, busy, onChangeMain = { otherOpen = true }, onAddMirror = { mirrorOpen = true })

            // changes to commit | history
            val history by vm.history.collectAsState()
            var showHistory by remember(vm) { mutableStateOf(status.isClean) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ViewTab(tr("Unsaved", "Nicht gesichert"), status.changes.size.takeIf { it > 0 }, !showHistory) { showHistory = false }
                ViewTab(tr("Versions", "Versionen"), history?.size, showHistory) { showHistory = true }
            }
            if (showHistory) GitHistory(history, Modifier.weight(1f).fillMaxWidth(), onOpenProject = onOpenProject)
            else if (status.isClean) Text(tr("All saved.", "Alles gesichert."),
                color = extra.muted, style = MaterialTheme.typography.bodySmall)
            else {
                LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    items(status.changes.entries.sortedBy { it.key }, key = { it.key }) { (path, change) ->
                        Row(
                            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(extra.card).padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val (label, color) = when (change) {
                                FileChange.ADDED, FileChange.UNTRACKED -> tr("new", "neu") to MaterialTheme.colorScheme.secondary
                                FileChange.MODIFIED -> tr("modified", "geändert") to MaterialTheme.colorScheme.primary
                                FileChange.REMOVED -> tr("deleted", "gelöscht") to MaterialTheme.colorScheme.error
                                FileChange.CONFLICT -> tr("conflict", "Konflikt") to extra.warning
                            }
                            Box(Modifier.width(76.dp)) { Pill(label, color, filled = true) }
                            Text(path, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                TextInput(message, { message = it }, placeholder = tr("What changed? e.g. Updated Sodium", "Was hat sich geändert? z. B. Sodium aktualisiert"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    // saving uploads right away when the pack is online; most people never want a local-only version
                    val online = status.remoteUrl != null && status.hasUpstream
                    BlockButton(enabled = !busy && message.isNotBlank() && session != null,
                        onClick = { vm.commit(message, andPush = online); message = "" }) { IconLabel(Icons.Check, tr("Save version", "Version sichern")) }
                    if (online) TextButton(enabled = !busy && message.isNotBlank() && session != null,
                        onClick = { vm.commit(message, andPush = false); message = "" }) { Text(tr("Save without uploading", "Ohne Hochladen sichern")) }
                    working?.let {
                        Spacer(Modifier.width(6.dp))
                        CircularProgressIndicator(Modifier.size(16.dp).align(Alignment.CenterVertically), strokeWidth = 2.dp)
                        Text("$it …", Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    }
                }
            }
        }

        // branches: an advanced thing, shown when there are several (or on request)
        val info by vm.branches.collectAsState()
        var showBranches by remember(vm) { mutableStateOf(false) }
        val several = (info?.local?.size ?: 0) > 1 || (info?.remoteOnly?.isNotEmpty() == true)
        if (several || showBranches) Column(Modifier.width(280.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Branches(vm, status, busy)
        }
    }
    if (confirmReset) ResetDialog(status, linkedInstance, onClose = { confirmReset = false }, host = vm.hostName) { thenSync ->
        confirmReset = false
        vm.resetToRemote(onDone = { if (thenSync) onSyncLauncher() })
    }
    }
}

/** "Reset to GitHub": what gets thrown away, what's kept, and optionally updating the launcher afterwards. */
@Composable
private fun ResetDialog(status: GitStatus, linkedInstance: String?, onClose: () -> Unit, host: String = "GitHub", onReset: (thenSync: Boolean) -> Unit) {
    val extra = AppTheme.extra
    var thenSync by remember { mutableStateOf(linkedInstance != null) }
    Modal(onClose, width = 560.dp) {
        Text(tr("Reset to $host?", "Auf $host-Stand zurücksetzen?"), style = MaterialTheme.typography.titleLarge)
        Text(tr("The pack becomes exactly what the main branch on $host has.", "Das Pack wird genau das, was der main-Branch auf $host hat."), color = extra.muted)
        Column(Modifier.fillMaxWidth().slot().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val lost = status.changes.size
            if (lost > 0) WarningText(trn(lost, "1 unsaved change is thrown away.", "$lost unsaved changes are thrown away.",
                "1 nicht gesicherte Änderung wird verworfen.", "$lost nicht gesicherte Änderungen werden verworfen."), color = MaterialTheme.colorScheme.error)
            if (status.ahead > 0) Text(trn(status.ahead, "1 saved version that isn't on $host is kept on a backup branch.",
                "${status.ahead} saved versions that aren't on $host are kept on a backup branch.",
                "1 gesicherte Version, die nicht auf $host ist, bleibt in einem Backup-Branch.",
                "${status.ahead} gesicherte Versionen, die nicht auf $host sind, bleiben in einem Backup-Branch."), style = MaterialTheme.typography.bodySmall)
            if (status.branch != null && status.branch !in setOf("main", "master")) Text(tr("Switches from ${status.branch} to main; ${status.branch} stays as it is.",
                "Wechselt von ${status.branch} zu main; ${status.branch} bleibt wie er ist."), style = MaterialTheme.typography.bodySmall)
            if (lost == 0 && status.ahead == 0) Text(tr("Nothing unsaved here: this just takes what's new on $host.",
                "Hier ist nichts ungesichert: Das holt nur, was auf $host neu ist."), style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
        if (linkedInstance != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.clip(MaterialTheme.shapes.small).clickable { thenSync = !thenSync }.padding(end = 8.dp)) {
            Checkbox(thenSync, { thenSync = it })
            Column {
                Text(tr("Then update the launcher instance", "Danach die Launcher-Instanz aktualisieren"))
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


@Composable
private fun ViewTab(label: String, count: Int?, selected: Boolean, onClick: () -> Unit) {
    val extra = AppTheme.extra
    Row(
        Modifier.clip(MaterialTheme.shapes.medium)
            .background(if (selected) extra.card else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (selected) MaterialTheme.colorScheme.onSurface else extra.muted,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        count?.let { Text("$it", style = MaterialTheme.typography.labelSmall, color = extra.subtle) }
    }
}

@Composable
private fun Branches(vm: GitViewModel, status: GitStatus, busy: Boolean) {
    val host = vm.hostName
    val info by vm.branches.collectAsState()
    val extra = AppTheme.extra
    var newName by remember { mutableStateOf("") }
    val b = info ?: return
    Text("BRANCHES", style = MaterialTheme.typography.labelSmall, color = extra.muted)
    for (name in b.local) {
        val current = name == b.current
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                .background(if (current) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else extra.card)
                .then(if (!current && !busy) Modifier.hoverScale(1.01f).clickable { vm.checkout(name) } else Modifier)
                .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(name, Modifier.weight(1f), fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (current) Pill(tr("current", "aktuell"), MaterialTheme.colorScheme.primary)
            else {
                IconAction(Icons.ArrowLeft, tr("Merge into ${b.current}", "In ${b.current} mergen"), enabled = !busy) { vm.merge(name) }
                IconAction(Icons.Trash2, tr("Delete", "Löschen"), enabled = !busy) { vm.deleteBranch(name) }
            }
        }
    }
    for (name in b.remoteOnly) {
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(extra.card)
                .then(if (!busy) Modifier.hoverScale(1.01f).clickable { vm.checkout(name) } else Modifier)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(name, Modifier.weight(1f), color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Pill(tr("only on $host", "nur auf $host"), extra.subtle)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextInput(newName, { newName = it }, Modifier.weight(1f), placeholder = tr("new-branch", "neuer-branch"))
        WithTooltip(tr("Create branch and switch", "Branch anlegen und wechseln")) {
            BlockButton(variant = BlockVariant.Secondary, enabled = !busy && newName.isNotBlank(), onClick = { vm.createBranch(newName); newName = "" }) {
                AppIcon(Icons.Plus, size = 16.dp)
            }
        }
    }
    if (status.changes.values.any { it != FileChange.UNTRACKED }) Text(tr("Can't switch with uncommitted changes.", "Mit ungesicherten Änderungen ist kein Wechsel möglich."), style = MaterialTheme.typography.labelSmall, color = extra.subtle)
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
    val host = dev.visualpakku.desktop.state.GitHubAccount.hostOf(url.trim())
    val ssh = dev.visualpakku.core.git.GitCli.isSsh(url.trim())
    val needsToken = !ssh && host != null && host != "github.com"
    val saved = needsToken && remember(host) { vm.hasTokenFor(host!!) }
    val checking = state is GitViewModel.OtherRemote.Checking
    WindowModal(onClose, width = 560.dp) {
        DialogTitle(when { asMirror -> tr("Add a mirror", "Spiegel hinzufügen"); current != null -> tr("Change the main remote", "Haupt-Remote ändern")
                else -> tr("Use another Git server", "Anderen Git-Server verwenden") },
            if (asMirror) tr("Every push also goes here, e.g. a backup on your own server. Make an empty repository there first, then paste its address.",
                "Jeder Push geht auch hierhin, z. B. als Backup auf deinem eigenen Server. Leg dort ein leeres Repo an und füge seine Adresse ein.")
            else tr("Gitea, Forgejo, GitLab or any other server. Make the repository there first, then paste its address.",
                "Gitea, Forgejo, GitLab oder jeder andere Server. Leg das Repo dort an und füge seine Adresse ein."))
        TextInput(url, { url = it; vm.resetOther() }, placeholder = "https://git.example.com/me/pack.git", enabled = !checking)
        if (url.isBlank()) Text(tr("or over SSH: git@git.example.com:me/pack.git", "oder über SSH: git@git.example.com:me/pack.git"),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        when {
            ssh -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppIcon(if (vm.hasGit) Icons.CircleCheck else Icons.TriangleAlert, if (vm.hasGit) MaterialTheme.colorScheme.primary else extra.warning, 14.dp)
                Text(if (vm.hasGit) tr("SSH: uses your installed git and your SSH keys. Nothing is saved here.", "SSH: nutzt dein installiertes git und deine SSH-Keys. Hier wird nichts gespeichert.")
                    else tr("SSH needs git installed on this computer. Use the HTTPS address with a token instead.", "SSH braucht ein installiertes git. Nutze stattdessen die HTTPS-Adresse mit Token."),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
            needsToken -> {
                TextInput(token, { token = it; vm.resetOther() }, secret = true, enabled = !checking,
                    placeholder = if (saved) tr("Saved token for $host is used", "Gespeicherter Token für $host wird genutzt") else tr("Personal access token", "Persönlicher Zugriffstoken"))
                Text(tr("Needs read and write access to the repository. Saved in your system's password store, for every pack on $host.",
                    "Braucht Lese- und Schreibrechte für das Repo. Wird im Passwortspeicher deines Systems abgelegt, für alle Packs auf $host."),
                    style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            }
        }
        (state as? GitViewModel.OtherRemote.Failed)?.let { WarningText(it.message, color = MaterialTheme.colorScheme.error) }
        DialogButtons(if (asMirror) tr("Add mirror", "Spiegel hinzufügen") else tr("Connect", "Verbinden"), { vm.useOtherRemote(url, token, asMirror) }, onClose,
            enabled = host != null && (!needsToken || saved || token.isNotBlank()) && (!ssh || vm.hasGit) && url.trim() != current, busy = checking)
    }
}


/**
 * The pack's remotes: the main one (pull, status, reset) and its mirrors, which get every push.
 * Each mirror says whether it's up to date; it can become the main one or be removed.
 */
@Composable
private fun RemotesCard(vm: GitViewModel, busy: Boolean, onChangeMain: () -> Unit, onAddMirror: () -> Unit) {
    val extra = AppTheme.extra
    val remotes by vm.remotes.collectAsState()
    if (remotes.isEmpty()) return
    fun short(url: String) = url.removeSuffix(".git").substringAfter("://").substringAfter('@').replaceFirst(':', '/')
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Remotes", "Remotes"), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (remotes.size > 1) TextLink(tr("Check mirrors", "Spiegel prüfen"), vm::checkMirrors, Icons.RefreshCw, enabled = !busy)
            Spacer(Modifier.width(16.dp))
            TextLink(tr("Add mirror…", "Spiegel hinzufügen…"), onAddMirror, Icons.Plus, enabled = !busy)
        }
        remotes.forEach { r ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.width(92.dp)) {
                    when {
                        r.main -> Pill(tr("main", "Haupt"), MaterialTheme.colorScheme.primary)
                        r.state == dev.visualpakku.core.git.PackGit.MirrorState.IN_SYNC -> Pill(tr("up to date", "aktuell"), extra.muted)
                        r.state == dev.visualpakku.core.git.PackGit.MirrorState.BEHIND -> Pill(tr("behind", "veraltet"), extra.warning)
                        r.state == dev.visualpakku.core.git.PackGit.MirrorState.UNREACHABLE -> Pill(tr("unreachable", "nicht erreichbar"), MaterialTheme.colorScheme.error)
                        else -> Pill(tr("mirror", "Spiegel"), extra.subtle)
                    }
                }
                Text(short(r.url), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (r.main) TextLink(tr("Change…", "Ändern…"), onChangeMain, enabled = !busy)
                else {
                    TextLink(tr("Make main", "Zum Haupt-Remote"), { vm.makeMain(r.name) }, enabled = !busy)
                    Spacer(Modifier.width(12.dp))
                    TextLink(tr("Remove", "Entfernen"), { vm.removeMirror(r.name) }, enabled = !busy, color = extra.muted)
                }
            }
        }
    }
}
