package dev.visualpakku.desktop.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.sync.CheckState
import dev.visualpakku.core.sync.CheckedFile
import dev.visualpakku.core.sync.InstanceCheckReport
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.state.CheckStep
import dev.visualpakku.desktop.state.InstanceCheckViewModel
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.theme.Pixel


@Composable
internal fun InstanceChooser(vm: InstanceCheckViewModel, instances: List<GameInstance>?, window: java.awt.Frame?) {
    val extra = AppTheme.extra
    Column(Modifier.padding(start = 22.dp, end = 22.dp, bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (instances == null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Text(tr("Looking for instances …", "Suche Instanzen …"), color = extra.muted)
        } else {
            LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(instances, key = { it.root.toString() }) { inst ->
                    Row(
                        Modifier.fillMaxWidth().hoverScale(1.006f).clip(MaterialTheme.shapes.medium).background(extra.card)
                            .clickable { vm.check(inst) }.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        LocalImageIcon(inst.iconPath, inst.name, 32.dp, 8.dp)
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(inst.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                if (vm.isLinked(inst)) Pill(tr("linked", "verknüpft"), MaterialTheme.colorScheme.primary)
                            }
                            Text(listOfNotNull(inst.mcVersion?.let { "Minecraft $it" }, inst.loader?.let { dev.visualpakku.core.model.Loader(it, "").displayName }).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                        }
                        LauncherChip(inst.launcher)
                        AppIcon(Icons.ChevronRight, extra.muted)
                    }
                }
            }
            TextButton(onClick = { FolderPicker.pick(tr("Instance or .minecraft folder", "Instanz- oder .minecraft-Ordner"), window)?.let(vm::checkFolder) }) {
                IconLabel(Icons.FolderOpen, tr("Another folder (e.g. a friend's instance) …", "Anderer Ordner (z. B. die Instanz eines Freundes) …"))
            }
        }
    }
}

/** "286 / 296" in a ring that fills up. */
@Composable
internal fun CheckRing(ok: Int, total: Int, color: Color) {
    val frac by animateFloatAsState(if (total == 0) 1f else ok / total.toFloat(), tween(700))
    val track = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
    Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 6.dp.toPx()
            val s = Size(size.width - w, size.height - w)
            val o = Offset(w / 2, w / 2)
            drawArc(track, 0f, 360f, false, o, s, style = Stroke(w))
            drawArc(color, -90f, 360f * frac, false, o, s, style = Stroke(w, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$ok", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text("/ $total", style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.subtle)
        }
    }
}
