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

/**
 * Before linking: every source the background check found, one row each (the file, what it was
 * found as, where), ticked by default except the uncertain ones. Linking plans the ticked ones.
 */
@Composable
fun SourcesReviewDialog(findings: List<ResyncFinding>, onLink: (List<ResyncFinding>) -> Unit, onClose: () -> Unit) {
    val extra = AppTheme.extra
    // "same mod, another file" swaps the file: not ticked until the user says so
    var picked by remember(findings) {
        mutableStateOf(findings.filterNot { it is ResyncFinding.LocalFileOnPlatform && it.byName }.map { it.key }.toSet())
    }
    Modal(onClose, width = 640.dp) {
        DialogTitle(tr("Found on Modrinth and CurseForge", "Auf Modrinth und CurseForge gefunden"),
            tr("Linked files get their updates from there.", "Verknüpfte Dateien bekommen ihre Updates von dort."))
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            findings.forEach { f ->
                val on = f.key in picked
                Row(
                    Modifier.fillMaxWidth().slot(focused = on).clickable { picked = if (on) picked - f.key else picked + f.key }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Checkbox(on, { picked = if (it) picked + f.key else picked - f.key })
                    val platform = when (f) {
                        is ResyncFinding.LocalFileOnPlatform -> f.platforms.sortedBy { it.ordinal }.first()
                        is ResyncFinding.AlsoOnPlatform -> f.platform
                    }
                    PixelIcon(PixelIcons.of(platform), 18.dp, color = platformColor(platform))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(when (f) {
                            is ResyncFinding.LocalFileOnPlatform -> f.name
                            is ResyncFinding.AlsoOnPlatform -> f.foundName
                        }, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(when (f) {
                            is ResyncFinding.LocalFileOnPlatform -> f.fileName
                            is ResyncFinding.AlsoOnPlatform -> tr("${f.name}, also on ${platform.displayName}", "${f.name}, auch auf ${platform.displayName}")
                        }, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        (f as? ResyncFinding.LocalFileOnPlatform)?.let { l ->
                            when {
                                l.byName -> Text(tr("Same mod, another file: linking brings its newest version.", "Derselbe Mod, andere Datei: Verknüpfen bringt die neueste Version."),
                                    style = MaterialTheme.typography.bodySmall, color = extra.warning)
                                l.blocked -> Text(tr("Download by hand on CurseForge; your copy is kept.", "Manueller Download auf CurseForge; deine Kopie bleibt erhalten."),
                                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
                                l.switchesTarget -> Text(tr("The pack becomes a Modrinth + CurseForge pack.", "Das Pack wird ein Modrinth- und CurseForge-Pack."),
                                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
                            }
                        }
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
                IconLabel(Icons.Link2, trn(picked.size, "Link 1 file", "Link ${picked.size} files", "1 Datei verknüpfen", "${picked.size} Dateien verknüpfen"))
            }
        }
    }
}
