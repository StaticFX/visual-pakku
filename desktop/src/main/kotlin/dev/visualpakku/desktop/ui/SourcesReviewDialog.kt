package dev.visualpakku.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.resync.ResyncFinding
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

/** Where a project's file comes from now. */
enum class SourceKind { LOCAL, CURSEFORGE, MODRINTH }

/**
 * A better source, from where to where. A local file is replaced by the platform's project; a
 * project that's already on one platform keeps it and gets the other one too ([keeps]).
 */
data class SourceMove(val from: SourceKind, val to: Platform) {
    val keeps: Boolean get() = from != SourceKind.LOCAL
}

fun moveOf(f: ResyncFinding): SourceMove = when (f) {
    is ResyncFinding.LocalFileOnPlatform -> SourceMove(SourceKind.LOCAL, f.platforms.minBy { it.ordinal })
    // linking joins the other platform's entry to the project: both stay
    is ResyncFinding.AlsoOnPlatform -> SourceMove(if (f.platform == Platform.MODRINTH) SourceKind.CURSEFORGE else SourceKind.MODRINTH, f.platform)
}

/**
 * Before linking: every better source the background check found, grouped by direction
 * ("Local file → Modrinth", "CurseForge → CurseForge + Modrinth"), one row each with the project,
 * a tag when there's a catch and its page; ticked except the "other version" ones.
 */
@Composable
fun SourcesReviewDialog(
    findings: List<ResyncFinding>,
    /** The found project's page, if known. */
    pageOf: (ResyncFinding) -> String? = { null },
    onLink: (List<ResyncFinding>) -> Unit,
    onClose: () -> Unit,
) {
    val extra = AppTheme.extra
    val openUrl = LocalOpenUrl.current
    // "same mod, another file" swaps the file: not ticked until the user says so
    var picked by remember(findings) {
        mutableStateOf(findings.filterNot { it is ResyncFinding.LocalFileOnPlatform && it.byName }.map { it.key }.toSet())
    }
    Modal(onClose, width = 640.dp) {
        DialogTitle(tr("Better sources", "Bessere Quellen"))
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            findings.groupBy(::moveOf).entries.sortedWith(compareBy({ it.key.from.ordinal }, { it.key.to.ordinal })).forEachIndexed { gi, (move, group) ->
                MoveHeader(move, group.size, Modifier.padding(top = if (gi == 0) 0.dp else 10.dp, bottom = 2.dp))
                group.forEach { f ->
                    val on = f.key in picked
                    Row(
                        Modifier.fillMaxWidth().slot(focused = on).clickable { picked = if (on) picked - f.key else picked + f.key }
                            .padding(start = 4.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(on, { picked = if (it) picked + f.key else picked - f.key })
                        Column(Modifier.weight(1f)) {
                            Text(when (f) {
                                is ResyncFinding.LocalFileOnPlatform -> f.name
                                is ResyncFinding.AlsoOnPlatform -> f.foundName
                            }, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            // a local file: which file goes
                            (f as? ResyncFinding.LocalFileOnPlatform)?.let {
                                Text(it.fileName, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        // the catch, if any, as a tag; the full sentence on hover
                        (f as? ResyncFinding.LocalFileOnPlatform)?.let { l ->
                            when {
                                l.byName -> WithTooltip(tr("Your file isn't this exact file. Linking brings the newest version that fits the pack.",
                                    "Deine Datei ist nicht genau diese. Verknüpfen bringt die neueste passende Version.")) {
                                    Pill(tr("Other version", "Andere Version"), extra.warning)
                                }
                                l.blocked -> WithTooltip(tr("Its author doesn't allow downloads through other apps. Your copy is kept.",
                                    "Der Autor erlaubt keine Downloads über andere Apps. Deine Kopie bleibt erhalten.")) {
                                    Pill(tr("By hand", "Manuell"), extra.muted)
                                }
                                l.switchesTarget -> WithTooltip(tr("The pack becomes a Modrinth + CurseForge pack.", "Das Pack wird ein Modrinth- und CurseForge-Pack.")) {
                                    Pill(tr("Adds CurseForge", "Mit CurseForge"), extra.muted)
                                }
                            }
                        }
                        pageOf(f)?.let { url -> IconAction(Icons.ExternalLink, tr("Open page", "Seite öffnen")) { openUrl(url) } }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextLink(if (picked.size == findings.size) tr("Untick all", "Keine") else tr("Tick all", "Alle"),
                { picked = if (picked.size == findings.size) emptySet() else findings.map { it.key }.toSet() }, color = extra.muted)
            Spacer(Modifier.weight(1f))
            BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { Text(tr("Cancel", "Abbrechen")) }
            BlockButton(enabled = picked.isNotEmpty(), onClick = { onLink(findings.filter { it.key in picked }) }) {
                IconLabel(Icons.Link2, trn(picked.size, "Link 1", "Link ${picked.size}", "1 verknüpfen", "${picked.size} verknüpfen"))
            }
        }
    }
}

/** "Local file → Modrinth  3" or "CurseForge → CurseForge + Modrinth  13": a group's direction, with its marks. */
@Composable
private fun MoveHeader(move: SourceMove, count: Int, modifier: Modifier = Modifier) {
    val extra = AppTheme.extra
    @Composable fun source(kind: SourceKind) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        when (kind) {
            SourceKind.LOCAL -> { AppIcon(Icons.FilePlus, extra.muted, 14.dp); Text(tr("Local file", "Lokale Datei"), style = MaterialTheme.typography.labelLarge, color = extra.muted) }
            SourceKind.CURSEFORGE -> { PixelIcon(PixelIcons.CurseForge, 14.dp, color = platformColor(Platform.CURSEFORGE)); Text("CurseForge", style = MaterialTheme.typography.labelLarge, color = extra.muted) }
            SourceKind.MODRINTH -> { PixelIcon(PixelIcons.Modrinth, 14.dp, color = platformColor(Platform.MODRINTH)); Text("Modrinth", style = MaterialTheme.typography.labelLarge, color = extra.muted) }
        }
    }
    val to = if (move.to == Platform.MODRINTH) SourceKind.MODRINTH else SourceKind.CURSEFORGE
    Row(modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        source(move.from)
        AppIcon(Icons.ArrowRight, MaterialTheme.colorScheme.primary, 14.dp)
        // a project already on one platform keeps it: the other one comes along
        if (move.keeps) { source(move.from); Text("+", style = MaterialTheme.typography.labelLarge, color = extra.subtle) }
        source(to)
        Text("$count", style = MaterialTheme.typography.labelLarge, color = extra.subtle)
    }
}
