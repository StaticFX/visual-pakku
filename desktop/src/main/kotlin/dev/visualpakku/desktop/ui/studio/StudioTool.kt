package dev.visualpakku.desktop.ui.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.changes.Change
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.studio.Availability
import dev.visualpakku.core.studio.ModRequirement
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.theme.PixelSection
import dev.visualpakku.desktop.ui.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import dev.visualpakku.studio.api.AddModResult
import kotlinx.coroutines.launch
import java.nio.file.Path

/*
 * The Studio: creator tools for packs the user builds. Each tool works with some mods (it's ready
 * when one of them is in the pack, else it offers to add one) and writes files through one planned
 * change (Change.EditFiles), so everything it does is reviewed like any other change.
 */

/** What a tool gets to work with. */
class StudioContext(
    val details: PackDetails,
    val availability: Availability,
    /** The pack file's text after the planned changes (null: no such file). */
    val effectiveText: (String) -> String?,
    /** Puts the tool's files into the planned changes (replacing its earlier ones). */
    val stage: (Change.EditFiles) -> Unit,
    /** This tool's planned change, if any. */
    val staged: Change.EditFiles?,
    val unstage: () -> Unit,
    /** The linked launcher instance's game folder, to take files from. */
    val instanceDir: Path?,
    val jarModIds: suspend () -> Map<String, Set<String>>,
    val showChanges: () -> Unit,
    /** Puts a mod the tool works with into the planned changes, and says how that went. */
    val addMod: suspend (ModRequirement) -> AddModResult = { AddModResult.NotFound("") },
    /** Every item and item tag in the pack (reads jars on first use; kept afterwards). */
    val itemIndex: suspend () -> dev.visualpakku.core.studio.items.ItemIndex = { dev.visualpakku.core.studio.items.ItemIndex.EMPTY },
) {
    val packDir: Path get() = details.summary.id.path
    val loader: String? get() = details.summary.loaders.firstOrNull()?.name?.lowercase()
    val mcVersion: String? get() = details.summary.mcVersions.firstOrNull()
}

interface StudioTool {
    val id: String
    val title: String
    val subtitle: String
    val icon: ImageVector
    /** Any of these mods makes the tool ready; empty: always ready. */
    val requirements: List<ModRequirement>
    /** The tool shows what's missing itself (per row), so the page leaves out its "needs a mod" card. */
    val showsMissingItself: Boolean get() = false
    /** Lays out its own editor panels (outliner, canvas, properties) instead of a padded page. */
    val fillsEditor: Boolean get() = false
    @Composable fun Content(ctx: StudioContext)
}

/** What a Studio project's workspace needs: its modules, the running session, and the project's actions. */
class StudioHost(
    val entries: List<dev.visualpakku.desktop.studio.ModuleEntry>,
    val session: dev.visualpakku.desktop.studio.ModuleSession,
    /** Whether a module has file changes in the planned changes. */
    val staged: (String) -> Boolean = { false },
    val unstage: (String) -> Unit = {},
    val showChanges: () -> Unit = {},
    /** Turns a module on or off for this project. */
    val onToggle: (String, Boolean) -> Unit = { _, _ -> },
    /** Puts a missing mod into the planned changes (looked up on its platform first). */
    val onAddMod: suspend (ModRequirement) -> AddModResult,
    /** The project in the library (player side). */
    val onOpenInLibrary: () -> Unit = {},
    /** Takes the pack out of Studio (it stays in the library). */
    val onLeave: () -> Unit = {},
    /** Releasing the project (null while it's read). */
    val releases: ReleaseActions? = null,
    /** Back to all projects. */
    val onClose: () -> Unit = {},
    /** Goes up when the project's overview should show (e.g. its crumb was clicked). */
    val dashboardTick: Int = 0,
    /** Trying the working copy in the game. */
    val test: StudioTest = StudioTest(),
    /** Module edits written into the project this session (newest last), and undoing the newest. */
    val edits: List<dev.visualpakku.desktop.studio.StudioEdit> = emptyList(),
    val onUndo: () -> Unit = {},
    /** Planned changes that aren't applied yet (mods, loader, …). */
    val planned: Int = 0,
    /** Problems found in the pack, and showing them. */
    val problems: Int = 0,
    val onProblems: () -> Unit = {},
)

/** How trying the pack stands: where it's tested, and the last run. */
class StudioTest(
    /** The launcher instance it's tested in ("Prism: Demo Pack"), null: none set up yet. */
    val instance: String? = null,
    val state: TestState = TestState.Idle,
    /** Updates the instance with the working copy and starts it (or sets one up first). */
    val run: () -> Unit = {},
    /** Picks or creates the instance to test in. */
    val setUp: () -> Unit = {},
)

sealed interface TestState {
    data object Idle : TestState
    data class Working(val text: String) : TestState
    data class Done(val at: Long, val text: String) : TestState
    data class Failed(val text: String) : TestState
}

const val MODULES_PAGE = "__modules"

/** A module's page (or managing modules): the module itself, or why it's locked. */
@Composable
fun StudioPage(id: String, host: StudioHost) {
    if (id == MODULES_PAGE) { ModulesPage(host); return }
    if (id == RELEASES_PAGE) { host.releases?.let { ReleasesPage(it) } ?: LoadingState(tr("Reading the releases …", "Lese die Veröffentlichungen …")); return }
    val extra = AppTheme.extra
    val entry = host.entries.firstOrNull { it.id == id } ?: return
    val d = entry.module.descriptor
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(d.name, style = MaterialTheme.typography.titleMedium)
            Text(d.description, style = MaterialTheme.typography.bodySmall, color = extra.subtle, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (host.staged(id)) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AppIcon(Icons.Clock, extra.pending, 14.dp)
                TextLink(tr("In your planned changes", "In deinen geplanten Änderungen"), host.showChanges)
                TextLink(tr("Discard", "Verwerfen"), { host.unstage(id) }, color = extra.muted)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val instance = host.session.instance(id)
            if (entry.locks.isNotEmpty() || instance == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LockedModuleCard(entry, host) }
            else CompositionLocalProvider(dev.visualpakku.studio.api.LocalStudioUi provides dev.visualpakku.desktop.studio.HostStudioUi) { instance.Content() }
        }
    }
}

/**
 * A module's tab: its own editor, or (locked) why it can't be used yet, or managing modules.
 * Modules that don't lay out panels themselves get the canvas, padded.
 */
@Composable
fun ModuleWorkspace(id: String, host: StudioHost) {
    if (id == MODULES_PAGE) { EditorLayout(grid = false) { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(20.dp)) { ModulesPage(host) } }; return }
    val entry = host.entries.firstOrNull { it.id == id } ?: return
    val instance = host.session.instance(id)
    if (entry.locks.isNotEmpty() || instance == null) { EditorLayout { LockedModuleCard(entry, host, Modifier.align(Alignment.Center)) }; return }
    CompositionLocalProvider(dev.visualpakku.studio.api.LocalStudioUi provides dev.visualpakku.desktop.studio.HostStudioUi) {
        if (instance.fillsEditor) instance.Content()
        else EditorLayout(grid = false) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 24.dp, vertical = 16.dp)) { instance.Content() }
        }
    }
}

/** Why a module can't be used yet, with what fixes each reason right there. */
@Composable
fun LockedModuleCard(entry: dev.visualpakku.desktop.studio.ModuleEntry, host: StudioHost, modifier: Modifier = Modifier) {
    val extra = AppTheme.extra
    Column(
        modifier.width(440.dp).panel(extra.elevated, corner = 4.dp).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(56.dp).slot(border = extra.base.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) { AppIcon(Icons.Lock, extra.base, 28.dp) }
        Text(tr("${entry.module.descriptor.name} can't be used yet", "${entry.module.descriptor.name} kann noch nicht genutzt werden"),
            style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        entry.locks.forEach { lock ->
            when (lock) {
                is dev.visualpakku.desktop.studio.ModuleLock.MissingMod -> {
                    Text(lock.text, color = extra.muted)
                    lock.options.forEachIndexed { i, r -> AddModButton(dev.visualpakku.desktop.studio.ModuleRules.core(r), host.onAddMod, primary = i == 0) }
                    Text(tr("Then apply the planned changes: the module unlocks.", "Dann die geplanten Änderungen übernehmen: Das Modul wird freigeschaltet."),
                        style = MaterialTheme.typography.bodySmall, color = extra.subtle, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
                is dev.visualpakku.desktop.studio.ModuleLock.NeedsModule -> {
                    Text(lock.text, color = extra.muted)
                    if (host.entries.any { it.id == lock.id }) BlockButton(onClick = { host.onToggle(lock.id, true) }) { IconLabel(Icons.Check, tr("Turn on ${lock.name}", "${lock.name} einschalten")) }
                }
                else -> Text(lock.text, color = extra.warning, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

/** Every installed module: what it does, what it needs, and whether it's on in this project. */
@Composable
fun ModulesPage(host: StudioHost) {
    val extra = AppTheme.extra
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppIcon(Icons.Sparkles, extra.base, 20.dp)
            Column(Modifier.weight(1f)) {
                Text(tr("Modules", "Module"), style = MaterialTheme.typography.titleLarge)
                Text(tr("Turn on the modules this project uses. They're saved with the pack, for everyone working on it.",
                    "Schalte die Module ein, die dieses Projekt nutzt. Sie werden mit dem Pack gespeichert, für alle, die daran arbeiten."),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
        host.entries.forEach { e ->
            val d = e.module.descriptor
            Row(Modifier.fillMaxWidth().panel().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(40.dp).slot(), contentAlignment = Alignment.Center) { AppIcon(e.module.icon ?: Icons.Box, if (e.enabled) extra.base else extra.subtle, 20.dp) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(d.name, fontWeight = FontWeight.SemiBold)
                        Text("v${d.version}" + if (d.author.isNotBlank()) " · ${d.author}" else "", style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                        if (e.builtIn) Pill(tr("Built in", "Eingebaut"), extra.muted)
                    }
                    Text(d.description, style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    if (!(e.enabled && e.locks.isNotEmpty())) requirementsText(d.requires)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = extra.subtle) }
                    if (e.enabled && e.locks.isNotEmpty()) Text(e.locks.joinToString(" · ") { it.text }, style = MaterialTheme.typography.bodySmall, color = extra.warning)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(e.enabled, { on -> host.onToggle(e.id, on) }, Modifier.size(28.dp))
                    Text(tr("On", "An"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
            }
        }
        Text(tr("More modules: put a module's .jar into Visual Pakku's modules folder (Settings → Storage) and restart.",
            "Weitere Module: Lege die .jar eines Moduls in den Modul-Ordner von Visual Pakku (Einstellungen → Speicher) und starte neu."),
            style = MaterialTheme.typography.bodySmall, color = extra.subtle)
    }
}

private fun requirementsText(r: dev.visualpakku.studio.api.Requirements): String? = listOfNotNull(
    r.mods.takeIf { it.isNotEmpty() }?.let { tr("Needs ", "Braucht ") + it.joinToString(tr(" or ", " oder ")) { m -> m.name } },
    r.loaders.takeIf { it.isNotEmpty() }?.let { tr("for ", "für ") + it.joinToString() },
    r.minecraft?.let { "Minecraft $it" },
    r.modules.takeIf { it.isNotEmpty() }?.let { tr("with module ", "mit Modul ") + it.joinToString() },
).joinToString(" · ").ifEmpty { null }

/**
 * "Add <mod>": looks the mod up for the pack's Minecraft version and loader and puts it into the
 * planned changes, then says how that went right where it was clicked.
 */
@Composable
fun AddModButton(req: ModRequirement, add: suspend (ModRequirement) -> AddModResult, primary: Boolean = true, compact: Boolean = false) {
    val extra = AppTheme.extra
    val scope = rememberCoroutineScope()
    var state by remember(req) { mutableStateOf<AddModResult?>(null) }
    var busy by remember(req) { mutableStateOf(false) }
    val openUrl = LocalOpenUrl.current
    Column(horizontalAlignment = if (compact) Alignment.End else Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when (val st = state) {
            AddModResult.Added -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AppIcon(Icons.Clock, extra.pending, 14.dp)
                Text(tr("${req.name} is in your planned changes", "${req.name} ist in deinen geplanten Änderungen"), style = MaterialTheme.typography.bodySmall, color = extra.pending)
            }
            else -> BlockButton(variant = if (primary) BlockVariant.Primary else BlockVariant.Secondary, enabled = !busy, onClick = {
                busy = true
                scope.launch { state = add(req); busy = false }
            }) {
                if (busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CheckingIndicator(14.dp, androidx.compose.material3.LocalContentColor.current); Text(tr("Looking …", "Suche …"))
                } else IconLabel(Icons.Plus, if (compact) tr("Add mod", "Mod hinzufügen") else tr("Add ${req.name}", "${req.name} hinzufügen"))
            }
        }
        when (val st = state) {
            is AddModResult.NotFound -> Text(st.message, style = MaterialTheme.typography.bodySmall, color = extra.warning,
                textAlign = if (compact) androidx.compose.ui.text.style.TextAlign.End else androidx.compose.ui.text.style.TextAlign.Center)
            is AddModResult.NeedsCurseForgeKey -> Column(horizontalAlignment = if (compact) Alignment.End else Alignment.CenterHorizontally) {
                Text(tr("${req.name} is only on CurseForge, which needs an API key (Settings).", "${req.name} gibt es nur auf CurseForge, dafür braucht es einen API-Key (Einstellungen)."),
                    style = MaterialTheme.typography.bodySmall, color = extra.warning, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                TextLink(tr("Open it on curseforge.com", "Auf curseforge.com öffnen"), { openUrl(st.url) }, Icons.ExternalLink)
            }
            else -> Unit
        }
    }
}
