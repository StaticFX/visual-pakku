package dev.visualpakku.core.debug

/**
 * A Minecraft log (or crash report) as entries instead of loose lines: one message with its level, and
 * the lines that belong to it (an exception, its stack trace). Stack frames are taken apart so a viewer
 * can show what matters (the mod, the class and method) and keep the rest (the jar, the transformers,
 * every mixin that touched the class) out of the way.
 */
object LogEntries {
    data class Entry(
        /** Position in the file (for keys and for following the end). */
        val index: Int,
        /** "14:05:22" (seconds, no date), or null for lines without a header (crash reports). */
        val time: String?,
        val thread: String?,
        val level: GameLogs.Level,
        /** The logger's short name ("ModLoader"), when the line names one. */
        val logger: String?,
        val message: String,
        /** The lines after it that belong to it: an exception, "Caused by", stack frames. */
        val rest: List<String>,
        /** The header line as written, for Raw view and copying. */
        val raw: String,
    ) {
        val allText: String get() = (listOf(raw) + rest).joinToString("\n")
    }

    /** One stack frame, taken apart. */
    data class Frame(
        /** The mod (or game part) the code belongs to, as NeoForge writes it ("create"); null when the line doesn't say. */
        val module: String?,
        val packageName: String,
        val className: String,
        val method: String,
        /** "BeltBlock.java:118", or null. */
        val location: String?,
        /** The mods whose mixins changed this class ("from mod iris"), in order, without repeats. */
        val mixinMods: List<String>,
    )

    private val header = Regex("""^\[([^\]]*)]\s?\[([^\]/]*)/(ERROR|FATAL|WARN|INFO|DEBUG|TRACE)](?:\s?\[([^\]]*)])?:\s?(.*)$""")
    private val frame = Regex("""^\s*at (?:(?:TRANSFORMER|MC-BOOTSTRAP|GAME|LAYER PLUGIN|PLUGIN|SERVICE)/)?(?:([\w.\-]+)@[\w.\-+]+/)?(?:[\w.\-]+/)?((?:[\w$]+\.)*)([\w$<>]+)\.([\w$<>\-]+)(?:\(([^)]*)\))?""")
    private val fromMod = Regex("""from mod ([\w.\-]+)""")
    private val exception = Regex("""^\s*(?:Caused by: |Suppressed: )?((?:[a-z][\w$]*\.)+[A-Z][\w$]*(?:Exception|Error|Throwable)[\w$]*)(?::\s?(.*))?$""")

    /** The game and the loaders: their frames are background, not a lead. */
    val gameModules = setOf("minecraft", "neoforge", "forge", "fml_loader", "fmlcore", "javafmllanguage", "java.base", "java.desktop",
        "cpw.mods.modlauncher", "cpw.mods.bootstraplauncher", "cpw.mods.securejarhandler", "fabricloader", "mixin", "jdk.internal", "org.lwjgl")

    fun group(lines: List<String>): List<Entry> {
        val logStyle = lines.take(400).count { header.containsMatchIn(it) } >= 2
        val out = mutableListOf<Entry>()
        var current: Entry? = null
        val rest = mutableListOf<String>()
        fun flush() { current?.let { out += it.copy(rest = rest.toList()) }; rest.clear() }
        lines.forEachIndexed { i, line ->
            val h = header.find(line)
            val starts = if (logStyle) h != null else line.isNotBlank() && !line.startsWith("\t") && !line.startsWith(" ") &&
                !line.startsWith("Caused by") && !line.startsWith("Suppressed") && current?.let { isException(it.message) && line.startsWith("...") } != true
            if (starts || current == null) {
                flush()
                current = if (h != null) {
                    val (time, thread, lv, logger, msg) = h.destructured
                    Entry(i, shortTime(time), thread, levelOf(lv), logger.substringBefore('/').substringAfterLast('.').ifBlank { null }, msg, emptyList(), line)
                } else Entry(i, null, null, GameLogs.Level.INFO, null, line, emptyList(), line)
            } else if (!(logStyle && line.isBlank())) rest += line
        }
        flush()
        // an exception right under an ERROR/WARN line belongs to it; in a crash report, errors stand out by themselves
        return out.map { e -> if (e.level == GameLogs.Level.INFO && e.time == null && isException(e.message)) e.copy(level = GameLogs.Level.ERROR) else e }
    }

    fun isException(line: String) = exception.matches(line.trim())

    /** "java.lang.IllegalStateException: boom" → ("IllegalStateException", "java.lang.", "boom"), or null. */
    fun exceptionParts(line: String): Triple<String, String, String?>? {
        val m = exception.find(line) ?: return null
        val full = m.groupValues[1]
        return Triple(full.substringAfterLast('.'), full.substringBeforeLast('.') + ".", m.groups[2]?.value)
    }

    fun frame(line: String): Frame? {
        val m = frame.find(line) ?: return null
        val (module, pkg, cls, method, loc) = m.destructured
        val mixins = fromMod.findAll(line).map { it.groupValues[1] }.distinct().toList()
        return Frame(module.ifBlank { null }, pkg, cls, method, loc.ifBlank { null }?.takeIf { it != "Unknown Source" }, mixins)
    }

    /**
     * The lines of [rest] worth showing while collapsed: the exceptions and "Caused by", and under each the
     * first frames from mods (the game's own frames left out). Indices into [rest].
     */
    fun highlights(rest: List<String>, perBlock: Int = 3): List<Int> {
        val keep = mutableListOf<Int>()
        var modFrames = 0
        var firstFrames = 0
        rest.forEachIndexed { i, l ->
            when {
                isException(l) -> { keep += i; modFrames = 0; firstFrames = 0 }
                else -> frame(l)?.let { f ->
                    firstFrames++
                    val mod = f.module != null && f.module !in gameModules
                    // the very first frame says where it broke, mod or not; then the mods' frames
                    if ((firstFrames == 1) || (mod && modFrames < perBlock)) { keep += i; if (mod) modFrames++ }
                }
            }
        }
        return keep.distinct()
    }

    /** "05Dec2026 14:05:25.958" → "14:05:25"; "14:05:20" stays. */
    private fun shortTime(t: String): String = Regex("""(\d{1,2}:\d{2}:\d{2})""").find(t)?.value ?: t

    private fun levelOf(l: String) = when (l) { "ERROR", "FATAL" -> GameLogs.Level.ERROR; "WARN" -> GameLogs.Level.WARN; else -> GameLogs.Level.INFO }
}
