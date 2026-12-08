package dev.visualpakku.core.debug

import dev.visualpakku.core.i18n.S

import dev.visualpakku.core.debug.ModSwitches.InstalledMod
import dev.visualpakku.core.i18n.tr

/**
 * Reads a crash report or a game log and says which mods most likely caused the crash, and why.
 * Strong signs come first: the loader naming a mod (NeoForge's "Mod loading issue for", "X encountered
 * an error", Fabric's "requires … which is missing", "Suspected Mods"). Then weaker ones: which mods'
 * code is in the stack trace, and their mixins in it.
 */
object CrashAnalyzer {
    /** How sure the analysis is about one mod. */
    enum class Confidence { HIGH, MEDIUM, LOW }

    data class Suspect(
        /** The mod id as the game knows it. */
        val modId: String,
        /** The jar in the instance, when it's there. */
        val file: String?,
        val name: String,
        /** Why, in a sentence. */
        val reason: String,
        val confidence: Confidence,
        /** The other mod involved (it needs it, or can't run with it), when there is one. */
        val other: Other? = null,
    )

    data class Other(val modId: String, val file: String?, val name: String)

    data class Analysis(
        /** What happened, in a sentence ("Mods couldn't load", the exception). */
        val summary: String,
        /** The loader's own one-line description, when the report has one. */
        val description: String?,
        val suspects: List<Suspect>,
        /** The game stopped while loading mods (nothing ran yet): usually a missing or wrong mod. */
        val loading: Boolean,
        /** The exception line as the report has it, short class name first ("RuntimeException: …"), for showing as code. */
        val exception: String? = null,
    )

    /** Code that isn't a mod: the game, the loaders, Java and the libraries they bring. */
    private val notMods = setOf(
        "minecraft", "neoforge", "forge", "fml_loader", "fml", "fmlcore", "javafmllanguage", "lowcodelanguage", "mclanguage",
        "java", "jdk", "javax", "sun", "cpw", "modlauncher", "bootstraplauncher", "securejarhandler", "mixin", "mixinextras",
        "fabricloader", "fabric-loader", "quilt_loader", "net", "com", "org", "io", "kotlin", "kotlinx", "authlib", "brigadier",
        "datafixerupper", "netty", "guava", "gson", "lwjgl", "oshi", "jopt", "log4j", "slf4j", "commons", "asm", "night_config",
    )

    fun analyze(text: String, mods: List<InstalledMod>): Analysis {
        val byId = HashMap<String, InstalledMod>()
        for (m in mods) for (id in m.ids) byId.putIfAbsent(id, m)
        fun mod(id: String) = byId[id.lowercase()]
        fun nameOf(id: String) = mod(id)?.name ?: id
        val found = LinkedHashMap<String, Suspect>()
        fun add(id: String, reason: String, c: Confidence, other: String? = null) {
            val key = id.lowercase()
            if (key in notMods) return
            val prev = found[key]
            if (prev != null && prev.confidence <= c) return
            found[key] = Suspect(key, mod(key)?.file, nameOf(key), reason, c,
                other?.lowercase()?.let { o -> Other(o, mod(o)?.file, nameOf(o)) })
        }
        val lines = text.lines()
        var loading = false

        // NeoForge / Forge: "-- Mod loading issue for: x --" with a "Failure message" (it may go on for a few lines)
        Regex("""-- Mod loading issue for: ([\w.\-]+) --""").findAll(text).forEach { m ->
            loading = true
            val id = m.groupValues[1]
            val after = text.substring(m.range.last).lines().drop(1).takeWhile { !it.startsWith("-- ") }
            val failure = after.indexOfFirst { it.trim().startsWith("Failure message:") }.takeIf { it >= 0 }?.let { i ->
                (listOf(after[i].substringAfter("Failure message:")) + after.drop(i + 1).takeWhile { l -> l.startsWith("\t\t") })
                    .joinToString(" ") { it.trim() }.trim()
            }
            val exception = after.firstOrNull { it.trim().startsWith("Exception message:") }?.substringAfter("Exception message:")?.trim()
                ?.takeIf { !it.startsWith("<No") }
            val other = failure?.let { f -> Regex("""(?:requires|incompatible with) ([\w.\-]+)""").find(f)?.groupValues?.get(1) }
            add(id, explain(failure ?: exception ?: S.failedLoad, ::nameOf), Confidence.HIGH, other)
        }
        // NeoForge: "Loading errors encountered:" then "- Name (id) encountered an error while …" and the exception
        Regex("""- .+? \(([\w.\-]+)\) (?:encountered an error|has failed to load correctly|failed to load)[^\n]*\n\s*([^\n]+)""").findAll(text).forEach { m ->
            loading = true
            add(m.groupValues[1], S.failedWhile(m.groupValues[2].trim().take(200)), Confidence.HIGH)
        }
        // NeoForge in the log: "Mod ID: 'x', Requested by: 'y', Expected range: 'r', Actual version: 'v'"
        Regex("""Mod ID: '([\w.\-]+)', Requested by: '([\w.\-]+)', Expected range: '([^']*)', Actual version: '([^']*)'""").findAll(text).forEach { m ->
            loading = true
            val (need, by, range, actual) = m.destructured
            val reason = if (actual.contains("MISSING", true)) S.needsWhichIsntInstalled(nameOf(need))
                else S.needsBut(nameOf(need), range, actual)
            add(by, reason, Confidence.HIGH, need)
        }
        // Fabric: "- Mod 'Name' (id) 1.0 requires … of 'Other' (other), which is missing!" / "is incompatible with …"
        Regex("""- Mod '.*?' \(([\w.\-]+)\) \S+ (requires|is incompatible with)([^\n]*)""").findAll(text).forEach { m ->
            loading = true
            val id = m.groupValues[1]
            val other = Regex("""\(([\w.\-]+)\)""").findAll(m.groupValues[3]).lastOrNull()?.groupValues?.get(1)
            val needs = m.groupValues[2] == "requires"
            val missing = m.value.contains("missing")
            val reason = when {
                needs && missing -> S.needsWhichIsnt(other?.let(::nameOf) ?: "another mod", other?.let(::nameOf) ?: "eine andere Mod")
                needs -> S.needsDifferentVersionOther(other?.let(::nameOf) ?: "another mod", other?.let(::nameOf) ?: "einer anderen Mod")
                else -> S.doesntWorkSie(other?.let(::nameOf) ?: "another mod", other?.let(::nameOf) ?: "einer anderen Mod")
            }
            add(id, reason, Confidence.HIGH, other)
        }
        // Fabric / Forge crash reports: "Suspected Mod(s):" followed by "\tName (id), Version: …"
        lines.indexOfFirst { it.trim().startsWith("Suspected Mod") }.takeIf { it >= 0 }?.let { i ->
            lines.drop(i + 1).takeWhile { it.isNotBlank() && (it.startsWith("\t") || it.startsWith(" ")) }.forEach { l ->
                Regex("""\(([\w.\-]+)\)""").find(l)?.let { add(it.groupValues[1], S.gameNames, Confidence.HIGH) }
            }
        }

        // the first stack trace: whose code it went through (NeoForge writes the mod id before the class: "TRANSFORMER/create@6.0/…")
        val stack = lines.dropWhile { !it.trimStart().startsWith("at ") }.takeWhile { it.trimStart().startsWith("at ") || it.trimStart().startsWith("Caused by") || it.trimStart().startsWith("...") }
        val inFrames = LinkedHashMap<String, Int>()
        for (l in stack.take(40)) {
            Regex("""^\s*at (?:TRANSFORMER|MC-BOOTSTRAP|GAME|LAYER PLUGIN|PLUGIN)?/?([\w.\-]+)@""").find(l)?.let { m ->
                val id = m.groupValues[1].lowercase()
                if (id !in notMods && mod(id) != null) inFrames[id] = (inFrames[id] ?: 0) + 1
            }
        }
        inFrames.entries.sortedByDescending { it.value }.take(3).forEachIndexed { i, (id, n) ->
            add(id, S.codeCrash(n),
                if (i == 0 && found.isEmpty()) Confidence.MEDIUM else Confidence.LOW)
        }
        // code a mod's mixin put into a game method: "GameRenderer.handler$moc000$watut$onLoadShaders" (it crashed in that mod's code)
        stack.take(4).forEachIndexed { i, l ->
            Regex("""\.(?:handler|redirect|wrapOperation|wrapMethod|modify\w*|localvar|inject\w*)\$\w+\$([a-z][a-z0-9_]*)\$\w+\(""").find(l)?.let { m ->
                val id = m.groupValues[1]
                if (mod(id) != null) add(id, S.crashedCode(l.substringBefore('(').substringAfterLast('$')),
                    if (i == 0) Confidence.HIGH else Confidence.MEDIUM)
            }
        }
        // mixins in the first few frames: "… from mod sodium"
        val mixins = LinkedHashMap<String, Int>()
        for (l in stack.take(6)) Regex("""from mod ([\w.\-]+)""").findAll(l).forEach { m ->
            val id = m.groupValues[1].lowercase()
            if (mod(id) != null) mixins[id] = (mixins[id] ?: 0) + 1
        }
        mixins.entries.sortedByDescending { it.value }.take(3).forEach { (id, _) ->
            add(id, S.changesGame, Confidence.LOW)
        }

        // a crash of Java itself (hs_err_pid*.log): no mod named, but where it happened says a lot
        if (text.startsWith("#\n# A fatal error has been detected by the Java Runtime Environment") || text.contains("# Problematic frame:")) {
            val frame = lines.dropWhile { !it.startsWith("# Problematic frame:") }.drop(1).firstOrNull()?.removePrefix("#")?.trim()
            val lib = frame?.let { Regex("""\[([^+\]]+)""").find(it)?.groupValues?.get(1) }
            return Analysis(
                S.java(lib?.let { " (in $it)" } ?: ""),
                null, emptyList(), loading = false)
        }
        val description = lines.firstOrNull { it.startsWith("Description:") }?.substringAfter("Description:")?.trim()
        val exception = lines.firstOrNull { l -> Regex("""^[\w.$]+(Exception|Error)(:|$)""").containsMatchIn(l.trim()) }?.trim()
        val summary = when {
            loading -> S.modsCouldntLoad
            exception != null -> S.gameCrashedDasSpiel +
                (exception.substringBefore(':').substringAfterLast('.') + exception.substring(exception.substringBefore(':').length)).take(160)
            else -> S.gameCrashedDas
        }
        val shortException = exception?.let { e -> (e.substringBefore(':').substringAfterLast('.') + e.substring(e.substringBefore(':').length)).take(600) }
        return Analysis(summary, description, found.values.sortedBy { it.confidence.ordinal }, loading, shortException)
    }

    /** The loader's message in plainer words, where it has a known shape. */
    private fun explain(msg: String, nameOf: (String) -> String): String {
        Regex("""Mod [\w.\-]+ requires ([\w.\-]+) (\S+).*?Currently, \1 is not installed""").find(msg)?.let { m ->
            return S.needsWhichIsntInstalled(nameOf(m.groupValues[1]))
        }
        Regex("""Mod [\w.\-]+ requires ([\w.\-]+) (.+?)\s+Currently, \1 is (\S+)""").find(msg)?.let { m ->
            return S.needsBut(nameOf(m.groupValues[1]), m.groupValues[2], m.groupValues[3])
        }
        Regex("""Mod [\w.\-]+ is incompatible with ([\w.\-]+) (.+?)\s+Currently, \1 is (\S+)(?:\s+The reason is: (.*))?""").find(msg)?.let { m ->
            val why = m.groupValues[4].trim().takeIf { it.isNotBlank() && !it.startsWith("No reason") }
            return S.doesntWorkNameOf(nameOf(m.groupValues[1]), m.groupValues[3]) +
                (why?.let { " " + S.modSays(it) } ?: "")
        }
        return msg.take(240)
    }

    private fun trn(n: Int, one: String, many: String, oneDe: String, manyDe: String) = dev.visualpakku.core.i18n.trn(n, one, many, oneDe, manyDe)
}
