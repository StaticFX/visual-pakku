package dev.visualpakku.desktop.ui.studio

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
import dev.visualpakku.desktop.theme.PixelSection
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
    override val title get() = tr("Defaults & keys", "Standards & Tasten")
    override val subtitle get() = tr("The settings and keys players start with, without overwriting their own.", "Die Einstellungen und Tasten, mit denen Spieler starten, ohne ihre eigenen zu überschreiben.")
    override val icon = Icons.Settings
    override val requirements = emptyList<dev.visualpakku.core.studio.ModRequirement>()
    override val showsMissingItself = true

    private val common = listOf(
        "renderDistance" to tr("Render distance", "Sichtweite"),
        "simulationDistance" to tr("Simulation distance", "Simulationsdistanz"),
        "guiScale" to tr("GUI scale (0 = auto)", "GUI-Größe (0 = auto)"),
        "maxFps" to tr("Max FPS", "Max. FPS"),
        "fov" to tr("FOV (0 = 70°, 1 = 110°)", "Sichtfeld (0 = 70°, 1 = 110°)"),
        "graphicsMode" to tr("Graphics (0 fast, 1 fancy, 2 fabulous)", "Grafik (0 schnell, 1 schön, 2 fabelhaft)"),
        "lang" to tr("Language", "Sprache"),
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
            tool = id, label = tr("Edit the default options", "Standard-Optionen bearbeiten"),
            files = PackDefaults.files(location, options), overrides = mapOf(PackDefaults.overrideFor(location)),
        ))

        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                active == null -> Notice(Icons.Info, extra.muted, tr("This pack ships no default options", "Dieses Pack liefert keine Standard-Optionen"),
                    tr("Players start with Minecraft's own defaults. Take the options from your instance to give them yours.",
                        "Spieler starten mit den Standards von Minecraft. Übernimm die Optionen aus deiner Instanz, um ihnen deine mitzugeben.")) {
                    ctx.instanceDir?.resolve("options.txt")?.takeIf { Files.isRegularFile(it) }?.let { file ->
                        BlockButton(onClick = {
                            if (!has(targetMod)) scope.launch { ctx.addMod(targetMod) }
                            stage(target, OptionsTxt.parse(Files.readString(file)))
                        }) { IconLabel(Icons.FolderInput, tr("Take from the linked instance", "Aus der verknüpften Instanz übernehmen")) }
                    }
                }
                !active.location.respectsPlayers -> Notice(Icons.TriangleAlert, extra.warning,
                    tr("Your pack replaces players' settings on every update", "Dein Pack ersetzt bei jedem Update die Einstellungen der Spieler"),
                    tr("options.txt in the pack's root is copied over the player's own file each time the pack updates: their keybinds, video settings and resource packs are reset. With ${targetMod.name} the defaults are used only when a player starts the pack the first time.",
                        "options.txt im Pack-Hauptordner wird bei jedem Update über die Datei des Spielers kopiert: Tasten, Grafik und Ressourcenpakete werden zurückgesetzt. Mit ${targetMod.name} gelten die Standards nur beim ersten Start.")) {
                    BlockButton(onClick = {
                        if (!has(targetMod)) scope.launch { ctx.addMod(targetMod) }
                        ctx.stage(Change.EditFiles(
                            tool = id, label = tr("Keep players' settings (${targetMod.name})", "Einstellungen der Spieler behalten (${targetMod.name})"),
                            files = PackDefaults.move(active, target), overrides = mapOf(PackDefaults.overrideFor(target)),
                            dropOverrides = listOf("options.txt"), summary = tr("options.txt → ${target.optionsPath}", "options.txt → ${target.optionsPath}"),
                        ))
                    }) { IconLabel(Icons.ArrowRight, if (has(targetMod)) tr("Move to ${targetMod.name}", "Zu ${targetMod.name} verschieben") else tr("Add ${targetMod.name} and move", "${targetMod.name} hinzufügen und verschieben")) }
                }
                else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppIcon(Icons.CircleCheck, MaterialTheme.colorScheme.primary, 16.dp)
                    Text(tr("Players keep their own settings: these defaults apply only on a player's first start (${active.location.optionsPath}).",
                        "Spieler behalten ihre Einstellungen: Diese Standards gelten nur beim ersten Start (${active.location.optionsPath})."),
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
        Section(tr("Settings", "Einstellungen")) {
            common.forEach { (key, label) ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f))
                    var v by remember(d) { mutableStateOf(d.options[key] ?: "") }
                    TextInput(v, { v = it; if (it.isNotBlank()) edit { o -> o[key] = it.trim() } }, Modifier.width(200.dp), placeholder = tr("Minecraft default", "Standard von Minecraft"))
                }
            }
        }
        val packs = d.options.resourcePacks
        if (packs.isNotEmpty()) Section(tr("Resource packs (top wins)", "Ressourcenpakete (oben gewinnt)")) {
            // options.txt lists them bottom-up: the last is on top
            packs.asReversed().forEachIndexed { i, p ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(p.removePrefix("file/"), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val idx = packs.size - 1 - i
                    IconAction(Icons.ChevronUp, tr("Up", "Hoch"), enabled = idx < packs.lastIndex) { edit { o -> o.resourcePacks = packs.toMutableList().also { l -> l.add(idx + 1, l.removeAt(idx)) } } }
                    IconAction(Icons.ChevronDown, tr("Down", "Runter"), enabled = idx > 0) { edit { o -> o.resourcePacks = packs.toMutableList().also { l -> l.add(idx - 1, l.removeAt(idx)) } } }
                }
            }
        }
        val binds = d.options.keybinds
        val conflicts = Keybinds.conflicts(binds)
        val clashing = conflicts.flatMap { it.actions }.toSet()
        if (binds.isNotEmpty()) Section(tr("Keybinds", "Tasten") + "  " + binds.size) {
            if (conflicts.isNotEmpty()) Text(trn(conflicts.size, "1 key is used for more than one action (some mods only use keys in certain screens, so not every one is a real problem).",
                "${conflicts.size} keys are used for more than one action (some mods only use keys in certain screens, so not every one is a real problem).",
                "1 Taste ist mehrfach belegt (manche Mods nutzen Tasten nur in bestimmten Menüs, nicht jede Doppelung ist ein Problem).",
                "${conflicts.size} Tasten sind mehrfach belegt (manche Mods nutzen Tasten nur in bestimmten Menüs, nicht jede Doppelung ist ein Problem)."),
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
    private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
        Column(Modifier.fillMaxWidth().panel().padding(vertical = 8.dp)) {
            Text(title.uppercase(), style = PixelSection, color = AppTheme.extra.muted, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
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
