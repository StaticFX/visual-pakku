package dev.visualpakku.desktop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.core.model.SearchHit
import dev.visualpakku.core.resync.ResyncFinding
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import kotlinx.coroutines.launch

/**
 * "Find on external sources": what Modrinth and CurseForge have for this mod. The exact file, when
 * the background check already matched it, comes first; then projects by name, each with Link for
 * the platforms the mod doesn't have yet. Linking plans it like any other change.
 */
@Composable
fun FindSourcesDialog(
    project: ProjectEntry, details: PackDetails,
    /** The background check's match for exactly this file, if any. */
    found: ResyncFinding?,
    onLinkFound: (ResyncFinding) -> Unit,
    search: suspend (ProjectEntry) -> List<SearchHit>,
    /** Plans the link; returns why it didn't work, or null. */
    onLink: suspend (Platform, String) -> String?,
    hasCurseForgeKey: Boolean,
    onBrowseCurseForge: () -> Unit,
    onLinkByHand: () -> Unit,
    onClose: () -> Unit,
) {
    val extra = AppTheme.extra
    val scope = rememberCoroutineScope()
    var hits by remember(project.id) { mutableStateOf<List<SearchHit>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var linking by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(project.id) {
        // other projects of the pack are no candidates: linking would make a duplicate
        val taken = details.projects.filter { it.id != project.id }.flatMap { it.slugs.values }.map { it.lowercase() }.toSet()
        hits = search(project).filter { h -> h.slugs.values.none { it.lowercase() in taken } }
    }
    val missing = listOf(Platform.MODRINTH, Platform.CURSEFORGE).filter { it !in project.slugs }

    Modal(onClose, width = 600.dp) {
        DialogTitle(tr("Find on external sources", "In externen Quellen suchen"), project.name)
        found?.let { f ->
            Row(Modifier.fillMaxWidth().slot(focused = true).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 16.dp)
                Text(when (f) {
                    is ResyncFinding.LocalFileOnPlatform -> tr("This exact file is on ${f.platforms.joinToString(" and ") { it.displayName }}.",
                        "Genau diese Datei gibt es auf ${f.platforms.joinToString(" und ") { it.displayName }}.")
                    is ResyncFinding.AlsoOnPlatform -> tr("Also on ${f.platform.displayName} as ${f.foundName}.", "Auch auf ${f.platform.displayName} als ${f.foundName}.")
                }, Modifier.weight(1f))
                BlockButton(onClick = { onLinkFound(f); onClose() }) { IconLabel(Icons.Link2, tr("Link", "Verknüpfen")) }
            }
        }
        when (val list = hits) {
            null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Text(if (hasCurseForgeKey) tr("Looking on Modrinth and CurseForge …", "Suche auf Modrinth und CurseForge …")
                    else tr("Looking on Modrinth …", "Suche auf Modrinth …"), color = extra.muted)
            }
            else -> if (list.isEmpty()) Text(tr("Nothing with that name found.", "Nichts mit diesem Namen gefunden."), color = extra.muted)
            else Column(Modifier.heightIn(max = 340.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                list.forEach { h ->
                    Row(Modifier.fillMaxWidth().slot().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ProjectIcon(h.iconUrl, h.name, 32.dp, 6.dp)
                        Column(Modifier.weight(1f)) {
                            Text(h.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(h.author.takeIf { it.isNotBlank() }?.let { tr("by $it", "von $it") } ?: h.summary,
                                style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        // one Link per platform the mod is still missing
                        missing.filter { it in h.slugs }.forEach { pl ->
                            BlockButton(variant = BlockVariant.Secondary, enabled = linking == null, onClick = {
                                linking = h.key + pl
                                scope.launch {
                                    error = onLink(pl, h.slugs.getValue(pl))
                                    linking = null
                                    if (error == null) onClose()
                                }
                            }) {
                                if (linking == h.key + pl) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                                else { PixelIcon(PixelIcons.of(pl), 14.dp, color = platformColor(pl)); Spacer(Modifier.width(6.dp)); Text(tr("Link", "Verknüpfen")) }
                            }
                        }
                    }
                }
            }
        }
        error?.let { WarningText(it, color = MaterialTheme.colorScheme.error) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TextLink(tr("Link to existing source…", "Mit bestehender Quelle verknüpfen…"), onLinkByHand, Icons.Link2)
            if (!hasCurseForgeKey && Platform.CURSEFORGE in missing) TextLink(tr("Search on curseforge.com", "Auf curseforge.com suchen"), { onBrowseCurseForge(); onClose() }, Icons.ExternalLink)
            Spacer(Modifier.weight(1f))
            BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { Text(tr("Close", "Schließen")) }
        }
    }
}

/** What to search for: a local file's name without its extension and version ("createDismantle-1.0.0.jar" -> "create Dismantle"). */
fun sourceQuery(project: ProjectEntry): String {
    if (!project.isLocal) return project.name
    val stem = project.name.substringBeforeLast('.').split('-', '_', '+', ' ')
        .takeWhile { part -> part.isNotEmpty() && !part.first().isDigit() && part.lowercase() !in setOf("mc", "fabric", "forge", "neoforge", "quilt") }
        .joinToString(" ")
    return stem.replace(Regex("([a-z])([A-Z])"), "$1 $2").ifBlank { project.name }
}
