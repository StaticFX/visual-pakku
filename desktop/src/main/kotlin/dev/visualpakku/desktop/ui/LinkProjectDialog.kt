package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import kotlinx.coroutines.launch

/**
 * "Link to a Modrinth / CurseForge project": paste the page link, slug or id. The match is planned
 * like the automatic source links. [onLookup] returns why it didn't work, or null when it's planned.
 */
@Composable
fun LinkProjectDialog(
    project: ProjectEntry, initialPlatform: Platform, hasCurseForgeKey: Boolean,
    onLookup: suspend (Platform, String) -> String?, onFindOnCurseForge: () -> Unit, onClose: () -> Unit,
) {
    val extra = AppTheme.extra
    var platform by remember { mutableStateOf(initialPlatform) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Modal(onClose, width = 540.dp) {
        Text(S.linkProject(project.name), style = MaterialTheme.typography.titleLarge)
        Text(S.thenGets, color = extra.muted)
        Segmented(listOf(Platform.MODRINTH, Platform.CURSEFORGE), platform, { it.displayName }, onSelect = { platform = it; error = null })
        // without a key, CurseForge is checked against the pack's own file (it shows which version it is)
        val keyless = platform == Platform.CURSEFORGE && !hasCurseForgeKey
        // a pasted page link names its platform: the tab follows it (a CurseForge link on the
        // Modrinth tab would be looked for on Modrinth and not be found)
        TextInput(input, { input = it; error = null; platformOfLink(it)?.let { pl -> platform = pl } }, Modifier.fillMaxWidth(),
            placeholder = if (platform == Platform.MODRINTH) "https://modrinth.com/mod/sodium" else "https://www.curseforge.com/minecraft/mc-mods/jei")
        Text(
            if (keyless) S.projectPage else S.linkProjectPage,
            style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        if (keyless) {
            CfWidgetNote()
            TextLink(S.findCurseforge, { onFindOnCurseForge(); onClose() }, Icons.ExternalLink)
        }
        error?.let { WarningText(it, color = MaterialTheme.colorScheme.error) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
            BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { Text(S.cancel) }
            BlockButton(enabled = input.isNotBlank() && !busy, onClick = {
                busy = true
                scope.launch {
                    error = onLookup(platformOfLink(input) ?: platform, input)
                    busy = false
                    if (error == null) onClose()
                }
            }) {
                if (busy) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                else IconLabel(Icons.Link2, S.findLink)
            }
        }
    }
}

/**
 * Says openly that CurseForge is looked up through cfwidget.com (see CurseForgeLink) and what is
 * sent there. Shown wherever a CurseForge link is made that way.
 */
@Composable
internal fun CfWidgetNote(modifier: Modifier = Modifier) {
    val openUrl = LocalOpenUrl.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(S.cfWidgetNote, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle, modifier = Modifier.weight(1f, fill = false))
        TextLink(S.openPage, { openUrl(CF_WIDGET_URL) }, Icons.ExternalLink, inline = true)
    }
}

internal const val CF_WIDGET_URL = "https://www.cfwidget.com/"

/** The platform a pasted page link is on, or null for a slug, id or other text. */
internal fun platformOfLink(input: String): Platform? {
    val t = input.trim().lowercase()
    return when {
        "curseforge.com/" in t || "forgecdn.net/" in t -> Platform.CURSEFORGE
        "modrinth.com/" in t -> Platform.MODRINTH
        else -> null
    }
}
