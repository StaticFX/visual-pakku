package dev.visualpakku.core.curseforge

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import teksturepako.pakku.api.projects.Project
import teksturepako.pakku.api.projects.ProjectFile
import teksturepako.pakku.api.projects.ProjectType
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.time.Instant

/**
 * What the CurseForge app knows about the files it installed (`minecraftinstance.json` in each
 * instance): project id, slug, name, file id, hashes, download URL, dependencies, whether the
 * author allows other apps. Lets local jars become real CurseForge projects without an API key.
 */
object CurseForgeAppData {
    @Serializable data class Hash(val type: Int = 0, val value: String = "")
    @Serializable data class Dep(val addonId: Long = 0, val type: Int = 0)
    @Serializable data class InstalledFile(
        val id: Long = 0, val projectId: Long = 0, val fileName: String = "", val gameVersion: List<String> = emptyList(),
        val releaseType: Int = 1, val fileDate: String = "", val fileLength: Long = 0, val downloadUrl: String? = null,
        val hashes: List<Hash> = emptyList(), val dependencies: List<Dep> = emptyList(),
    )
    @Serializable data class Addon(
        val addonID: Long = 0, val name: String = "", val webSiteURL: String? = null, val allowModDistribution: Boolean? = null,
        val categoryClassID: Int? = null, val installedFile: InstalledFile? = null,
    )
    @Serializable private data class Instance(val installedAddons: List<Addon> = emptyList())

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val loaders = setOf("forge", "neoforge", "fabric", "quilt")

    /** All files the CurseForge app installed in the instances under [instanceDirs], keyed by sha1. */
    fun index(instanceDirs: List<Path>): Map<String, Addon> = buildMap {
        for (dir in instanceDirs.filter { it.isDirectory() }) {
            val children = runCatching { dir.listDirectoryEntries() }.getOrDefault(emptyList())
            for (inst in children) {
                val file = inst.resolve("minecraftinstance.json").takeIf { it.isRegularFile() } ?: continue
                val parsed = runCatching { json.decodeFromString<Instance>(Files.readString(file).removePrefix("﻿")) }.getOrNull() ?: continue
                for (a in parsed.installedAddons) {
                    val sha1 = a.installedFile?.hashes?.firstOrNull { it.type == 1 }?.value?.lowercase() ?: continue
                    putIfAbsent(sha1, a)
                }
            }
        }
    }

    /** "https://www.curseforge.com/minecraft/mc-mods/ae2-mega-things" -> "ae2-mega-things". */
    fun slugOf(addon: Addon): String? = addon.webSiteURL?.trimEnd('/')?.substringAfterLast('/')?.takeIf { it.isNotBlank() }

    /** The same Pakku project a CurseForge API lookup would produce, built from the app's data. */
    fun toProject(addon: Addon): Project? {
        val f = addon.installedFile ?: return null
        val slug = slugOf(addon) ?: return null
        val type = when (addon.categoryClassID) {
            12 -> ProjectType.RESOURCE_PACK
            6552 -> ProjectType.SHADER
            6945 -> ProjectType.DATA_PACK
            17 -> ProjectType.WORLD
            else -> ProjectType.MOD
        }
        val file = ProjectFile(
            type = "curseforge",
            fileName = f.fileName,
            mcVersions = f.gameVersion.filter { it.firstOrNull()?.isDigit() == true }.toMutableList(),
            loaders = f.gameVersion.map { it.lowercase() }.filter { it in loaders }.toMutableList(),
            releaseType = when (f.releaseType) { 2 -> "beta"; 3 -> "alpha"; else -> "release" },
            url = f.downloadUrl,
            id = f.id.toString(),
            parentId = addon.addonID.toString(),
            hashes = f.hashes.associate { (if (it.type == 1) "sha1" else "md5") to it.value }.toMutableMap(),
            requiredDependencies = f.dependencies.filter { it.type == 3 }.map { it.addonId.toString() }.toMutableSet(),
            size = f.fileLength.toInt(),
            datePublished = runCatching { Instant.parse(f.fileDate) }.getOrDefault(Instant.DISTANT_PAST),
        )
        return Project(
            type = type,
            slug = mutableMapOf("curseforge" to slug),
            name = mutableMapOf("curseforge" to addon.name),
            id = mutableMapOf("curseforge" to addon.addonID.toString()),
            redistributable = addon.allowModDistribution ?: true,
            files = mutableSetOf(file),
        )
    }
}
