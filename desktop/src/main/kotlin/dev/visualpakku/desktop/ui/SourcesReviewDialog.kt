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
import dev.visualpakku.core.resync.ResyncFinding
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

/**
 * Before linking: every source the background check found, one compact row each (platform mark,
 * the project, your file under it, a tag when there's a catch, its page), ticked except the
 * "other version" ones. "Link N" plans the ticked ones.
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
    Modal(onClose, width = 600.dp) {
        DialogTitle(tr("Sources found", "Quellen gefunden"))
        Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            findings.forEach { f ->
                val on = f.key in picked
                val platform = when (f) {
                    is ResyncFinding.LocalFileOnPlatform -> f.platforms.minBy { it.ordinal }
                    is ResyncFinding.AlsoOnPlatform -> f.platform
                }
                Row(
                    Modifier.fillMaxWidth().slot(focused = on).clickable { picked = if (on) picked - f.key else picked + f.key }
                        .padding(start = 4.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Checkbox(on, { picked = if (it) picked + f.key else picked - f.key })
                    WithTooltip(platform.displayName) { PixelIcon(PixelIcons.of(platform), 18.dp, color = platformColor(platform)) }
                    Column(Modifier.weight(1f)) {
                        Text(when (f) {
                            is ResyncFinding.LocalFileOnPlatform -> f.name
                            is ResyncFinding.AlsoOnPlatform -> f.foundName
                        }, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(when (f) {
                            is ResyncFinding.LocalFileOnPlatform -> f.fileName
                            is ResyncFinding.AlsoOnPlatform -> tr("Also on ${platform.displayName}", "Auch auf ${platform.displayName}")
                        }, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
