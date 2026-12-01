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
import dev.visualpakku.core.local.ModMetadata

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
    search: suspend (ProjectEntry) -> SourceSearch,
    /** Plans the link; returns why it didn't work, or null. */
    onLink: suspend (Platform, String) -> String?,
    hasCurseForgeKey: Boolean,
    onBrowseCurseForge: () -> Unit,
    onLinkByHand: () -> Unit,
    onClose: () -> Unit,
    /** The page of what [found] found. */
    foundPage: String? = null,
) {
    val extra = AppTheme.extra
    val openUrl = LocalOpenUrl.current
    val scope = rememberCoroutineScope()
    var hits by remember(project.id) { mutableStateOf<List<SearchHit>?>(null) }
    var identity by remember(project.id) { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var linking by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(project.id) {
        // other projects of the pack are no candidates: linking would make a duplicate
        val taken = details.projects.filter { it.id != project.id }.flatMap { it.slugs.values }.map { it.lowercase() }.toSet()
        val r = search(project)
        identity = r.identity
        hits = r.hits.filter { h -> h.slugs.values.none { it.lowercase() in taken } }
    }
    val missing = listOf(Platform.MODRINTH, Platform.CURSEFORGE).filter { it !in project.slugs }

    Modal(onClose, width = 600.dp) {
        // what the mod file says it is, else the file's name
        DialogTitle(tr("Find sources", "Quellen suchen"), identity ?: project.name)
        found?.let { f ->
            val platform = when (f) {
                is ResyncFinding.LocalFileOnPlatform -> f.platforms.minBy { it.ordinal }
                is ResyncFinding.AlsoOnPlatform -> f.platform
            }
            Row(Modifier.fillMaxWidth().slot(focused = true).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PixelIcon(PixelIcons.of(platform), 18.dp, color = platformColor(platform))
                Column(Modifier.weight(1f)) {
                    Text(when (f) { is ResyncFinding.LocalFileOnPlatform -> f.name; is ResyncFinding.AlsoOnPlatform -> f.foundName },
                        fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (f is ResyncFinding.LocalFileOnPlatform && f.byName) tr("Same mod", "Derselbe Mod") else tr("Exact match", "Genau diese Datei"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                (f as? ResyncFinding.LocalFileOnPlatform)?.takeIf { it.blocked }?.let {
                    WithTooltip(tr("Its author doesn't allow downloads through other apps. Your copy is kept.",
                        "Der Autor erlaubt keine Downloads über andere Apps. Deine Kopie bleibt erhalten.")) { Pill(tr("By hand", "Manuell"), extra.muted) }
                }
                foundPage?.let { url -> IconAction(Icons.ExternalLink, tr("Open page", "Seite öffnen")) { openUrl(url) } }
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
                        // its page: Modrinth's if it's there, else CurseForge's
                        (h.slugs[Platform.MODRINTH]?.let { "https://modrinth.com/project/$it" }
                            ?: h.slugs[Platform.CURSEFORGE]?.let { "https://www.curseforge.com/minecraft/${dev.visualpakku.core.curseforge.CurseForgeBrowse.classSlug(project.kind)}/$it" })
                            ?.let { url -> IconAction(Icons.ExternalLink, tr("Open page", "Seite öffnen")) { openUrl(url) } }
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

/** What the search found, and what the mod file said it is ("Example Mod (example_mod)"), if it said anything. */
data class SourceSearch(val hits: List<SearchHit>, val identity: String? = null)

/**
 * The names to search a project by: for a local file what its mods.toml / fabric.mod.json says
 * (display name, then mod id), else the file name without extension and version; for a platform
 * project its name.
 */
fun sourceQueries(project: ProjectEntry, meta: ModMetadata?): List<String> {
    if (!project.isLocal) return listOf(project.name)
    val stem = project.name.substringBeforeLast('.').split('-', '_', '+', ' ')
        .takeWhile { part -> part.isNotEmpty() && !part.first().isDigit() && part.lowercase() !in setOf("mc", "fabric", "forge", "neoforge", "quilt") }
        .joinToString(" ").replace(Regex("([a-z])([A-Z])"), "$1 $2")
    return listOfNotNull(meta?.name, meta?.id?.replace('_', ' '), stem.ifBlank { null }).distinct()
}

/** Hits whose slug is what the mod file names itself come first, Modrinth ones before CurseForge-only ones. */
fun rankSources(hits: List<SearchHit>, meta: ModMetadata?): List<SearchHit> {
    fun slugify(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
    val wanted = listOfNotNull(meta?.name?.let(::slugify), meta?.id?.let(::slugify), meta?.id?.lowercase()).toSet() +
        meta?.urls.orEmpty().mapNotNull { u -> Regex("""(?:modrinth\.com/[a-z]+|curseforge\.com/minecraft/[a-z-]+)/([a-z0-9_-]+)""").find(u)?.groupValues?.get(1) }
    // what the file names itself first, then Modrinth before CurseForge
    return hits.sortedWith(compareByDescending<SearchHit> { h -> h.slugs.values.any { it.lowercase() in wanted } }
        .thenByDescending { Platform.MODRINTH in it.slugs })
}
