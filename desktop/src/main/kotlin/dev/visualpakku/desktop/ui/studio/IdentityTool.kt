package dev.visualpakku.desktop.ui.studio

import dev.visualpakku.core.i18n.S

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    override val title get() = S.packIdentity
    override val subtitle get() = S.packsName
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
            SurfaceCard(title = identity.full,
                subtitle = S.fromPacks, trailing = {
                BlockButton(enabled = toSync.isNotEmpty(), onClick = {
                    ctx.stage(Change.EditFiles(
                        tool = id, label = S.syncPacks,
                        files = toSync.associate { it.path to it.synced },
                        overrides = mapOf("config" to OverrideScope.COMMON),
                        summary = toSync.joinToString(", ") { it.target.modName },
                    ))
                }) { IconLabel(Icons.RefreshCw, if (states.all { it.status == IdentityStatus.MOD_MISSING }) S.nothingSync
                    else if (toSync.isEmpty()) S.allSync else S.syncMods(toSync.size)) }
            })
            SurfaceCard(contentPadding = PaddingValues(0.dp)) {
                // one block of rows: the card's own spacing would open gaps between them
                Column {
                    states.forEachIndexed { i, s ->
                        if (i > 0) HorizontalDivider(color = extra.hairline)
                        TargetRow(s, ctx)
                    }
                }
            }
            Text(S.betterCompatibility,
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
                    Text(S.syncAbgeglichen, style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
                IdentityStatus.DIFFERS -> Tag(S.out, Tone.PENDING)
                IdentityStatus.FILE_MISSING -> Tag(S.noConfig, Tone.PENDING)
                IdentityStatus.MOD_MISSING -> AddModButton(s.target.requirement, ctx.addMod, primary = false, compact = true)
            }
        }
    }
}
