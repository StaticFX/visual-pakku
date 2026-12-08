package dev.visualpakku.desktop.ui.studio

import dev.visualpakku.core.i18n.S

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
                Text(S.studio, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                BlockButton(variant = BlockVariant.Secondary, onClick = onImport) { IconLabel(Icons.FolderInput, S.startFrom) }
                if (others.isNotEmpty()) BlockButton(variant = BlockVariant.Secondary, onClick = { bringIn = true }) { IconLabel(Icons.ArrowRight, S.bringPack) }
                BlockButton(onClick = onNew) { IconLabel(Icons.Plus, S.newProject) }
            }
            Text(S.makePacks,
                style = MaterialTheme.typography.bodySmall, color = extra.muted, modifier = Modifier.padding(bottom = Spacing.lg))
            if (projects.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(80.dp).slot(corner = Radii.lg), contentAlignment = Alignment.Center) { AppIcon(Icons.Sparkles, extra.base, 36.dp) }
                    Text(S.noProjects, style = MaterialTheme.typography.headlineSmall)
                    Text(S.startNew, color = extra.muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BlockButton(onClick = onNew) { IconLabel(Icons.Plus, S.newProject) }
                        if (others.isNotEmpty()) BlockButton(variant = BlockVariant.Secondary, onClick = { bringIn = true }) { IconLabel(Icons.ArrowRight, S.bringPack) }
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
                    h(S.pROJECTS(projects.size), 2.4f)
                    h(S.minecraft, 1.4f); h(S.released, 1f); h(S.since, 1.2f)
                }
                androidx.compose.foundation.lazy.LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
                    items(projects.size, key = { projects[it].id.value }) { i -> val p = projects[i]; ProjectRow(p, status[p.id]) { onOpen(p.id) } }
                }
            }
        }
    }
    if (bringIn) Modal({ bringIn = false }, width = 560.dp) {
        DialogTitle(S.bringPackInto,
            S.keepWorking)
        Column(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            others.forEach { p ->
                ListRow(p.summary.name, subtitle = facts(p), leading = { PackAvatar(p.id.path, p.summary.name, size = 36.dp, corner = Radii.sm) },
                    trailing = { AppIcon(Icons.ChevronRight, extra.muted, 14.dp) }) { bringIn = false; onBind(p.id) }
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
        Text(st?.released?.let { "v$it" } ?: if (st == null) "…" else S.notYet,
            style = MaterialTheme.typography.bodySmall, color = if (st?.released != null) MaterialTheme.colorScheme.primary else extra.subtle, modifier = Modifier.weight(1f))
        Text(when {
            st == null -> "…"
            st.released == null -> S.everything
            st.changed == 0 -> S.nothing
            else -> S.changesAenderungen(st.changed)
        }, style = MaterialTheme.typography.bodySmall, color = if ((st?.changed ?: 0) > 0) extra.pending else extra.subtle, modifier = Modifier.weight(1.2f))
    }
}
