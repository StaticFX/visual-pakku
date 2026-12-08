package dev.visualpakku.core.curseforge

import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.i18n.S
import dev.visualpakku.core.net.HttpJson
import dev.visualpakku.core.pakku.PakkuMapper
import kotlinx.coroutines.CancellationException
import teksturepako.pakku.api.projects.Project
import java.nio.file.Files

/**
 * The CurseForge side of a project the pack already has from another platform (usually Modrinth),
 * without a CurseForge API key: the pack's own file is downloaded and looked for on the CurseForge
 * project [input] names (see [CurseForgeLink]). The link is then the very same version, so a
 * CurseForge export can list the mod instead of packing its file.
 */
object CurseForgeJoin {
    suspend fun curseForgeSide(existing: Project, input: String): Outcome<Project> {
        val name = PakkuMapper.preferredName(existing)
        val file = existing.files.firstOrNull { it.type == "modrinth" && !it.url.isNullOrBlank() }
            ?: existing.files.firstOrNull { !it.url.isNullOrBlank() }
            ?: return Outcome.Failure(CoreError.Network(S.cfJoinNoFile(name)))
        val tmp = Files.createTempFile("visual-pakku-cf-link", ".jar")
        return try {
            HttpJson.download(file.url!!, tmp)
            CurseForgeLink.projectFor(input, PakkuMapper.kindOf(existing.type), file.fileName, Files.readAllBytes(tmp))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Outcome.Failure(CoreError.Network(S.cfJoinDownloadFailed(name, e.message ?: e.toString())))
        } finally {
            Files.deleteIfExists(tmp)
        }
    }
}
