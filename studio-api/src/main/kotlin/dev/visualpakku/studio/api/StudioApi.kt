package dev.visualpakku.studio.api

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.CoroutineScope

/*
 * Visual Pakku Studio's module API. A module adds a workspace page to Studio projects: it reads the
 * pack, and stages file changes that the maker reviews and releases like any other change.
 *
 * Third-party modules are jars in Visual Pakku's modules folder with
 * META-INF/services/dev.visualpakku.studio.api.StudioModule naming their StudioModule class.
 */

/** This API's version. A module built against "major.minor" runs on a host with the same major and a minor at least as high. */
const val API_VERSION = "1.0"

/** A mod the module works with: found by its jar mod ids or platform slugs; [loaders] limits it (empty: any). */
data class ModRequirement(
    val name: String,
    val modIds: Set<String>,
    val modrinth: String? = null,
    val curseforge: String? = null,
    val loaders: Set<String> = emptySet(),
)

/**
 * What a module needs before it can be used in a project. [mods]: any one of them must be in the
 * pack (empty: none needed). [loaders]: the pack's loader is one of these (empty: any). [minecraft]: a
 * version range like "[1.20.1,1.21.2)" (null: any). [modules]: module ids that must be enabled too.
 */
data class Requirements(
    val mods: List<ModRequirement> = emptyList(),
    val loaders: Set<String> = emptySet(),
    val minecraft: String? = null,
    val modules: List<String> = emptyList(),
)

data class ModuleDescriptor(
    /** Unique, stable, e.g. "kubejs" or "com.example.mymodule". */
    val id: String,
    val name: String,
    val description: String,
    val version: String,
    val apiVersion: String = API_VERSION,
    val author: String = "",
    val requires: Requirements = Requirements(),
    /** Service ids it provides to other modules (see [ServiceRegistry]). */
    val provides: List<String> = emptyList(),
)

/** The entry point of a module (one object per module, found by the host). */
interface StudioModule {
    val descriptor: ModuleDescriptor
    /** Shown in the navigation; null: a generic one. */
    val icon: ImageVector? get() = null
    /** A new instance for one open project; called once its requirements are met. */
    fun create(context: ModuleContext): ModuleInstance
}

/** A module working on one project. Disposed when the project is closed or the module disabled. */
interface ModuleInstance {
    /**
     * The module's workspace. By default it's shown in the middle of the editor with some padding;
     * a module that lays out its own panels (outliner, canvas, properties) sets [fillsEditor].
     */
    @Composable fun Content()
    val fillsEditor: Boolean get() = false
    /** Called when the maker releases a version: last-moment file changes (e.g. the version in configs). */
    val releaseHook: ReleaseHook? get() = null
    fun dispose() {}
}

fun interface ReleaseHook {
    /** Files to change for releasing [version] (path → text, null deletes), read through [files]. */
    fun onRelease(version: String, files: PackFiles): Map<String, String?>
}

/** The pack as the module sees it. */
data class PackInfo(
    val name: String,
    val version: String,
    val minecraft: String?,
    val loader: String?,
    val loaderVersion: String?,
    val mods: List<PackMod>,
)

data class PackMod(val name: String, val slugs: Set<String>, val modIds: Set<String>, val fileName: String?)

/**
 * The project's files, as they will be after the maker's planned changes. Changes go through
 * [stage]: one planned change per module, reviewed before anything is written.
 */
interface PackFiles {
    /** A file's text (pack-relative path, "/" separated), or null when there's none. */
    fun read(path: String): String?
    /** Files under [dir] (pack-relative), recursively. */
    fun list(dir: String): List<String>
    /**
     * Puts this module's file changes into the planned changes (replacing its earlier ones):
     * path → new text, null deletes. [overrides]: folders to ship to players, "common"/"client"/"server".
     */
    fun stage(label: String, files: Map<String, String?>, overrides: Map<String, String> = emptyMap(), summary: String? = null)
    /** This module's staged changes, if any. */
    val staged: Map<String, String?>?
    fun discard()
}

/** Every item id and item tag known in the pack (its mods' jars and Minecraft itself). */
interface ItemIndexView {
    val items: Set<String>
    val tags: Set<String>
    fun contains(id: String): Boolean
    fun search(query: String, limit: Int = 12): List<String>
}

class ServiceKey<T : Any>(val id: String)

/** Services modules offer each other (a module's [ModuleDescriptor.provides]). */
interface ServiceRegistry {
    fun <T : Any> provide(key: ServiceKey<T>, impl: T)
    fun <T : Any> get(key: ServiceKey<T>): T?
}

sealed interface AddModResult {
    data object Added : AddModResult
    data class NotFound(val message: String) : AddModResult
    data class NeedsCurseForgeKey(val url: String) : AddModResult
}

interface ModuleContext {
    val descriptor: ModuleDescriptor
    val pack: PackInfo
    val files: PackFiles
    val services: ServiceRegistry
    /** Cancelled when the instance is disposed. */
    val scope: CoroutineScope
    /** Reads the pack's mods (first call may take a moment). */
    suspend fun items(): ItemIndexView
    /** Looks a mod up for the pack's version and puts it into the planned changes. */
    suspend fun addMod(requirement: ModRequirement): AddModResult
    fun openUrl(url: String)
    fun notify(message: String, error: Boolean = false)
    fun showChanges()
}

/**
 * The host's own building blocks, so modules look like the rest of Visual Pakku. Use
 * `LocalStudioUi.current` inside [ModuleInstance.Content].
 */
interface StudioUi {
    @Composable fun Panel(title: String?, modifier: Modifier, content: @Composable () -> Unit)
    @Composable fun Button(label: String, onClick: () -> Unit, primary: Boolean, enabled: Boolean)
    @Composable fun TextField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier)
    /** An item id (or #tag) field with suggestions from the pack. */
    @Composable fun ItemPicker(value: String, onChange: (String) -> Unit, index: ItemIndexView, modifier: Modifier)
    /** An inventory slot: click to pick an item, right-click to empty it. */
    @Composable fun ItemSlot(id: String?, onChange: (String?) -> Unit, index: ItemIndexView, count: Int?)
    @Composable fun Notice(title: String, body: String, warning: Boolean)
}

val LocalStudioUi = staticCompositionLocalOf<StudioUi> { error("StudioUi is provided by Visual Pakku") }
