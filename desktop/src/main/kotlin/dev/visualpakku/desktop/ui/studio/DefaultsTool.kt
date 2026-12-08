package dev.visualpakku.desktop.ui.studio

import dev.visualpakku.core.i18n.S

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.changes.Change
import dev.visualpakku.core.studio.StudioCatalog
import dev.visualpakku.core.studio.options.*
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.nio.file.Files

/**
 * "Defaults & keybinds": the options players start with. First the thing most packs get wrong (an
 * options.txt in the pack's root replaces the player's own on every update), then the common
 * settings, the resource-pack order and the keybinds with their conflicts.
 */
object DefaultsTool : StudioTool {
    override val id = "defaults"
    override val title get() = S.defaults
    override val subtitle get() = S.settingsKeys
    override val icon = Icons.Settings
    override val requirements = emptyList<dev.visualpakku.core.studio.ModRequirement>()
    override val showsMissingItself = true

    private val common = listOf(
        "renderDistance" to S.render,
        "simulationDistance" to S.simulation,
        "guiScale" to S.gUI,
        "maxFps" to S.max,
        "fov" to S.fOV,
        "graphicsMode" to S.graphics,
        "lang" to S.language,
    )

    @Composable
    override fun Content(ctx: StudioContext) {
        val extra = AppTheme.extra
        val jarIds by produceState(emptyMap<String, Set<String>>(), ctx.details) { value = withContext(Dispatchers.IO) { ctx.jarModIds() } }
        val scope = rememberCoroutineScope()
        val found = remember(ctx.details, ctx.staged) { PackDefaults.found(ctx.effectiveText) }
        val active = found.firstOrNull()
        val suggested = PackDefaults.suggestedMod(ctx.loader)
        fun has(m: dev.visualpakku.core.studio.ModRequirement) = StudioCatalog.matches(m, ctx.details.projects, jarIds).isNotEmpty()
        // where defaults should live: with the mod the pack already has, else the suggested one
        val target = when {
            has(PackDefaults.YOSBR_MOD) -> DefaultsLocation.YOSBR
            has(PackDefaults.DEFAULT_OPTIONS_MOD) -> DefaultsLocation.DEFAULT_OPTIONS
            else -> PackDefaults.locationOf(suggested)
        }
        val targetMod = if (target == DefaultsLocation.YOSBR) PackDefaults.YOSBR_MOD else PackDefaults.DEFAULT_OPTIONS_MOD

        fun stage(location: DefaultsLocation, options: OptionsTxt) = ctx.stage(Change.EditFiles(
            tool = id, label = S.editDefault,
            files = PackDefaults.files(location, options), overrides = mapOf(PackDefaults.overrideFor(location)),
        ))

        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                active == null -> Notice(Icons.Info, extra.muted, S.packShips,
                    S.playersStart) {
                    ctx.instanceDir?.resolve("options.txt")?.takeIf { Files.isRegularFile(it) }?.let { file ->
                        BlockButton(onClick = {
                            if (!has(targetMod)) scope.launch { ctx.addMod(targetMod) }
                            stage(target, OptionsTxt.parse(Files.readString(file)))
                        }) { IconLabel(Icons.FolderInput, S.takeFrom) }
                    }
                }
                !active.location.respectsPlayers -> Notice(Icons.TriangleAlert, extra.warning,
                    S.packReplaces,
                    S.optionsTxtPacks(targetMod.name)) {
                    BlockButton(onClick = {
                        if (!has(targetMod)) scope.launch { ctx.addMod(targetMod) }
                        ctx.stage(Change.EditFiles(
                            tool = id, label = S.keepPlayers(targetMod.name),
                            files = PackDefaults.move(active, target), overrides = mapOf(PackDefaults.overrideFor(target)),
                            dropOverrides = listOf("options.txt"), summary = S.optionsTxt(target.optionsPath),
                        ))
                    }) { IconLabel(Icons.ArrowRight, if (has(targetMod)) S.moveTargetModName(targetMod.name) else S.addMove(targetMod.name)) }
                }
                else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 16.dp)
                    Text(S.playersKeep(active.location.optionsPath),
                        style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
            }
            if (active != null) Editor(active) { stage(active.location, it) }
        }
    }

    @Composable
    private fun Editor(d: PackDefaults, onChange: (OptionsTxt) -> Unit) {
        val extra = AppTheme.extra
        fun edit(f: (OptionsTxt) -> Unit) = onChange(d.options.copy().also(f))
        Section(S.settings) {
            common.forEach { (key, label) ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f))
                    var v by remember(d) { mutableStateOf(d.options[key] ?: "") }
                    TextInput(v, { v = it; if (it.isNotBlank()) edit { o -> o[key] = it.trim() } }, Modifier.width(200.dp), placeholder = S.minecraftDefault)
                }
            }
        }
        val packs = d.options.resourcePacks
        if (packs.isNotEmpty()) Section(S.resourcePacks) {
            // options.txt lists them bottom-up: the last is on top
            packs.asReversed().forEachIndexed { i, p ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(p.removePrefix("file/"), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val idx = packs.size - 1 - i
                    IconAction(Icons.ChevronUp, S.up, enabled = idx < packs.lastIndex) { edit { o -> o.resourcePacks = packs.toMutableList().also { l -> l.add(idx + 1, l.removeAt(idx)) } } }
                    IconAction(Icons.ChevronDown, S.down, enabled = idx > 0) { edit { o -> o.resourcePacks = packs.toMutableList().also { l -> l.add(idx - 1, l.removeAt(idx)) } } }
                }
            }
        }
        val binds = d.options.keybinds
        val conflicts = Keybinds.conflicts(binds)
        val clashing = conflicts.flatMap { it.actions }.toSet()
        if (binds.isNotEmpty()) Section(S.keybindsTasten, count = binds.size) {
            if (conflicts.isNotEmpty()) Text(S.keysUsed(conflicts.size),
                style = MaterialTheme.typography.bodySmall, color = extra.warning, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
            binds.entries.sortedWith(compareBy({ it.key !in clashing }, { it.key })).forEach { (action, key) ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (action in clashing) AppIcon(Icons.TriangleAlert, extra.warning, 13.dp) else Spacer(Modifier.width(13.dp))
                    Text(Keybinds.actionLabel(action), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(Keybinds.keyLabel(key), style = MaterialTheme.typography.bodySmall, color = if (action in clashing) extra.warning else extra.muted, modifier = Modifier.width(120.dp))
                    var v by remember(d, action) { mutableStateOf(key) }
                    TextInput(v, { v = it; if (it.startsWith("key.")) edit { o -> o.setKeybind(action, it.trim()) } }, Modifier.width(220.dp))
                }
            }
        }
    }

    @Composable
    private fun Section(title: String, count: Int? = null, content: @Composable ColumnScope.() -> Unit) {
        Column(Modifier.fillMaxWidth().panel().padding(vertical = 8.dp)) {
            SectionLabel(title, Modifier.padding(horizontal = 14.dp, vertical = 6.dp), count = count)
            content()
        }
    }

    @Composable
    private fun Notice(icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color, title: String, body: String, action: @Composable () -> Unit) {
        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(color.copy(alpha = 0.08f)).border(1.dp, color.copy(alpha = 0.4f), MaterialTheme.shapes.medium).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AppIcon(icon, color, 18.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(body, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
            }
            action()
        }
    }
}
