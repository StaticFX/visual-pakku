package dev.visualpakku.desktop.studio

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.changes.Change
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.pakku.OverrideScope
import dev.visualpakku.core.studio.items.ItemIndex
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.PixelSection
import dev.visualpakku.desktop.ui.*
import dev.visualpakku.desktop.ui.studio.StudioContext
import dev.visualpakku.desktop.ui.studio.StudioTool
import dev.visualpakku.desktop.ui.studio.IdentityTool
import dev.visualpakku.desktop.ui.studio.DefaultsTool
import dev.visualpakku.desktop.ui.studio.KubeJsTool
import dev.visualpakku.desktop.ui.studio.QuestTool
import dev.visualpakku.studio.api.*
import kotlinx.coroutines.CoroutineScope
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isRegularFile

/**
 * What the open project looks like right now, for the modules running on it. Updated on every
 * recomposition, so a module's context (created once) always reads the current state.
 */
class StudioEnv {
    var details: PackDetails? = null
    var changes: List<Change> = emptyList()
    var jarModIds: Map<String, Set<String>> = emptyMap()
    var instanceDir: Path? = null
    lateinit var effectiveText: (String) -> String?
    lateinit var stage: (Change.EditFiles) -> Unit
    lateinit var unstage: (String) -> Unit
    lateinit var itemIndex: suspend () -> ItemIndex
    lateinit var addMod: suspend (dev.visualpakku.core.studio.ModRequirement) -> AddModResult
    lateinit var openUrl: (String) -> Unit
    lateinit var notify: (String, Boolean) -> Unit
    lateinit var showChanges: () -> Unit
    lateinit var availability: (List<dev.visualpakku.core.studio.ModRequirement>) -> dev.visualpakku.core.studio.Availability

    fun staged(moduleId: String): Change.EditFiles? = changes.filterIsInstance<Change.EditFiles>().firstOrNull { it.tool == moduleId }
}

private fun scopeOf(s: String) = when (s.lowercase()) { "client" -> OverrideScope.CLIENT; "server" -> OverrideScope.SERVER; else -> OverrideScope.COMMON }

/** The API's view of the item index. */
class ItemIndexAdapter(val index: ItemIndex) : ItemIndexView {
    override val items get() = index.items
    override val tags get() = index.tags
    override fun contains(id: String) = index.contains(id)
    override fun search(query: String, limit: Int) = index.search(query, limit)
}

/** One module's context on one project. */
class HostModuleContext(
    override val descriptor: ModuleDescriptor,
    private val env: StudioEnv,
    override val services: ServiceRegistry,
    override val scope: CoroutineScope,
) : ModuleContext {
    private val id get() = descriptor.id
    private val details get() = env.details!!

    override val pack: PackInfo get() = details.let { d ->
        PackInfo(d.summary.name, d.summary.version, d.summary.mcVersions.firstOrNull(), d.summary.loaders.firstOrNull()?.name?.lowercase(),
            d.summary.loaders.firstOrNull()?.version, d.projects.map { p -> PackMod(p.name, p.slugs.values.toSet(), env.jarModIds[p.id].orEmpty() + p.localFile?.modIds.orEmpty(), p.fileName) })
    }

    override val files: PackFiles = object : PackFiles {
        override fun read(path: String) = env.effectiveText(path)
        override fun list(dir: String): List<String> {
            val root = details.summary.id.path
            val d = root.resolve(dir)
            val onDisk = if (!Files.isDirectory(d)) emptyList() else Files.walk(d).use { s -> s.filter { it.isRegularFile() }.map { root.relativize(it).toString().replace('\\', '/') }.toList() }
            // files staged anew count, staged deletions don't
            val staged = env.changes.filterIsInstance<Change.EditFiles>().flatMap { it.files.entries }.filter { it.key.startsWith(dir.trimEnd('/') + "/") }
            return (onDisk + staged.filter { it.value != null }.map { it.key } - staged.filter { it.value == null }.map { it.key }.toSet()).distinct().sorted()
        }
        override fun stage(label: String, files: Map<String, String?>, overrides: Map<String, String>, summary: String?) =
            env.stage(Change.EditFiles(id, label, files, overrides.mapValues { scopeOf(it.value) }, summary))
        override val staged get() = env.staged(id)?.files
        override fun discard() = env.unstage("files:$id")
    }

    override suspend fun items(): ItemIndexView = ItemIndexAdapter(env.itemIndex())
    override suspend fun addMod(requirement: ModRequirement) = env.addMod(ModuleRules.core(requirement))
    override fun openUrl(url: String) = env.openUrl(url)
    override fun notify(message: String, error: Boolean) = env.notify(message, error)
    override fun showChanges() = env.showChanges()

    /** The pack identity files for releasing [version] (only the mods in the pack, only what changes). */
    fun identityFiles(version: String): Map<String, String?> {
        val d = details
        return dev.visualpakku.core.studio.identity.PackIdentity.plan(
            dev.visualpakku.core.studio.identity.Identity(d.summary.name, version), pack.loader, pack.minecraft,
            present = { t -> dev.visualpakku.core.studio.StudioCatalog.matches(t.requirement, d.projects, env.jarModIds).isNotEmpty() },
            read = env.effectiveText,
        ).mapNotNull { s -> s.synced?.let { s.path to it } }.toMap()
    }

    /** The richer context the built-in tools work with. */
    fun studio(requirements: List<ModRequirement>): StudioContext = StudioContext(
        details = details, availability = env.availability(requirements.map(ModuleRules::core)),
        effectiveText = env.effectiveText, stage = env.stage, staged = env.staged(id), unstage = { env.unstage("files:$id") },
        instanceDir = env.instanceDir, jarModIds = { env.jarModIds }, showChanges = env.showChanges,
        addMod = env.addMod, itemIndex = env.itemIndex,
    )
}

/** The host's building blocks for modules (LocalStudioUi). */
object HostStudioUi : StudioUi {
    @Composable override fun Panel(title: String?, modifier: Modifier, content: @Composable () -> Unit) {
        Column(modifier.panel().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            title?.let { Text(it.uppercase(), style = PixelSection, color = AppTheme.extra.muted) }
            content()
        }
    }
    @Composable override fun Button(label: String, onClick: () -> Unit, primary: Boolean, enabled: Boolean) =
        BlockButton(variant = if (primary) BlockVariant.Primary else BlockVariant.Secondary, enabled = enabled, onClick = onClick) { Text(label) }
    @Composable override fun TextField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier) = TextInput(value, onChange, modifier, placeholder)
    @Composable override fun ItemPicker(value: String, onChange: (String) -> Unit, index: ItemIndexView, modifier: Modifier) =
        dev.visualpakku.desktop.ui.studio.ItemPicker(value, onChange, coreIndex(index), modifier)
    @Composable override fun ItemSlot(id: String?, onChange: (String?) -> Unit, index: ItemIndexView, count: Int?) =
        dev.visualpakku.desktop.ui.studio.ItemSlot(id, coreIndex(index), listOfNotNull(id), onChange, count = count)
    @Composable override fun Notice(title: String, body: String, warning: Boolean) {
        Column(Modifier.fillMaxWidth().panel().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, color = if (warning) AppTheme.extra.warning else MaterialTheme.colorScheme.onSurface)
            Text(body, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
        }
    }
    private fun coreIndex(v: ItemIndexView) = (v as? ItemIndexAdapter)?.index ?: ItemIndex(v.items, v.tags)
}

/** A built-in tool as a module: it gets the host's richer context. */
class ToolModule(
    private val tool: StudioTool,
    override val descriptor: ModuleDescriptor,
    private val onRelease: ((HostModuleContext, String) -> Map<String, String?>)? = null,
) : StudioModule {
    override val icon get() = tool.icon
    override fun create(context: ModuleContext): ModuleInstance = object : ModuleInstance {
        @Composable override fun Content() = tool.Content((context as HostModuleContext).studio(descriptor.requires.mods))
        override val fillsEditor get() = tool.fillsEditor
        override val releaseHook: ReleaseHook? = onRelease?.let { f -> ReleaseHook { version, _ -> f(context as HostModuleContext, version) } }
    }
}

/** The modules Visual Pakku ships. */
object BuiltInModules {
    private const val V = "1.0.0"
    private const val BY = "Visual Pakku"
    private fun api(r: dev.visualpakku.core.studio.ModRequirement) = ModRequirement(r.name, r.modIds, r.modrinth, r.curseforge, r.loaders)

    val all: List<StudioModule> by lazy {
        listOf(
            // on every release: the new version into BCC, Crash Assistant and the window title
            ToolModule(IdentityTool, ModuleDescriptor("identity", IdentityTool.title, IdentityTool.subtitle, V, author = BY)) { ctx, version -> ctx.identityFiles(version) },
            ToolModule(DefaultsTool, ModuleDescriptor("defaults", DefaultsTool.title, DefaultsTool.subtitle, V, author = BY)),
            ToolModule(KubeJsTool, ModuleDescriptor("kubejs", KubeJsTool.title, KubeJsTool.subtitle, V, author = BY,
                requires = Requirements(mods = KubeJsTool.requirements.map(::api)), provides = listOf("kubejs.scripts"))),
            ToolModule(QuestTool, ModuleDescriptor("ftbquests", QuestTool.title, QuestTool.subtitle, V, author = BY,
                requires = Requirements(mods = QuestTool.requirements.map(::api)))),
        )
    }
    val ids: Set<String> get() = all.map { it.descriptor.id }.toSet()
}
