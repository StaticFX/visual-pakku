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
fun GitPanel(vm: GitViewModel, session: GitHubSession?, onLogin: () -> Unit, onOpenProject: (dev.visualpakku.core.changes.ProjectChange) -> Unit = {}) {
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
        } else Repo(vm, s.status, s.working, session, onLogin, onOpenProject)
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
        Text(tr("Sign in with GitHub for pull, push and new repos.", "Für Pull, Push und neue Repos mit GitHub anmelden."), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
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
        Text(tr("This pack is not versioned yet. Connect it to GitHub to back up changes and get them on other machines.", "Dieses Pack ist noch nicht versioniert. Verknüpfe es mit GitHub, um Änderungen zu sichern und auf anderen Rechnern zu holen."),
            color = extra.muted)
        LoginHint(session, onLogin)

        Column(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(tr("New repo on GitHub", "Neues Repo auf GitHub"), fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextInput(name, { name = it }, Modifier.weight(1f), placeholder = "repo-name", enabled = session != null)
                Segmented(listOf(true, false), private, { if (it) tr("Private", "Privat") else tr("Public", "Öffentlich") }, { private = it }, enabled = { session != null })
                BlockButton(
                    modifier = Modifier.hoverScale(1.03f), enabled = session != null && name.isNotBlank(),
                    onClick = { vm.createAndConnect(name.trim(), private) },
                ) { IconLabel(Icons.Plus, tr("Create & push", "Anlegen & pushen")) }
            }
        }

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
    onMove: () -> Unit, onDismiss: () -> Unit, repoUrl: String?,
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
                    dev.visualpakku.core.git.GitProblem.NO_PERMISSION -> trn(status.ahead, "Your commit can't be pushed", "Your ${status.ahead} commits can't be pushed",
                        "Dein Commit kann nicht gepusht werden", "Deine ${status.ahead} Commits können nicht gepusht werden")
                    dev.visualpakku.core.git.GitProblem.CONFLICT -> tr("Your commits and GitHub's change the same files", "Deine Commits und die auf GitHub ändern dieselben Dateien")
                    dev.visualpakku.core.git.GitProblem.DIVERGED -> tr("This branch and GitHub have gone separate ways", "Dieser Branch und GitHub sind auseinandergelaufen")
                },
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
            )
            if (problem != null) TextButton(onClick = onDismiss) { Text(tr("Hide", "Ausblenden")) }
        }
        Text(
            when (kind) {
                dev.visualpakku.core.git.GitProblem.NO_PERMISSION -> tr("You don't have permission to push to this repository. As long as your commits are only here, new commits from GitHub can't be pulled cleanly.",
                    "Du darfst in dieses Repo nicht pushen. Solange deine Commits nur hier liegen, lassen sich neue Commits von GitHub nicht sauber holen.")
                else -> tr("You have ${status.ahead} commit(s) GitHub doesn't, GitHub has ${status.behind} you don't. Nothing was changed.",
                    "Du hast ${status.ahead} Commit(s), die GitHub nicht hat, GitHub hat ${status.behind}, die du nicht hast. Es wurde nichts verändert.")
            },
            style = MaterialTheme.typography.bodySmall, color = extra.muted,
        )
        Text(
            tr("Moving your commits to a branch keeps them safe and puts this branch back to GitHub's state, so pulling works again. You can merge or share them later.",
                "Wenn du deine Commits in einen Branch verschiebst, bleiben sie erhalten und dieser Branch wird wieder auf den Stand von GitHub gesetzt, sodass Pull wieder funktioniert. Mergen oder teilen kannst du sie später."),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            BlockButton(onClick = onMove, enabled = !busy) { IconLabel(Icons.GitBranch, tr("Move my commits to a branch", "Meine Commits in einen Branch verschieben")) }
            if (kind == dev.visualpakku.core.git.GitProblem.NO_PERMISSION && repoUrl != null) TextButton(onClick = { openUrl(repoUrl) }) {
                IconLabel(Icons.ExternalLink, tr("Ask for access on GitHub", "Zugriff auf GitHub anfragen"))
            }
        }
    }
}

@Composable
private fun Repo(vm: GitViewModel, status: GitStatus, working: String?, session: GitHubSession?, onLogin: () -> Unit,
                 onOpenProject: (dev.visualpakku.core.changes.ProjectChange) -> Unit) {
    val extra = AppTheme.extra
    var message by remember { mutableStateOf("") }
    val busy = working != null

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LoginHint(session, onLogin)
            val problem by vm.problem.collectAsState()
            StuckCommits(problem, status, busy, onMove = vm::moveLocalCommits, onDismiss = vm::dismissProblem,
                repoUrl = dev.visualpakku.core.git.PackGit.webUrl(status.remoteUrl))
            // status bar
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if ("github.com" in status.remoteUrl.orEmpty()) PixelIcon(PixelIcons.GitHub, 18.dp, color = MaterialTheme.colorScheme.primary)
                else AppIcon(Icons.Link2, MaterialTheme.colorScheme.primary, 18.dp)
                Column(Modifier.weight(1f)) {
                    Text(status.remoteUrl?.removeSuffix(".git")?.substringAfter("github.com/") ?: tr("No remote", "Kein Remote"), fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Branch ${status.branch}", style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                }
                if (status.ahead > 0) Pill(tr("↑ ${status.ahead} to push", "↑ ${status.ahead} zu pushen"), MaterialTheme.colorScheme.primary, filled = true)
                if (status.behind > 0) Pill(tr("↓ ${status.behind} to pull", "↓ ${status.behind} zu holen"), MaterialTheme.colorScheme.secondary, filled = true)
                if (status.ahead == 0 && status.behind == 0 && status.hasUpstream) Pill(tr("in sync", "synchron"), extra.muted)
                val openUrl = LocalOpenUrl.current
                dev.visualpakku.core.git.PackGit.webUrl(status.remoteUrl)?.let { web ->
                    BlockButton(variant = BlockVariant.Secondary, onClick = { openUrl(web) }) {
                        IconLabel(Icons.ExternalLink, if ("github.com" in web) tr("Open on GitHub", "Auf GitHub öffnen") else tr("Open in browser", "Im Browser öffnen"))
                    }
                }
                WithTooltip(tr("Check GitHub (fetch)", "Mit GitHub abgleichen (fetch)")) {
                    BlockButton(variant = BlockVariant.Secondary, enabled = !busy, onClick = { vm.refresh(fetch = true) }) { AppIcon(Icons.RefreshCw, size = 16.dp) }
                }
                BlockButton(variant = BlockVariant.Secondary, enabled = !busy && session != null, onClick = vm::pull) {
                    IconLabel(Icons.Download, "Pull")
                }
                BlockButton(enabled = !busy && session != null && status.ahead > 0, onClick = vm::push) {
                    IconLabel(Icons.Upload, "Push")
                }
            }

            // changes to commit | history
            val history by vm.history.collectAsState()
            var showHistory by remember(vm) { mutableStateOf(status.isClean) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ViewTab(tr("Changes", "Änderungen"), status.changes.size.takeIf { it > 0 }, !showHistory) { showHistory = false }
                ViewTab(tr("History", "Verlauf"), history?.size, showHistory) { showHistory = true }
            }
            if (showHistory) GitHistory(history, Modifier.weight(1f).fillMaxWidth(), onOpenProject = onOpenProject)
            else if (status.isClean) Text(tr("Nothing to commit. Everything is saved in the history.", "Nichts zu committen. Alles ist im Verlauf gesichert."),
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
                TextInput(message, { message = it }, placeholder = tr("What did you change? (e.g. \"Updated Sodium\")", "Was hast du geändert? (z. B. „Sodium aktualisiert“)"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    BlockButton(variant = BlockVariant.Secondary, enabled = !busy && message.isNotBlank() && session != null,
                        onClick = { vm.commit(message, andPush = false); message = "" }) { IconLabel(Icons.Check, "Commit") }
                    BlockButton(enabled = !busy && message.isNotBlank() && session != null,
                        onClick = { vm.commit(message, andPush = true); message = "" }) { IconLabel(Icons.Upload, tr("Commit & push", "Commit & Push")) }
                    working?.let {
                        Spacer(Modifier.width(6.dp))
                        CircularProgressIndicator(Modifier.size(16.dp).align(Alignment.CenterVertically), strokeWidth = 2.dp)
                        Text("$it …", Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    }
                }
            }
        }

        // branches
        Column(Modifier.width(300.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Branches(vm, status, busy)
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
            Pill(tr("only on GitHub", "nur auf GitHub"), extra.subtle)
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
