package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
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
 * ("Local file → Modrinth", "CurseForge → CurseForge + Modrinth", said once above each group), one
 * slim row each with the project, a tag when there's a catch and its page; ticked except the
 * "other version" ones.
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
        DialogTitle(S.better)
        // grouped by move: the "from → to" says it once above its group, the rows are just the mods
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
            findings.groupBy { moveOf(it) }.entries.sortedWith(compareBy({ it.key.from.ordinal }, { it.key.to.ordinal })).forEachIndexed { gi, (move, group) ->
                Row(Modifier.padding(start = 8.dp, top = if (gi == 0) 0.dp else 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MoveLine(move, null)
                    Text("${group.size}", style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                }
                group.forEach { f ->
                    val on = f.key in picked
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { picked = if (on) picked - f.key else picked + f.key }
                            .padding(end = 4.dp).heightIn(min = 36.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(on, { picked = if (it) picked + f.key else picked - f.key }, Modifier.size(36.dp))
                        Text(when (f) {
                            is ResyncFinding.LocalFileOnPlatform -> f.name
                            is ResyncFinding.AlsoOnPlatform -> f.foundName
                        }, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        (f as? ResyncFinding.LocalFileOnPlatform)?.fileName?.let {
                            Text(it, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.weight(1f))
                        // the catch, if any, as a tag; the full sentence on hover
                        (f as? ResyncFinding.LocalFileOnPlatform)?.let { l ->
                            when {
                                l.byName -> WithTooltip(S.fileIsnt) {
                                    Pill(S.otherVersion, extra.warning)
                                }
                                l.blocked -> WithTooltip(S.authorDoesntAllow) {
                                    Pill(S.by, extra.muted)
                                }
                                l.switchesTarget -> WithTooltip(S.packBecomesModrinth) {
                                    Pill(S.adds, extra.muted)
                                }
                            }
                        }
                        pageOf(f)?.let { url -> IconAction(Icons.ExternalLink, S.openPage, extra.subtle) { openUrl(url) } }
                    }
                }
            }
        }
        DialogActions(leading = {
            TextLink(if (picked.size == findings.size) S.untick else S.tick,
                { picked = if (picked.size == findings.size) emptySet() else findings.map { it.key }.toSet() }, color = extra.muted)
        }) {
            BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { Text(S.cancel) }
            BlockButton(enabled = picked.isNotEmpty(), onClick = { onLink(findings.filter { it.key in picked }) }) {
                IconLabel(Icons.Link2, S.linkVerknuepfen(picked.size))
            }
        }
    }
}

/**
 * One row's move, small and on one line: "▣ examplemod-1.2.jar → Modrinth" for a local file,
 * "CurseForge → CurseForge + Modrinth" for a project that gets the other platform too.
 */
@Composable
private fun MoveLine(move: SourceMove, fileName: String?) {
    val extra = AppTheme.extra
    val style = MaterialTheme.typography.bodySmall
    @Composable fun mark(kind: SourceKind) = when (kind) {
        SourceKind.LOCAL -> AppIcon(Icons.FilePlus, extra.subtle, 12.dp)
        SourceKind.CURSEFORGE -> PixelIcon(PixelIcons.CurseForge, 12.dp, color = platformColor(Platform.CURSEFORGE))
        SourceKind.MODRINTH -> PixelIcon(PixelIcons.Modrinth, 12.dp, color = platformColor(Platform.MODRINTH))
    }
    fun label(kind: SourceKind) = when (kind) {
        SourceKind.LOCAL -> S.localFile
        SourceKind.CURSEFORGE -> "CurseForge"
        SourceKind.MODRINTH -> "Modrinth"
    }
    val to = if (move.to == Platform.MODRINTH) SourceKind.MODRINTH else SourceKind.CURSEFORGE
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        mark(move.from)
        Text(fileName ?: label(move.from), style = style, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false))
        AppIcon(Icons.ArrowRight, MaterialTheme.colorScheme.primary, 12.dp)
        // a project already on one platform keeps it: the other one comes along
        if (move.keeps) { mark(move.from); mark(to); Text("${label(move.from)} + ${label(to)}", style = style, color = extra.muted, maxLines = 1) }
        else { mark(to); Text(label(to), style = style, color = extra.muted, maxLines = 1) }
    }
}
