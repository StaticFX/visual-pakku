package dev.visualpakku.core.launchers

import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.i18n.tr
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.instances.InstanceDiscovery
import dev.visualpakku.core.model.PackSummary
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.writeText

/**
 * Creates an empty instance for a pack in a launcher whose instance format is plain files.
 * Prism: `instance.cfg` + `mmc-pack.json` (Minecraft + loader), Prism resolves the rest on first start.
 * The files themselves are then written by the normal export (InstanceSyncer).
 */
object NewInstances {
    private val loaderUid = mapOf(
        "fabric" to "net.fabricmc.fabric-loader", "quilt" to "org.quiltmc.quilt-loader",
        "forge" to "net.minecraftforge", "neoforge" to "net.neoforged",
    )

    fun prism(discovery: InstanceDiscovery, pack: PackSummary, name: String = pack.name): Outcome<GameInstance> {
        val instances = discovery.prismInstancesFolder()
            ?: return Outcome.Failure(CoreError.Io(tr("Prism's data folder wasn't found. Start Prism once, then try again.", "Prisms Datenordner wurde nicht gefunden. Prism einmal starten, dann erneut versuchen.")))
        val mc = pack.mcVersions.firstOrNull()
            ?: return Outcome.Failure(CoreError.Io(tr("The pack has no Minecraft version.", "Das Pack hat keine Minecraft-Version.")))
        val folder = freeName(instances, name.replace(Regex("[\\\\/:*?\"<>|]"), "").trim().ifBlank { "Pack" })
        val root = instances.resolve(folder).createDirectories()
        root.resolve("minecraft").createDirectories()
        root.resolve("instance.cfg").writeText("InstanceType=OneSix\nname=${name.replace("\n", " ")}\niconKey=default\n")
        val components = buildList {
            add("""{"uid":"net.minecraft","version":"$mc","important":true}""")
            pack.loaders.firstOrNull()?.let { l ->
                loaderUid[l.name.lowercase()]?.let { uid ->
                    if (l.name.lowercase() == "fabric") add("""{"uid":"net.fabricmc.intermediary","version":"$mc"}""")
                    if (l.name.lowercase() == "quilt") add("""{"uid":"net.fabricmc.intermediary","version":"$mc"}""")
                    add("""{"uid":"$uid","version":"${l.version}"}""")
                }
            }
        }
        root.resolve("mmc-pack.json").writeText("""{"components":[${components.joinToString(",")}],"formatVersion":1}""")
        return discovery.inspect(root)?.let { Outcome.Ok(it) }
            ?: Outcome.Failure(CoreError.Io(tr("The new instance couldn't be read back.", "Die neue Instanz konnte nicht gelesen werden.")))
    }

    private fun freeName(dir: Path, base: String): String =
        if (!dir.resolve(base).exists()) base else (2..999).map { "$base $it" }.first { !dir.resolve(it).exists() }
}
