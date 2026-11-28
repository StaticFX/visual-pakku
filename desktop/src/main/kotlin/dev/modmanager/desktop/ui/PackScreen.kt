package dev.modmanager.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.modmanager.core.model.PackDetails
import dev.modmanager.core.model.ProjectEntry
import dev.modmanager.core.model.ProjectKind
import dev.modmanager.core.model.Side
import dev.modmanager.desktop.state.PackState
import dev.modmanager.desktop.theme.AppTheme

private enum class PackTab(val label: String) { MODS("Mods"), RESOURCES("Ressourcen"), EXPORT("Export"), SETTINGS("Einstellungen") }

@Composable
fun PackScreen(state: PackState, onRetry: () -> Unit, onOpenFolder: () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when (state) {
            PackState.NoSelection -> CenteredMessage(
                "Kein Pack ausgewählt",
                "Öffne einen bestehenden Pakku-Pack-Ordner, um loszulegen.",
            ) { Button(onClick = onOpenFolder) { Text("Pack öffnen …") } }

            is PackState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }

            is PackState.Error -> CenteredMessage("Pack konnte nicht geladen werden", state.message) {
                OutlinedButton(onClick = onRetry) { Text("Erneut versuchen") }
            }

            is PackState.Success -> PackContent(state.details, onRetry)
        }
    }
}

@Composable
private fun PackContent(details: PackDetails, onRefresh: () -> Unit) {
    var tab by remember(details.summary.id) { mutableStateOf(PackTab.MODS) }
    var filter by remember(details.summary.id) { mutableStateOf("") }

    val mods = details.projects.filter { it.kind == ProjectKind.MOD }
    val resources = details.projects.filter { it.kind != ProjectKind.MOD }

    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 24.dp)) {
        PackHeader(details, onRefresh)
        Spacer(Modifier.height(20.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            TabBar(tab, counts = mapOf(PackTab.MODS to mods.size, PackTab.RESOURCES to resources.size)) { tab = it }
            Spacer(Modifier.weight(1f))
            if (tab == PackTab.MODS || tab == PackTab.RESOURCES) {
                SearchField(filter, { filter = it }, "Filtern …", Modifier.width(240.dp))
            }
        }
        Spacer(Modifier.height(16.dp))

        fun List<ProjectEntry>.filtered() =
            if (filter.isBlank()) this else filter { p -> p.name.contains(filter, ignoreCase = true) || p.slugs.values.any { it.contains(filter, true) } }

        when (tab) {
            PackTab.MODS -> ProjectList(details, mods.filtered(), if (filter.isBlank()) "Dieses Pack enthält noch keine Mods." else "Keine Treffer.")
            PackTab.RESOURCES -> ProjectList(details, resources.filtered(), if (filter.isBlank()) "Keine Resource Packs, Shader oder Data Packs." else "Keine Treffer.")
            PackTab.EXPORT -> CenteredMessage("Export", "Modrinth (.mrpack), CurseForge (.zip) und Server-Pack folgen in Phase 3.")
            PackTab.SETTINGS -> CenteredMessage("Einstellungen", "Pack-Einstellungen folgen in Phase 2.\n${details.summary.id.value}")
        }
    }
}

@Composable
private fun PackHeader(details: PackDetails, onRefresh: () -> Unit) {
    val s = details.summary
    val extra = AppTheme.extra
    val mods = details.projects.filter { it.kind == ProjectKind.MOD }
    Row(verticalAlignment = Alignment.CenterVertically) {
        InitialsAvatar(s.name, size = 64.dp, corner = 16.dp)
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(s.name, style = MaterialTheme.typography.headlineSmall)
                if (s.version.isNotBlank()) Text("v${s.version}", color = extra.muted, style = MaterialTheme.typography.bodyMedium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                s.mcVersions.forEach { Pill("Minecraft $it", MaterialTheme.colorScheme.onSurface) }
                s.loaders.forEach { Pill("${it.displayName} ${it.version}", MaterialTheme.colorScheme.primary) }
                s.targets.sortedBy { it.ordinal }.forEach { PlatformBadge(it) }
            }
            val client = mods.count { it.side == Side.CLIENT }
            val server = mods.count { it.side == Side.SERVER }
            val unknown = mods.count { it.side == null }
            val manual = details.projects.count { it.requiresManualDownload }
            Text(
                buildList {
                    add("${mods.size} Mods")
                    add("$client nur Client")
                    add("$server nur Server")
                    if (unknown > 0) add("$unknown ohne Seitenangabe")
                    if (manual > 0) add("$manual manueller Download")
                }.joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall, color = extra.muted,
            )
        }
        TextButton(onClick = onRefresh) { Text("Neu laden") }
    }
}

@Composable
private fun TabBar(selected: PackTab, counts: Map<PackTab, Int>, onSelect: (PackTab) -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).background(AppTheme.extra.card).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        PackTab.entries.forEach { tab ->
            val active = tab == selected
            Row(
                Modifier.clip(RoundedCornerShape(9.dp))
                    .background(if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .clickable { onSelect(tab) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    tab.label, style = MaterialTheme.typography.labelLarge,
                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else AppTheme.extra.muted,
                )
                counts[tab]?.let {
                    Spacer(Modifier.width(6.dp))
                    Text("$it", style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.subtle)
                }
            }
        }
    }
}
