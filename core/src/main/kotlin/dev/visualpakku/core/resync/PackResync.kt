package dev.visualpakku.core.resync

import com.github.michaelbull.result.get
import com.github.michaelbull.result.getOrElse
import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.i18n.tr
import dev.visualpakku.core.i18n.trn
import dev.visualpakku.core.local.LocalFiles
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.pakku.PakkuMapper
import dev.visualpakku.core.pakku.PakkuSession
import dev.visualpakku.core.sync.Hashing
import kotlinx.coroutines.CancellationException
import teksturepako.pakku.api.actions.sync.detectProjects
import teksturepako.pakku.api.data.LockFile
import teksturepako.pakku.api.projects.Project
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.name

/** Something a resync found: a better source for a file or project of the pack. */
sealed interface ResyncFinding {
    /** Stable id; also the key of the staged change. */
    val key: String
    val name: String

    /** A local jar that a platform knows (matched by checksum): it can become a normal platform project. */
    data class LocalFileOnPlatform(
        override val key: String, override val name: String,
        val localId: String, val fileName: String, val platforms: Set<Platform>,
        /** Linking it changes the pack's target from Modrinth to Modrinth + CurseForge. */
        val switchesTarget: Boolean = false,
        /** Not this exact file but the same mod, found by what the jar says it is; linking brings its newest fitting file. */
        val byName: Boolean = false,
    ) : ResyncFinding

    /** A project that is also on another platform of the pack (matched by slug, names checked). */
    data class AlsoOnPlatform(
        override val key: String, override val name: String,
        val projectId: String, val platform: Platform, val foundName: String,
    ) : ResyncFinding
}

data class ResyncResult(val findings: List<ResyncFinding>, val notes: List<String>)

/**
 * "Where do these mods come from?" again: matches local files against the platforms by checksum
 * (Pakku's detection, like importing an instance) and looks for projects on the pack's other
 * platforms. Findings are kept in memory and applied to any copy of the pack (the changeset sandbox).
 */
class PackResync(
    /** Folders with CurseForge app instances; their metadata identifies local jars without an API key. */
    private val curseForgeInstanceDirs: () -> List<Path> = { emptyList() },
    /** Name search on Modrinth / CurseForge, for jars whose project slug isn't their name ("More Propulsion" may live anywhere). */
    private val search: dev.visualpakku.core.ProjectSearch? = null,
    private val hasCurseForgeKey: () -> Boolean,
) {
    private val found = ConcurrentHashMap<String, Project>()
    private val localNotes = java.util.Collections.synchronizedList(mutableListOf<String>())

    suspend fun analyze(pack: PackId): Outcome<ResyncResult> = try {
        val notes = mutableListOf<String>()
        val (lock, platforms) = PakkuSession.withPack(pack.path) {
            val lock = LockFile.readToResult().getOrElse { return@withPack null }
            lock to (lock.getPlatforms().get() ?: emptyList())
        } ?: return Outcome.Failure(CoreError.InvalidPack(pack.path, tr("pakku-lock.json can't be read.", "pakku-lock.json ist nicht lesbar.")))
        val usable = platforms.filter { it.serialName != "curseforge" || hasCurseForgeKey() }
        if (usable.size < platforms.size) notes += tr("Without a CurseForge API key (Settings), only local files are checked against CurseForge.",
            "Ohne CurseForge-API-Key (Einstellungen) werden nur lokale Dateien mit CurseForge abgeglichen.")

        val findings = mutableListOf<ResyncFinding>()
        localNotes.clear()
        findings += localFiles(pack, lock, usable)
        notes += localNotes
        findings += otherPlatforms(lock, usable)
        Outcome.Ok(ResyncResult(findings, notes))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) { dev.visualpakku.core.CoreLog.caught(e)
        Outcome.Failure(CoreError.Network(e.message ?: e.toString()))
    }

    /** Local jars → copied into a scratch game dir, detected there by checksum. */
    private suspend fun localFiles(pack: PackId, lock: LockFile, platforms: List<teksturepako.pakku.api.platforms.Platform>): List<ResyncFinding> {
        val locals = LocalFiles.scan(pack.path).mapNotNull { e -> LocalFiles.pathOf(pack.path, e.id)?.let { e to it } }
        if (locals.isEmpty()) return emptyList()
        val scratch = Files.createTempDirectory("visualpakku-resync")
        try {
            val bySha = HashMap<String, Pair<String, Path>>()
            for ((entry, file) in locals) {
                val folder = file.parent.name // mods, resourcepacks, shaderpacks, datapacks
                val target = scratch.resolve(folder).createDirectories().resolve(file.name)
                Files.copy(file, target)
                bySha[Hashing.sha1(file)] = entry.id to file   // same bytes as the copy, and the original's hash is remembered
            }
            val scratchLock = LockFile().apply {
                setTarget(lock.getProjectProvider().get()?.serialName ?: "modrinth")
                setMcVersions(lock.getMcVersions())
                setLoaders(lock.getLoadersWithVersions().toMap())
            }
            val detected = if (platforms.isEmpty()) emptyList() else PakkuSession.withPack(scratch) {
                detectProjects(onError = {}, lockFile = scratchLock, configFile = null, platforms = platforms, manualOverrides = emptySet())
            }
            val onPlatforms = detected.mapNotNull { project ->
                val sha = project.files.firstNotNullOfOrNull { f -> f.hashes?.get("sha1")?.takeIf { it in bySha } } ?: return@mapNotNull null
                val (localId, file) = bySha.getValue(sha)
                // already in the pack as a platform project? then the local copy is just a duplicate, not a new source
                if (lock.getProject(project) != null) return@mapNotNull null
                val key = "resync:$localId"
                found[key] = project
                ResyncFinding.LocalFileOnPlatform(key, PakkuMapper.preferredName(project), localId, file.name,
                    project.slug.keys.mapNotNull(PakkuMapper::platformOf).toSet())
            }
            // Not found there: maybe the CurseForge app installed it (exact file, matched by sha1).
            val matchedLocal = onPlatforms.map { it.localId }.toSet()
            val appIndex = dev.visualpakku.core.curseforge.CurseForgeAppData.index(curseForgeInstanceDirs())
            val targetIsModrinthOnly = lock.getProjectProvider().get()?.serialName == "modrinth"
            var blockedKept = 0
            val fromApp = bySha.mapNotNull { (sha, value) ->
                val (localId, file) = value
                if (localId in matchedLocal) return@mapNotNull null
                val addon = appIndex[sha.lowercase()] ?: return@mapNotNull null
                val project = dev.visualpakku.core.curseforge.CurseForgeAppData.toProject(addon) ?: return@mapNotNull null
                if (lock.getProject(project) != null) return@mapNotNull null
                // The author blocks other apps: as a CurseForge project it would need a browser download and
                // Pakku would leave it out of server packs. As a local file it keeps working everywhere.
                if (!project.redistributable) { blockedKept++; return@mapNotNull null }
                val key = "resync:$localId"
                found[key] = project
                ResyncFinding.LocalFileOnPlatform(key, addon.name, localId, file.name, setOf(Platform.CURSEFORGE), switchesTarget = targetIsModrinthOnly)
            }
            if (blockedKept > 0) localNotes += trn(blockedKept,
                "1 local file is a CurseForge mod whose author blocks other apps. It stays a local file so instance updates and server packs keep working.",
                "$blockedKept local files are CurseForge mods whose authors block other apps. They stay local files so instance updates and server packs keep working.",
                "1 lokale Datei ist ein CurseForge-Mod, dessen Autor andere Apps sperrt. Sie bleibt lokal, damit Instanz-Updates und Server-Pack weiter funktionieren.",
                "$blockedKept lokale Dateien sind CurseForge-Mods, deren Autoren andere Apps sperren. Sie bleiben lokal, damit Instanz-Updates und Server-Pack weiter funktionieren.")
            // Still unknown: ask the jar what mod it is (mods.toml / fabric.mod.json) and look that up.
            val matched = matchedLocal + fromApp.map { it.localId }
            val byName = byMetadata(lock, platforms, locals.filter { (e, _) -> e.id !in matched })
            return onPlatforms + fromApp + byName
        } finally {
            scratch.toFile().deleteRecursively()
        }
    }

    /**
     * Local jars whose checksum no platform knows: the jar's own metadata names the mod (display name,
     * mod id, a Modrinth/CurseForge link); a project counts only when its slug is one of those and its
     * name matches. Without a CurseForge key, CurseForge is checked through cfwidget, exact file only.
     */
    private suspend fun byMetadata(lock: LockFile, platforms: List<teksturepako.pakku.api.platforms.Platform>,
                                   locals: List<Pair<dev.visualpakku.core.model.ProjectEntry, Path>>): List<ResyncFinding> {
        val out = mutableListOf<ResyncFinding>()
        val packPlatforms = lock.getPlatforms().get().orEmpty()
        for ((entry, file) in locals.take(40)) {
            if (!file.name.endsWith(".jar")) continue
            val meta = dev.visualpakku.core.local.ModMetadata.read(file) ?: continue
            val guesses = dev.visualpakku.core.curseforge.CurseForgeLink.slugCandidates(file).take(3)
            // the slugs named by a search for the jar's display name, where a hit's name is exactly that name
            val searched = searchSlugs(meta, lock, platforms)
            val found = run {
                for (platform in platforms) for (slug in (searched[platform.serialName].orEmpty() + guesses).distinct()) {
                    val project = runCatching {
                        PakkuSession.withPack(Path.of(".")) {
                            platform.requestProjectWithFiles(lock.getMcVersions(), lock.getLoaders(), slug, projectType = teksturepako.pakku.api.projects.ProjectType.MOD).get()
                        }
                    }.getOrNull() ?: continue
                    if (project.files.isEmpty() || !namesMatch(meta, project) || lock.getProject(project) != null) continue
                    return@run project
                }
                // CurseForge without a key: cfwidget knows its files; only this exact file counts
                // (a Modrinth-only pack becomes Modrinth + CurseForge when it's linked, like the CurseForge app's files)
                if (platforms.none { it.serialName == "curseforge" }) {
                    val slug = dev.visualpakku.core.curseforge.CurseForgeLink.findSlug(file, null, dev.visualpakku.core.model.ProjectKind.MOD)
                    if (slug != null) (dev.visualpakku.core.curseforge.CurseForgeLink.projectFor(slug, dev.visualpakku.core.model.ProjectKind.MOD, file.name, Files.readAllBytes(file))
                        as? Outcome.Ok)?.value?.takeIf { lock.getProject(it) == null }?.let { return@run it }
                }
                null
            } ?: continue
            val key = "resync:${entry.id}"
            this.found[key] = found
            val exact = found.files.any { it.fileName == file.name }
            val onCurseForgeOnly = found.slug.keys.all { it == "curseforge" }
            out += ResyncFinding.LocalFileOnPlatform(key, PakkuMapper.preferredName(found), entry.id, file.name,
                found.slug.keys.mapNotNull(PakkuMapper::platformOf).toSet(),
                switchesTarget = onCurseForgeOnly && packPlatforms.none { it.serialName == "curseforge" }, byName = !exact)
        }
        return out
    }

    /** Per platform ("modrinth", "curseforge"): slugs of search hits whose name is exactly the jar's display name. */
    private suspend fun searchSlugs(meta: dev.visualpakku.core.local.ModMetadata, lock: LockFile,
                                    platforms: List<teksturepako.pakku.api.platforms.Platform>): Map<String, List<String>> {
        val name = meta.name ?: return emptyMap()
        val s = search ?: return emptyMap()
        fun norm(x: String) = x.lowercase().replace(Regex("[^a-z0-9]"), "")
        val wanted = platforms.mapNotNull { PakkuMapper.platformOf(it.serialName) }.toSet().ifEmpty { return emptyMap() }
        val q = dev.visualpakku.core.model.SearchQuery(name, dev.visualpakku.core.model.ProjectKind.MOD, lock.getMcVersions().firstOrNull(),
            lock.getLoaders().firstOrNull(), limit = 5)
        val hits = (s.search(q, wanted) as? Outcome.Ok)?.value?.hits.orEmpty().filter { norm(it.name) == norm(name) }
        return wanted.associate { pl -> pl.name.lowercase() to hits.mapNotNull { it.slugs[pl] } }
    }

    /** The platform project is the mod the jar names: its name or slug is the jar's display name or mod id. */
    private fun namesMatch(meta: dev.visualpakku.core.local.ModMetadata, project: Project): Boolean {
        fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")
        val mine = listOfNotNull(meta.name, meta.id).map(::norm).filter { it.length >= 3 }.toSet()
        val theirs = (project.name.values + project.slug.values).map(::norm).toSet()
        return mine.any { it in theirs }
    }

    /** Projects missing one of the pack's platforms: look them up there by slug, keep only matching names. */
    private suspend fun otherPlatforms(lock: LockFile, platforms: List<teksturepako.pakku.api.platforms.Platform>): List<ResyncFinding> {
        if (platforms.size < 2 && lock.getAllProjects().none { !it.redistributable }) return emptyList()
        val targets = (platforms + listOfNotNull(teksturepako.pakku.api.platforms.Modrinth.takeIf { m -> lock.getAllProjects().any { !it.redistributable } && m !in platforms }))
        val out = mutableListOf<ResyncFinding>()
        for (project in lock.getAllProjects()) {
            for (platform in targets) {
                if (platform.serialName in project.slug) continue
                // blocked CurseForge projects are worth a Modrinth source even in single-platform packs
                if (platform !in platforms && project.redistributable) continue
                val slug = project.slug.values.firstOrNull() ?: continue
                val other = runCatching {
                    PakkuSession.withPack(Path.of(".")) {
                        platform.requestProjectWithFiles(lock.getMcVersions(), lock.getLoaders(), slug, projectType = project.type).get()
                    }
                }.getOrNull() ?: continue
                if (!sameProject(project, other) || other.files.isEmpty()) continue
                val key = "resync:${project.pakkuId}:${platform.serialName}"
                found[key] = other
                out += ResyncFinding.AlsoOnPlatform(key, PakkuMapper.preferredName(project), project.pakkuId ?: continue,
                    PakkuMapper.platformOf(platform.serialName) ?: continue, PakkuMapper.preferredName(other))
            }
        }
        return out
    }

    /** Same slug alone isn't enough (different mods can share one); the names have to match too. */
    private fun sameProject(a: Project, b: Project): Boolean {
        fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")
        val an = a.name.values.map(::norm).toSet(); val bn = b.name.values.map(::norm).toSet()
        return an.any { x -> bn.any { y -> x == y || (x.length > 4 && y.length > 4 && (x.contains(y) || y.contains(x))) } }
    }

    /**
     * Links a project of the pack to a project the user names: [input] is a page URL, slug or id on
     * [platform]. [projectId] is a Pakku id or a local file's id. The result is a finding that can be
     * planned like the automatic ones. CurseForge needs the API key.
     */
    suspend fun lookup(pack: PackId, projectId: String, platform: Platform, input: String): Outcome<ResyncFinding> = try {
        val wanted = parseInput(input) ?: return Outcome.Failure(CoreError.Network(tr("Paste a link to the project page, or its ID.", "Füge einen Link zur Projektseite oder ihre ID ein.")))
        val pakkuPlatform = when (platform) {
            Platform.MODRINTH -> teksturepako.pakku.api.platforms.Modrinth
            Platform.CURSEFORGE -> if (hasCurseForgeKey()) teksturepako.pakku.api.platforms.CurseForge
                else return lookupCurseForgeWithoutKey(pack, projectId, input)
            Platform.GITHUB -> return Outcome.Failure(CoreError.Network(tr("GitHub projects can't be linked here.", "GitHub-Projekte lassen sich hier nicht verknüpfen.")))
        }
        val lock = PakkuSession.withPack(pack.path) { LockFile.readToResult().getOrElse { null } }
            ?: return Outcome.Failure(CoreError.InvalidPack(pack.path, tr("pakku-lock.json can't be read.", "pakku-lock.json ist nicht lesbar.")))
        val existing = lock.getAllProjects().firstOrNull { it.pakkuId == projectId }
        val local = if (existing == null) LocalFiles.scan(pack.path).firstOrNull { it.id == projectId } else null
        if (existing == null && local == null) return Outcome.Failure(CoreError.ProjectNotFound(projectId))
        val found = runCatching {
            PakkuSession.withPack(Path.of(".")) {
                pakkuPlatform.requestProjectWithFiles(lock.getMcVersions(), lock.getLoaders(), wanted, projectType = existing?.type).get()
            }
        }.getOrNull()
        if (found == null || found.files.isEmpty()) return Outcome.Failure(CoreError.Network(
            tr("No ${platform.displayName} project \"$wanted\" with a file for this pack's Minecraft version and loader.",
                "Kein ${platform.displayName}-Projekt „$wanted“ mit einer Datei für Minecraft-Version und Loader dieses Packs.")))
        if (existing != null) {
            if (platform.name.lowercase() in existing.slug) return Outcome.Failure(CoreError.Network(tr("It's already linked to ${platform.displayName}.", "Es ist schon mit ${platform.displayName} verknüpft.")))
            val key = "resync:${existing.pakkuId}:${platform.name.lowercase()}"
            this.found[key] = found
            Outcome.Ok(ResyncFinding.AlsoOnPlatform(key, PakkuMapper.preferredName(existing), projectId, platform, PakkuMapper.preferredName(found)))
        } else {
            val key = "resync:$projectId"
            this.found[key] = found
            val switches = platform == Platform.CURSEFORGE && lock.getProjectProvider().get()?.serialName == "modrinth"
            Outcome.Ok(ResyncFinding.LocalFileOnPlatform(key, PakkuMapper.preferredName(found), projectId, local!!.fileName ?: local.name, setOf(platform), switches))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) { dev.visualpakku.core.CoreLog.caught(e)
        Outcome.Failure(CoreError.Network(e.message ?: e.toString()))
    }

    /**
     * CurseForge without an API key: a local file becomes a CurseForge project via its page (see
     * [dev.visualpakku.core.curseforge.CurseForgeLink]); the file proves which version it is.
     */
    private suspend fun lookupCurseForgeWithoutKey(pack: PackId, projectId: String, input: String): Outcome<ResyncFinding> {
        val local = LocalFiles.scan(pack.path).firstOrNull { it.id == projectId }
            ?: return Outcome.Failure(CoreError.Network(tr("Without a CurseForge API key only local files can be linked to CurseForge.",
                "Ohne CurseForge-API-Key lassen sich nur lokale Dateien mit CurseForge verknüpfen.")))
        val path = LocalFiles.pathOf(pack.path, projectId) ?: return Outcome.Failure(CoreError.ProjectNotFound(projectId))
        val project = when (val r = dev.visualpakku.core.curseforge.CurseForgeLink.projectFor(input, local.kind, path.name, Files.readAllBytes(path))) {
            is Outcome.Ok -> r.value
            is Outcome.Failure -> return r
        }
        val lock = PakkuSession.withPack(pack.path) { LockFile.readToResult().getOrElse { null } }
        val key = "resync:$projectId"
        found[key] = project
        val switches = lock?.getProjectProvider()?.get()?.serialName == "modrinth"
        return Outcome.Ok(ResyncFinding.LocalFileOnPlatform(key, PakkuMapper.preferredName(project), projectId, path.name, setOf(Platform.CURSEFORGE), switches))
    }

    /**
     * A file downloaded from curseforge.com (its page and file id recorded by the browser) as a
     * proper CurseForge project, without an API key. Returns the key to plan as a [dev.visualpakku.core.changes.Change.Resync];
     * applying it adds the project (or joins one the pack has from another platform).
     */
    suspend fun prepareCurseForgeDownload(file: Path, slug: String, fileId: Long?, kind: dev.visualpakku.core.model.ProjectKind): Outcome<String> = try {
        val link = "https://www.curseforge.com/minecraft/${dev.visualpakku.core.curseforge.CurseForgeBrowse.classSlug(kind)}/$slug" + (fileId?.let { "/files/$it" } ?: "")
        when (val r = dev.visualpakku.core.curseforge.CurseForgeLink.projectFor(link, kind, file.name, Files.readAllBytes(file))) {
            is Outcome.Ok -> {
                val key = "resync:cf-download:$slug:${fileId ?: file.name}"
                found[key] = r.value
                Outcome.Ok(key)
            }
            is Outcome.Failure -> r
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) { dev.visualpakku.core.CoreLog.caught(e)
        Outcome.Failure(CoreError.Network(e.message ?: e.toString()))
    }

    /** "https://modrinth.com/mod/sodium", "https://www.curseforge.com/minecraft/mc-mods/jei/files" -> the slug; else the input itself. */
    private fun parseInput(input: String): String? {
        val t = input.trim().trimEnd('/')
        if (t.isEmpty()) return null
        if (!t.contains("://") && !t.startsWith("www.") && !t.contains(".com/")) return t
        val path = t.substringAfter("://").substringAfter('/').split('/').filter { it.isNotEmpty() }
        // modrinth.com/<type>/<slug>/…, curseforge.com/minecraft/<class>/<slug>/…
        return when {
            t.contains("modrinth.com") -> path.getOrNull(1)
            t.contains("curseforge.com") -> if (path.firstOrNull() == "minecraft") path.getOrNull(2) else path.getOrNull(1)
            else -> path.lastOrNull()
        }
    }

    /** Applies one finding to [pack] (normally the changeset sandbox). */
    suspend fun apply(pack: PackId, key: String): Outcome<String> = try {
        val project = found[key] ?: return Outcome.Failure(CoreError.Stale(tr("Please link the sources again.", "Bitte die Quellen erneut verknüpfen.")))
        PakkuSession.withPack(pack.path) {
            val lock = LockFile.readToResult().getOrElse { return@withPack Outcome.Failure(CoreError.Pakku(it.rawMessage)) }
            if (key.endsWith(":modrinth") || key.endsWith(":curseforge")) {
                val pakkuId = key.removePrefix("resync:").substringBeforeLast(':')
                val existing = lock.getAllProjects().firstOrNull { it.pakkuId == pakkuId }
                    ?: return@withPack Outcome.Failure(CoreError.Stale(tr("The project is no longer in the pack.", "Das Projekt ist nicht mehr im Pack.")))
                val merged = (existing + project).getOrElse { return@withPack Outcome.Failure(CoreError.Pakku(it.rawMessage)) }
                lock.update(merged)
            } else {
                val localId = key.removePrefix("resync:")
                // A CurseForge project in a Modrinth-only pack: the pack has to target both platforms.
                if ("curseforge" in project.slug && lock.getProjectProvider().get()?.serialName == "modrinth") lock.setTarget("multiplatform")
                // the same project may already be in the pack from another platform: join them, don't drop it
                val same = lock.getAllProjects().firstOrNull { p -> p.slug.values.any { it in project.slug.values } || p.id.values.any { it in project.id.values } }
                if (same != null) {
                    lock.update((same + project).getOrElse { return@withPack Outcome.Failure(CoreError.Pakku(it.rawMessage)) })
                } else {
                    lock.add(project)
                    lock.linkProjectToDependents(project)
                }
                LocalFiles.pathOf(pack.path, localId)?.deleteIfExists()
            }
            lock.write()?.let { return@withPack Outcome.Failure(CoreError.Pakku(it.rawMessage)) }
            Outcome.Ok(tr("linked", "verknüpft"))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) { dev.visualpakku.core.CoreLog.caught(e)
        Outcome.Failure(CoreError.Pakku(e.message ?: e.toString()))
    }
}
