package dev.visualpakku.core.debug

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
            add(id, explain(failure ?: exception ?: tr("It failed to load.", "Sie ließ sich nicht laden."), ::nameOf), Confidence.HIGH, other)
        }
        // NeoForge: "Loading errors encountered:" then "- Name (id) encountered an error while …" and the exception
        Regex("""- .+? \(([\w.\-]+)\) (?:encountered an error|has failed to load correctly|failed to load)[^\n]*\n\s*([^\n]+)""").findAll(text).forEach { m ->
            loading = true
            add(m.groupValues[1], tr("It failed while the game was loading: ${m.groupValues[2].trim().take(200)}", "Sie ist beim Laden des Spiels abgestürzt: ${m.groupValues[2].trim().take(200)}"), Confidence.HIGH)
        }
        // NeoForge in the log: "Mod ID: 'x', Requested by: 'y', Expected range: 'r', Actual version: 'v'"
        Regex("""Mod ID: '([\w.\-]+)', Requested by: '([\w.\-]+)', Expected range: '([^']*)', Actual version: '([^']*)'""").findAll(text).forEach { m ->
            loading = true
            val (need, by, range, actual) = m.destructured
            val reason = if (actual.contains("MISSING", true)) tr("It needs ${nameOf(need)}, which isn't installed.", "Sie braucht ${nameOf(need)}, die nicht installiert ist.")
                else tr("It needs ${nameOf(need)} $range, but $actual is installed.", "Sie braucht ${nameOf(need)} $range, installiert ist aber $actual.")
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
                needs && missing -> tr("It needs ${other?.let(::nameOf) ?: "another mod"}, which isn't installed.", "Sie braucht ${other?.let(::nameOf) ?: "eine andere Mod"}, die nicht installiert ist.")
                needs -> tr("It needs a different version of ${other?.let(::nameOf) ?: "another mod"}.", "Sie braucht eine andere Version von ${other?.let(::nameOf) ?: "einer anderen Mod"}.")
                else -> tr("It doesn't work with ${other?.let(::nameOf) ?: "another mod"}.", "Sie funktioniert nicht mit ${other?.let(::nameOf) ?: "einer anderen Mod"}.")
            }
            add(id, reason, Confidence.HIGH, other)
        }
        // Fabric / Forge crash reports: "Suspected Mod(s):" followed by "\tName (id), Version: …"
        lines.indexOfFirst { it.trim().startsWith("Suspected Mod") }.takeIf { it >= 0 }?.let { i ->
            lines.drop(i + 1).takeWhile { it.isNotBlank() && (it.startsWith("\t") || it.startsWith(" ")) }.forEach { l ->
                Regex("""\(([\w.\-]+)\)""").find(l)?.let { add(it.groupValues[1], tr("The game names it as a likely cause.", "Das Spiel nennt sie als wahrscheinliche Ursache."), Confidence.HIGH) }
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
            add(id, trn(n, "Its code is in the crash (1 line of the stack trace).", "Its code is in the crash ($n lines of the stack trace).",
                "Ihr Code steckt im Absturz (1 Zeile des Stack-Trace).", "Ihr Code steckt im Absturz ($n Zeilen des Stack-Trace)."),
                if (i == 0 && found.isEmpty()) Confidence.MEDIUM else Confidence.LOW)
        }
        // code a mod's mixin put into a game method: "GameRenderer.handler$moc000$watut$onLoadShaders" (it crashed in that mod's code)
        stack.take(4).forEachIndexed { i, l ->
            Regex("""\.(?:handler|redirect|wrapOperation|wrapMethod|modify\w*|localvar|inject\w*)\$\w+\$([a-z][a-z0-9_]*)\$\w+\(""").find(l)?.let { m ->
                val id = m.groupValues[1]
                if (mod(id) != null) add(id, tr("It crashed in code this mod adds to Minecraft (${l.substringBefore('(').substringAfterLast('$')}).",
                    "Es ist in Code abgestürzt, den diese Mod in Minecraft einfügt (${l.substringBefore('(').substringAfterLast('$')})."),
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
            add(id, tr("It changes the game code where it crashed (a mixin).", "Sie verändert den Spielcode an der Absturzstelle (ein Mixin)."), Confidence.LOW)
        }

        // a crash of Java itself (hs_err_pid*.log): no mod named, but where it happened says a lot
        if (text.startsWith("#\n# A fatal error has been detected by the Java Runtime Environment") || text.contains("# Problematic frame:")) {
            val frame = lines.dropWhile { !it.startsWith("# Problematic frame:") }.drop(1).firstOrNull()?.removePrefix("#")?.trim()
            val lib = frame?.let { Regex("""\[([^+\]]+)""").find(it)?.groupValues?.get(1) }
            return Analysis(
                tr("Java itself crashed${lib?.let { " (in $it)" } ?: ""}. This usually comes from the graphics driver or a mod that changes rendering, like Sodium, Iris or Distant Horizons.",
                    "Java selbst ist abgestürzt${lib?.let { " (in $it)" } ?: ""}. Das kommt meist vom Grafiktreiber oder von einer Mod, die das Rendern ändert, wie Sodium, Iris oder Distant Horizons."),
                null, emptyList(), loading = false)
        }
        val description = lines.firstOrNull { it.startsWith("Description:") }?.substringAfter("Description:")?.trim()
        val exception = lines.firstOrNull { l -> Regex("""^[\w.$]+(Exception|Error)(:|$)""").containsMatchIn(l.trim()) }?.trim()
        val summary = when {
            loading -> tr("Mods couldn't load, so the game stopped while starting.", "Mods konnten nicht laden, darum hat das Spiel beim Start abgebrochen.")
            exception != null -> tr("The game crashed: ", "Das Spiel ist abgestürzt: ") +
                (exception.substringBefore(':').substringAfterLast('.') + exception.substring(exception.substringBefore(':').length)).take(160)
            else -> tr("The game crashed.", "Das Spiel ist abgestürzt.")
        }
        return Analysis(summary, description, found.values.sortedBy { it.confidence.ordinal }, loading)
    }

    /** The loader's message in plainer words, where it has a known shape. */
    private fun explain(msg: String, nameOf: (String) -> String): String {
        Regex("""Mod [\w.\-]+ requires ([\w.\-]+) (\S+).*?Currently, \1 is not installed""").find(msg)?.let { m ->
            return tr("It needs ${nameOf(m.groupValues[1])}, which isn't installed.", "Sie braucht ${nameOf(m.groupValues[1])}, die nicht installiert ist.")
        }
        Regex("""Mod [\w.\-]+ requires ([\w.\-]+) (.+?)\s+Currently, \1 is (\S+)""").find(msg)?.let { m ->
            return tr("It needs ${nameOf(m.groupValues[1])} ${m.groupValues[2]}, but ${m.groupValues[3]} is installed.",
                "Sie braucht ${nameOf(m.groupValues[1])} ${m.groupValues[2]}, installiert ist aber ${m.groupValues[3]}.")
        }
        Regex("""Mod [\w.\-]+ is incompatible with ([\w.\-]+) (.+?)\s+Currently, \1 is (\S+)(?:\s+The reason is: (.*))?""").find(msg)?.let { m ->
            val why = m.groupValues[4].trim().takeIf { it.isNotBlank() && !it.startsWith("No reason") }
            return tr("It doesn't work with ${nameOf(m.groupValues[1])} ${m.groupValues[3]}.", "Sie funktioniert nicht mit ${nameOf(m.groupValues[1])} ${m.groupValues[3]}.") +
                (why?.let { " " + tr("The mod says: $it", "Die Mod sagt: $it") } ?: "")
        }
        return msg.take(240)
    }

    private fun trn(n: Int, one: String, many: String, oneDe: String, manyDe: String) = dev.visualpakku.core.i18n.trn(n, one, many, oneDe, manyDe)
}
