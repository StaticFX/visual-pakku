package dev.visualpakku.desktop.ui.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.changes.Change
import dev.visualpakku.core.pakku.OverrideScope
import dev.visualpakku.core.studio.StudioCatalog
import dev.visualpakku.core.studio.identity.Identity
import dev.visualpakku.core.studio.identity.IdentityStatus
import dev.visualpakku.core.studio.identity.PackIdentity
import dev.visualpakku.core.studio.identity.TargetState
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * "Pack identity": the pack's name and version in the mods that show them to players (crash
 * reports, the window title), kept in sync with the pack's own name and version in one click.
 */
object IdentityTool : StudioTool {
    override val id = "identity"
    override val title get() = tr("Pack identity", "Pack-Identität")
    override val subtitle get() = tr("Your pack's name and version in crash reports and the window title.", "Name und Version deines Packs in Absturzberichten und im Fenstertitel.")
    override val icon = Icons.Info
    override val requirements = PackIdentity.TARGETS.map { it.requirement }
    override val showsMissingItself = true

    @Composable
    override fun Content(ctx: StudioContext) {
        val extra = AppTheme.extra
        val identity = Identity(ctx.details.summary.name, ctx.details.summary.version)
        val jarIds by produceState(emptyMap<String, Set<String>>(), ctx.details) { value = withContext(Dispatchers.IO) { ctx.jarModIds() } }
        // worked out against the files as they'll be after the planned changes
        val states = remember(ctx.details, jarIds, ctx.staged) {
            PackIdentity.plan(identity, ctx.loader, ctx.mcVersion,
                present = { t -> StudioCatalog.matches(t.requirement, ctx.details.projects, jarIds).isNotEmpty() },
                read = ctx.effectiveText)
        }
        val toSync = states.filter { it.synced != null }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().panel().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(identity.full, style = MaterialTheme.typography.titleMedium)
                    Text(tr("From the pack's name and version (pack settings → Name and version).", "Aus Name und Version des Packs (Pack-Einstellungen → Name und Version)."),
                        style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
                BlockButton(enabled = toSync.isNotEmpty(), onClick = {
                    ctx.stage(Change.EditFiles(
                        tool = id, label = tr("Sync the pack's name and version", "Name und Version des Packs abgleichen"),
                        files = toSync.associate { it.path to it.synced },
                        overrides = mapOf("config" to OverrideScope.COMMON),
                        summary = toSync.joinToString(", ") { it.target.modName },
                    ))
                }) { IconLabel(Icons.RefreshCw, if (states.all { it.status == IdentityStatus.MOD_MISSING }) tr("Nothing to sync yet", "Noch nichts abzugleichen")
                    else if (toSync.isEmpty()) tr("All in sync", "Alles abgeglichen") else trn(toSync.size, "Sync 1 mod", "Sync ${toSync.size} mods", "1 Mod abgleichen", "${toSync.size} Mods abgleichen")) }
            }
            Column(Modifier.fillMaxWidth().panel()) {
                states.forEachIndexed { i, s ->
                    if (i > 0) HorizontalDivider(color = extra.hairline)
                    TargetRow(s, ctx)
                }
            }
            Text(tr("Better Compatibility Checker also puts the name and version into crash reports, and Crash Assistant can read them from it, so with both in the pack they never go out of date.",
                "Better Compatibility Checker schreibt Name und Version auch in Absturzberichte, und Crash Assistant kann sie daraus lesen: Mit beiden im Pack sind sie nie veraltet."),
                style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        }
    }

    @Composable
    private fun TargetRow(s: TargetState, ctx: StudioContext) {
        val extra = AppTheme.extra
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(s.target.modName, fontWeight = FontWeight.SemiBold)
                Text(s.path, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (s.status == IdentityStatus.DIFFERS) s.wanted.forEach { (label, want) ->
                    val now = s.current[label]
                    Text("$label: ${now ?: "—"}  →  $want", style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            when (s.status) {
                IdentityStatus.IN_SYNC -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    AppIcon(Icons.Check, MaterialTheme.colorScheme.primary, 14.dp)
                    Text(tr("In sync", "Abgeglichen"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
                IdentityStatus.DIFFERS -> Pill(tr("Out of date", "Veraltet"), extra.pending)
                IdentityStatus.FILE_MISSING -> Pill(tr("No config yet", "Noch keine Config"), extra.pending)
                IdentityStatus.MOD_MISSING -> AddModButton(s.target.requirement, ctx.addMod, primary = false, compact = true)
            }
        }
    }
}
