package dev.visualpakku.core.sync

import dev.visualpakku.core.local.JarModIds
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

/** The same mod more than once in an instance's mods folder: Minecraft refuses to start or loads both. */
data class InstanceDuplicate(
    /** The mod id the files share (or the file name stem when they don't declare one). */
    val modId: String,
    /** Paths relative to the game dir, e.g. "mods/example-mod-0.6.9.jar". */
    val files: List<String>,
)

object InstanceDuplicates {
    /** Active jars (not .disabled) in `<gameDir>/mods` that declare the same mod id. */
    fun find(gameDir: Path): List<InstanceDuplicate> {
        val dir = gameDir.resolve("mods")
        if (!dir.isDirectory()) return emptyList()
        val jars = dir.listDirectoryEntries("*.jar").filter { it.isRegularFile() && !it.name.startsWith(".") }
        val byId = linkedMapOf<String, MutableList<String>>()
        for (jar in jars) {
            // a jar can carry several mods; any shared one makes it a duplicate
            for (id in JarModIds.read(jar)) byId.getOrPut(id.lowercase()) { mutableListOf() } += "mods/${jar.name}"
        }
        return byId.filter { it.value.size > 1 }
            .map { (id, files) -> InstanceDuplicate(id, files.sorted()) }
            // a pair of jars that shares several ids is one duplicate, not several
            .distinctBy { it.files }
            .sortedBy { it.modId }
    }
}
