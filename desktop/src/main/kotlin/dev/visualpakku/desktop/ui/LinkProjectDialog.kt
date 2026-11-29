package dev.visualpakku.desktop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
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
        Text(tr("Link ${project.name} to a project", "${project.name} mit einem Projekt verknüpfen"), style = MaterialTheme.typography.titleLarge)
        Text(tr("Then it gets updates and dependencies from there, and other launchers can download it.",
            "Dann bekommt der Mod Updates und Abhängigkeiten von dort, und andere Launcher können ihn herunterladen."), color = extra.muted)
        Segmented(listOf(Platform.MODRINTH, Platform.CURSEFORGE), platform, { it.displayName }, onSelect = { platform = it; error = null })
        // without a key, CurseForge works for files the pack already has (the file shows which version it is)
        val needsKey = platform == Platform.CURSEFORGE && !hasCurseForgeKey && !project.isLocal
        if (needsKey) {
            WarningText(tr("CurseForge only shares project data with an API key (Settings). Without one, find the mod on curseforge.com and download it there: Visual Pakku picks the file up.",
                "CurseForge gibt Projektdaten nur mit API-Key heraus (Einstellungen). Ohne Key such den Mod auf curseforge.com und lade ihn dort herunter: Visual Pakku übernimmt die Datei."))
        } else {
            TextInput(input, { input = it; error = null }, Modifier.fillMaxWidth(),
                placeholder = if (platform == Platform.MODRINTH) "https://modrinth.com/mod/sodium" else "https://www.curseforge.com/minecraft/mc-mods/jei")
            Text(
                if (platform == Platform.CURSEFORGE && !hasCurseForgeKey) tr("The project page link. If the file isn't found by its name, paste the link of its file page (…/files/<id>).",
                    "Der Link zur Projektseite. Wird die Datei nicht über ihren Namen gefunden, füge den Link ihrer Dateiseite ein (…/files/<id>).")
                else tr("A link to the project page, its slug or its id.", "Ein Link zur Projektseite, ihr Slug oder ihre ID."),
                style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        }
        error?.let { WarningText(it, color = MaterialTheme.colorScheme.error) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
            BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { Text(tr("Cancel", "Abbrechen")) }
            if (needsKey) BlockButton(onClick = { onFindOnCurseForge(); onClose() }) { IconLabel(Icons.ExternalLink, tr("Find on curseforge.com", "Auf curseforge.com suchen")) }
            else BlockButton(enabled = input.isNotBlank() && !busy, onClick = {
                busy = true
                scope.launch {
                    error = onLookup(platform, input)
                    busy = false
                    if (error == null) onClose()
                }
            }) {
                if (busy) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                else IconLabel(Icons.Link2, tr("Find and link", "Suchen und verknüpfen"))
            }
        }
    }
}
