package dev.visualpakku.desktop.ui

import dev.visualpakku.desktop.i18n.trn

import dev.visualpakku.desktop.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.instances.LauncherKind
import dev.visualpakku.core.model.Loader
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import java.awt.Frame
import java.nio.file.Path

/** Launcher instances grouped by launcher. [expectedMc]/[expectedLoader] mark mismatches (null = no check). */
@Composable
fun InstanceList(
    instances: List<GameInstance>,
    hint: String,
    expectedMc: String?,
    expectedLoader: String?,
    window: Frame?,
    onPickFolder: (Path) -> Unit,
    onSelect: (GameInstance) -> Unit,
) {
    val extra = AppTheme.extra
    var filter by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    val shown = instances.filter { filter.isBlank() || it.name.contains(filter, ignoreCase = true) || it.launcher.displayName.contains(filter, ignoreCase = true) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(hint, color = extra.muted, modifier = Modifier.weight(1f))
            BlockButton(variant = BlockVariant.Secondary, onClick = { FolderPicker.pick(tr("Choose an instance or .minecraft folder", "Instanz- oder .minecraft-Ordner wählen"), window)?.let(onPickFolder) }) {
                IconLabel(Icons.FolderOpen, tr("Other folder …", "Anderer Ordner …"))
            }
        }
        if (instances.isEmpty()) {
            Text(
                tr("No instances of Prism Launcher, CurseForge, GDLauncher or the Modrinth App found. Choose a folder.", "Keine Instanzen von Prism Launcher, CurseForge, GDLauncher oder der Modrinth App gefunden. Wähle einen Ordner."),
                color = extra.subtle, style = MaterialTheme.typography.bodySmall,
            )
        }
        if (instances.size > 4) SearchField(filter, { filter = it }, tr("Filter instances …", "Instanzen filtern …"), Modifier.width(320.dp), leadingIcon = Icons.Search)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LauncherKind.entries.forEach { launcher ->
                val group = shown.filter { it.launcher == launcher }
                if (group.isEmpty()) return@forEach
                item(key = launcher.name) {
                    Text(launcher.displayName.uppercase(), style = MaterialTheme.typography.labelSmall, color = extra.subtle,
                        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
                }
                items(group, key = { it.root.toString() }) { inst ->
                    val matches = (expectedMc == null || inst.mcVersion == null || inst.mcVersion == expectedMc) &&
                        (expectedLoader == null || inst.loader == null || inst.loader == expectedLoader)
                    Row(
                        Modifier.fillMaxWidth().hoverScale(1.008f).clip(MaterialTheme.shapes.large).background(extra.card)
                            .clickable { onSelect(inst) }.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box {
                            LocalImageIcon(inst.iconPath, inst.name, 40.dp, 8.dp)
                            // Launcher marker (our own colours, no third-party logos).
                            Box(
                                Modifier.align(Alignment.BottomEnd).offset(4.dp, 4.dp).size(14.dp)
                                    .clip(androidx.compose.foundation.shape.CircleShape).background(MaterialTheme.colorScheme.surface).padding(2.dp)
                                    .clip(androidx.compose.foundation.shape.CircleShape).background(launcherColor(inst.launcher)),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(inst.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                LauncherChip(inst.launcher)
                            }
                            Text(inst.gameDir.toString(), style = MaterialTheme.typography.bodySmall, color = extra.subtle,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        val meta = listOfNotNull(inst.mcVersion, inst.loader?.let { Loader(it, "").displayName }).joinToString(" · ")
                        if (meta.isNotEmpty()) Pill(meta, if (matches) extra.muted else extra.warning)
                        if (!matches) {
                            Spacer(Modifier.width(6.dp))
                            WithTooltip(tr("Doesn't match the pack ($expectedMc · $expectedLoader)", "Passt nicht zum Pack ($expectedMc · $expectedLoader)")) { AppIcon(Icons.TriangleAlert, extra.warning) }
                        }
                    }
                }
            }
        }
    }
}


/** Our own colour per launcher, used for small markers. */
@Composable
fun launcherColor(kind: LauncherKind): androidx.compose.ui.graphics.Color = when (kind) {
    LauncherKind.PRISM -> androidx.compose.ui.graphics.Color(0xFF7BC74D)
    LauncherKind.CURSEFORGE -> AppTheme.extra.curseForge
    LauncherKind.MODRINTH_APP -> AppTheme.extra.modrinth
    LauncherKind.GDLAUNCHER -> androidx.compose.ui.graphics.Color(0xFF3D6DB5) // GDLauncher blue
    LauncherKind.FOLDER -> AppTheme.extra.muted
}

/**
 * The launcher's own logo from `resources/launchers/<id>.png` when it's there, else a small square
 * in [launcherColor]. Ids: prism, curseforge, modrinth-app, gdlauncher.
 */
@Composable
fun LauncherLogo(kind: LauncherKind, size: androidx.compose.ui.unit.Dp) {
    val id = when (kind) {
        LauncherKind.PRISM -> "prism"; LauncherKind.CURSEFORGE -> "curseforge"
        LauncherKind.MODRINTH_APP -> "modrinth-app"; LauncherKind.GDLAUNCHER -> "gdlauncher"; LauncherKind.FOLDER -> null
    }
    val bitmap = androidx.compose.runtime.remember(id) {
        id?.let { i ->
            Thread.currentThread().contextClassLoader?.getResourceAsStream("launchers/$i.png")?.use {
                runCatching { androidx.compose.ui.res.loadImageBitmap(it) }.getOrNull()
            }
        }
    }
    if (bitmap != null) androidx.compose.foundation.Image(bitmap, kind.displayName, androidx.compose.ui.Modifier.size(size))
    else androidx.compose.foundation.layout.Box(
        androidx.compose.ui.Modifier.size(size * 0.72f).clip(androidx.compose.foundation.shape.RoundedCornerShape(2.dp)).background(launcherColor(kind)),
    )
}
