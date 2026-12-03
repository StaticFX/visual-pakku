package dev.visualpakku.desktop.ui.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.model.PackId
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.state.PackListItem
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.theme.PixelSection
import dev.visualpakku.desktop.theme.Radii
import dev.visualpakku.desktop.theme.Spacing
import dev.visualpakku.desktop.ui.*

/**
 * Studio's home: the packs being made here, and where new ones start. A project is worked on in
 * Studio and released to the library, where players get only what was released.
 */
@Composable
fun StudioHome(
    projects: List<PackListItem.Loaded>,
    others: List<PackListItem.Loaded>,
    onOpen: (PackId) -> Unit,
    onNew: () -> Unit,
    onImport: () -> Unit,
    onBind: (PackId) -> Unit,
) {
    val extra = AppTheme.extra
    var bringIn by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 1280.dp).fillMaxSize().padding(horizontal = Spacing.pageH, vertical = Spacing.sm)) {
            Row(Modifier.height(44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppIcon(Icons.Sparkles, extra.base, 20.dp)
                Text(tr("Studio", "Studio"), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                BlockButton(variant = BlockVariant.Secondary, onClick = onImport) { IconLabel(Icons.FolderInput, tr("Start from a modpack", "Von einem Modpack starten")) }
                if (others.isNotEmpty()) BlockButton(variant = BlockVariant.Secondary, onClick = { bringIn = true }) { IconLabel(Icons.ArrowRight, tr("Bring a pack in", "Pack hereinholen")) }
                BlockButton(onClick = onNew) { IconLabel(Icons.Plus, tr("New project", "Neues Projekt")) }
            }
            Text(tr("Make packs here: mods, configs, quests, recipes. When a version is ready, release it: the library and your players get only what you released.",
                "Hier machst du Packs: Mods, Configs, Quests, Rezepte. Ist eine Version fertig, veröffentlichst du sie: Die Bibliothek und deine Spieler bekommen nur, was veröffentlicht ist."),
                style = MaterialTheme.typography.bodySmall, color = extra.muted, modifier = Modifier.padding(bottom = Spacing.lg))
            if (projects.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(80.dp).slot(corner = Radii.lg), contentAlignment = Alignment.Center) { AppIcon(Icons.Sparkles, extra.base, 36.dp) }
                    Text(tr("No projects yet", "Noch keine Projekte"), style = MaterialTheme.typography.headlineSmall)
                    Text(tr("Start a new pack, or bring one of your packs into Studio to keep working on it here.",
                        "Starte ein neues Pack oder hol eines deiner Packs ins Studio, um hier daran weiterzuarbeiten."), color = extra.muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BlockButton(onClick = onNew) { IconLabel(Icons.Plus, tr("New project", "Neues Projekt")) }
                        if (others.isNotEmpty()) BlockButton(variant = BlockVariant.Secondary, onClick = { bringIn = true }) { IconLabel(Icons.ArrowRight, tr("Bring a pack in", "Pack hereinholen")) }
                    }
                }
            } else {
                // per project: the last release and how much changed since (read from its git)
                val ids = projects.map { it.id }
                val status by produceState(emptyMap<PackId, ProjectStatus>(), ids) {
                    value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        ids.associateWith { id ->
                            val last = dev.visualpakku.core.studio.release.StudioReleases.releases(id.path).firstOrNull()
                            val c = dev.visualpakku.core.studio.release.StudioReleases.changesSince(id.path, last?.tag)
                            ProjectStatus(last?.version, c.added.size + c.removed.size + c.updated.size + c.otherFiles)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    @Composable fun h(t: String, w: Float) = Text(t, style = PixelSection, color = extra.muted, modifier = Modifier.weight(w))
                    h(trn(projects.size, "1 PROJECT", "${projects.size} PROJECTS", "1 PROJEKT", "${projects.size} PROJEKTE"), 2.4f)
                    h(tr("MINECRAFT", "MINECRAFT"), 1.4f); h(tr("RELEASED", "VERÖFFENTLICHT"), 1f); h(tr("SINCE THEN", "SEITDEM"), 1.2f)
                }
                androidx.compose.foundation.lazy.LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
                    items(projects.size, key = { projects[it].id.value }) { i -> val p = projects[i]; ProjectRow(p, status[p.id]) { onOpen(p.id) } }
                }
            }
        }
    }
    if (bringIn) Modal({ bringIn = false }, width = 560.dp) {
        DialogTitle(tr("Bring a pack into Studio", "Ein Pack ins Studio holen"),
            tr("You keep working on it in Studio. The library then shows what you release from there.", "Du arbeitest im Studio daran weiter. Die Bibliothek zeigt dann, was du von dort veröffentlichst."))
        Column(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            others.forEach { p ->
                Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { bringIn = false; onBind(p.id) }.padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PackAvatar(p.id.path, p.summary.name, size = 36.dp, corner = Radii.sm)
                    Column(Modifier.weight(1f)) {
                        Text(p.summary.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(facts(p), style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1)
                    }
                    AppIcon(Icons.ChevronRight, extra.muted, 14.dp)
                }
            }
        }
    }
}

private fun facts(p: PackListItem.Loaded) = (listOf("v${p.summary.version}") + p.summary.mcVersions.map { "Minecraft $it" } +
    p.summary.loaders.map { "${it.displayName} ${it.version}".trim() }).joinToString("  ·  ")

private class ProjectStatus(val released: String?, val changed: Int)

/** One project: what it is, what it runs on, what's released and what's waiting for the next release. */
@Composable
private fun ProjectRow(p: PackListItem.Loaded, st: ProjectStatus?, onClick: () -> Unit) {
    val extra = AppTheme.extra
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).panel().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(2.4f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PackAvatar(p.id.path, p.summary.name, size = 36.dp, corner = Radii.sm)
            Column {
                Text(p.summary.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("v${p.summary.version}", style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            }
        }
        Text((p.summary.mcVersions.firstOrNull() ?: "?") + "  " + p.summary.loaders.joinToString { it.displayName },
            style = MaterialTheme.typography.bodySmall, color = extra.muted, modifier = Modifier.weight(1.4f), maxLines = 1)
        Text(st?.released?.let { "v$it" } ?: if (st == null) "…" else tr("Not yet", "Noch nicht"),
            style = MaterialTheme.typography.bodySmall, color = if (st?.released != null) MaterialTheme.colorScheme.primary else extra.subtle, modifier = Modifier.weight(1f))
        Text(when {
            st == null -> "…"
            st.released == null -> tr("Everything", "Alles")
            st.changed == 0 -> tr("Nothing new", "Nichts Neues")
            else -> trn(st.changed, "1 change", "${st.changed} changes", "1 Änderung", "${st.changed} Änderungen")
        }, style = MaterialTheme.typography.bodySmall, color = if ((st?.changed ?: 0) > 0) extra.pending else extra.subtle, modifier = Modifier.weight(1.2f))
    }
}
