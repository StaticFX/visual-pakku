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
fun GitPanel(vm: GitViewModel, session: GitHubSession?, onLogin: () -> Unit) {
    val state by vm.state.collectAsState()
    when (val s = state) {
        GitState.Loading -> CenteredMessage(tr("Reading Git status …", "Lese Git-Status …"), icon = Icons.Link2)
        is GitState.Error -> CenteredMessage(tr("Git error", "Git-Fehler"), s.message, icon = Icons.TriangleAlert) {
            BlockButton(variant = BlockVariant.Secondary, onClick = { vm.refresh(false) }) { IconLabel(Icons.RefreshCw, tr("Try again", "Erneut versuchen")) }
        }
        is GitState.Ready -> if (!s.status.isRepo) Connect(vm, session, onLogin) else Repo(vm, s.status, s.working, session, onLogin)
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
private fun Connect(vm: GitViewModel, session: GitHubSession?, onLogin: () -> Unit) {
    val repos by vm.repos.collectAsState()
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

        if (session != null) {
            Text(tr("Or connect an existing, empty repo", "Oder ein bestehendes, leeres Repo verknüpfen"), style = MaterialTheme.typography.labelMedium, color = extra.muted)
            when (val list = repos) {
                null -> Text(tr("Loading repos …", "Lade Repos …"), color = extra.subtle, style = MaterialTheme.typography.bodySmall)
                else -> LazyColumn(Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(list, key = { it.fullName }) { repo ->
                        Row(
                            Modifier.fillMaxWidth().hoverScale(1.006f).clip(MaterialTheme.shapes.medium).background(extra.card)
                                .clickable { vm.connectExisting(repo) }.padding(horizontal = 12.dp, vertical = 9.dp),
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
        }
    }
}

@Composable
private fun Repo(vm: GitViewModel, status: GitStatus, working: String?, session: GitHubSession?, onLogin: () -> Unit) {
    val extra = AppTheme.extra
    var message by remember { mutableStateOf("") }
    val busy = working != null

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LoginHint(session, onLogin)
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

            // changes + commit
            Text(
                if (status.isClean) tr("NO CHANGES", "KEINE ÄNDERUNGEN") else tr("CHANGES  ${status.changes.size}", "ÄNDERUNGEN  ${status.changes.size}"),
                style = MaterialTheme.typography.labelSmall, color = extra.muted,
            )
            if (!status.isClean) {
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

        // branches + history
        Column(Modifier.width(320.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Branches(vm, status, busy)
            Spacer(Modifier.height(8.dp))
            Text(tr("HISTORY", "VERLAUF"), style = MaterialTheme.typography.labelSmall, color = extra.muted)
            val fmt = remember { DateTimeFormatter.ofPattern("dd.MM. HH:mm").withZone(ZoneId.systemDefault()) }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(status.recent, key = { it.id }) { c ->
                    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(extra.card).padding(horizontal = 10.dp, vertical = 7.dp)) {
                        Text(c.message, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        Text("${c.author} · ${fmt.format(Instant.ofEpochSecond(c.timeEpochSeconds))} · ${c.id}",
                            style = MaterialTheme.typography.labelSmall, color = extra.subtle)
                    }
                }
            }
        }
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
