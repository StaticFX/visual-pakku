package dev.visualpakku.desktop.ui

import dev.visualpakku.core.i18n.S

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.state.BrowseItem
import dev.visualpakku.desktop.state.BrowseState
import dev.visualpakku.desktop.state.CurseForgeBrowseViewModel
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.theme.Pixel

/**
 * "Add from CurseForge": the user searches and downloads on curseforge.com; this dialog is the
 * receipt of what was picked up. Plain on purpose: one line of context, one primary action.
 */
@Composable
fun CurseForgeBrowseModal(vm: CurseForgeBrowseViewModel, onReview: () -> Unit, onClose: () -> Unit, animate: Boolean = true) {
    val extra = AppTheme.extra
    val items by vm.items.collectAsState()
    val kind by vm.kind.collectAsState()
    var query by remember { mutableStateOf("") }
    val added = items.count { it.state is BrowseState.Added }
    @Suppress("UNUSED_VARIABLE") val unused = animate

    Modal(onClose, width = 560.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(S.addFromCurseForge, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconAction(Icons.X, S.close, onClick = onClose)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KindMenu(kind, vm::setKind)
            TextInput(query, { query = it }, Modifier.weight(1f).onPreviewKeyEvent { e ->
                if (e.key == androidx.compose.ui.input.key.Key.Enter && e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) { vm.openCurseForge(query); true } else false
            }, placeholder = S.searchCurseForge)
            BlockButton(variant = if (added > 0) BlockVariant.Secondary else BlockVariant.Primary, onClick = { vm.openCurseForge(query) }) {
                Text(S.open); Spacer(Modifier.width(6.dp)); AppIcon(Icons.ExternalLink, size = 14.dp)
            }
        }
        val context = listOfNotNull(vm.mcVersion?.let { "Minecraft $it" }, vm.loader?.takeIf { kind == ProjectKind.MOD }?.displayName).joinToString(" · ")
        WithTooltip(S.watching(vm.watchedDirs.joinToString())) {
            Text(S.downloadsAppear(context),
                style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
        if (vm.watchedDirs.isEmpty()) WarningText(S.noDownloads)

        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        if (items.isEmpty()) Text(S.nothingDownloaded, color = extra.subtle, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(vertical = 10.dp))
        else LazyColumn(Modifier.heightIn(max = 320.dp)) {
            items(items, key = { it.fileName }) { item -> DownloadRow(item, vm, Modifier.animateItem()) }
        }
        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Spacer(Modifier.weight(1f))
            BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { Text(S.close) }
            if (added > 0) BlockButton(onClick = onReview) { Text(S.reviewAdded(added)) }
        }
    }
}

/** Mods / Resource packs / Shaders / Data packs as a small menu. */
@Composable
private fun KindMenu(kind: ProjectKind, onKind: (ProjectKind) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        BlockButton(variant = BlockVariant.Secondary, onClick = { open = true }) {
            Text(kindLabel(kind)); Spacer(Modifier.width(6.dp)); AppIcon(Icons.ChevronDown, size = 12.dp)
        }
        androidx.compose.material3.DropdownMenu(open, { open = false }) {
            listOf(ProjectKind.MOD, ProjectKind.RESOURCE_PACK, ProjectKind.SHADER, ProjectKind.DATA_PACK).forEach { k ->
                androidx.compose.material3.DropdownMenuItem(text = { Text(kindLabel(k)) }, onClick = { open = false; onKind(k) })
            }
        }
    }
}

@Composable
private fun DownloadRow(item: BrowseItem, vm: CurseForgeBrowseViewModel, modifier: Modifier) {
    val extra = AppTheme.extra
    val openUrl = LocalOpenUrl.current
    val s = item.state
    val mod = when (s) {
        is BrowseState.Added -> s.mod
        is BrowseState.NeedsDecision -> s.mod
        is BrowseState.AlreadyInPack -> s.mod
        is BrowseState.Undone -> s.mod
        else -> null
    }
    Row(modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            when {
                s is BrowseState.Checking -> CheckingIndicator(16.dp)
                mod?.modrinth != null -> mod.modrinth!!.let { hit -> ProjectIcon(hit.iconUrl, hit.name, 28.dp, 6.dp) }
                else -> AppIcon(Icons.Package, extra.subtle, 18.dp)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(mod?.modrinth?.name ?: item.fileName, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val (text, color) = when (s) {
                BrowseState.Checking -> S.checkingDots to extra.muted
                is BrowseState.Added -> (when {
                    s.asCurseForge -> S.addedFrom
                    s.asModrinth -> S.addedDependencies
                    else -> S.addedAsLocal
                }) to extra.muted
                is BrowseState.NeedsDecision -> s.reason to extra.warning
                is BrowseState.AlreadyInPack -> S.alreadyPack to extra.muted
                is BrowseState.Undone -> S.notAdded to extra.subtle
                is BrowseState.Failed -> s.message to MaterialTheme.colorScheme.error
            }
            Text(text, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            (s as? BrowseState.Added)?.warning?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = extra.warning, maxLines = 2) }
        }
        mod?.curseForge?.pageUrl?.let { page -> IconAction(Icons.ExternalLink, S.openCurseForgeAuf) { openUrl(page) } }
        when (s) {
            is BrowseState.Added -> TextLink(S.undo, { vm.undo(item) }, color = AppTheme.extra.muted)
            is BrowseState.NeedsDecision -> TextLink(S.addAnyway, { vm.addAnyway(item) })
            is BrowseState.Undone -> TextLink(S.add, { vm.addAnyway(item) })
            else -> Unit
        }
    }
}
