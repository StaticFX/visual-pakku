package dev.visualpakku.desktop.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight

/** The colours of a highlighted log line; dark and light sets. */
data class LogColors(
    val text: Color, val dim: Color, val muted: Color,
    val error: Color, val warn: Color, val info: Color,
    val mod: Color, val logger: Color, val string: Color, val link: Color, val heading: Color,
) {
    companion object {
        fun of(dark: Boolean, text: Color, error: Color, warn: Color, accent: Color) = if (dark) LogColors(
            text = text.copy(alpha = 0.88f), dim = text.copy(alpha = 0.38f), muted = text.copy(alpha = 0.58f),
            error = error, warn = warn, info = Color(0xFF6FB6E8),
            mod = accent, logger = Color(0xFFB59BE8), string = Color(0xFFD7BA7D), link = Color(0xFF7FB8E6), heading = accent,
        ) else LogColors(
            text = text.copy(alpha = 0.9f), dim = text.copy(alpha = 0.42f), muted = text.copy(alpha = 0.6f),
            error = error, warn = Color(0xFF9A6400), info = Color(0xFF1F6FAE),
            mod = Color(0xFF2E7D32), logger = Color(0xFF6A4BB0), string = Color(0xFF8A5A00), link = Color(0xFF1F6FAE), heading = Color(0xFF2E7D32),
        )
    }
}

/**
 * Colours one line of a Minecraft log or crash report: time, thread and level, the logger, stack frames
 * (with the mod each frame belongs to), exceptions, quoted text, and the crash report's headings.
 */
object LogHighlight {
    private class Span(val start: Int, val end: Int, val style: SpanStyle)

    private val level = Regex("""^(\[[^\]]*])\s?(\[)([^\]/]*)/(ERROR|FATAL|WARN|INFO|DEBUG|TRACE)(])(?:\s?(\[[^\]]*]))?""")
    private val frame = Regex("""^(\s*)(at )(?:((?:TRANSFORMER|MC-BOOTSTRAP|GAME|LAYER PLUGIN|PLUGIN|SERVICE)/)?([\w.\-]+)@([\w.\-+]+)/)?(?:([\w.\-]+)/)?((?:[\w$]+\.)*)([\w$<>]+)\.([\w$<>\-]+)(\(([^)]*)\))?""")
    private val exception = Regex("""\b(?:[a-z][\w$]*\.)+[A-Z][\w$]*(?:Exception|Error|Throwable)\b|\b[A-Z][\w$]*(?:Exception|Error)\b""")
    private val causedBy = Regex("""^\s*(Caused by:|Suppressed:)""")
    private val heading = Regex("""^(-- .+ --|---- .+ ----)\s*$""")
    private val key = Regex("""^\s*([A-Z][\w ()\-/]{1,40}):(?=\s|$)""")
    private val quoted = Regex("""'[^'\n]{1,200}'|"[^"\n]{1,200}"""")
    private val fromMod = Regex("""from mod ([\w.\-]+)""")
    private val notMods = setOf("minecraft", "neoforge", "forge", "fml_loader", "fmlcore", "javafmllanguage", "java.base", "cpw.mods.modlauncher",
        "cpw.mods.bootstraplauncher", "cpw.mods.securejarhandler", "fabricloader", "mixin", "jdk.internal")
    private val tail = Regex("""\s(~?\[[^\]]*])(\s\{[^}]*})?\s*$""")

    fun line(text: String, c: LogColors): AnnotatedString {
        val spans = mutableListOf<Span>()
        fun add(start: Int, end: Int, style: SpanStyle) {
            if (start < end && spans.none { it.start < end && start < it.end }) spans += Span(start, end, style)
        }
        fun group(m: MatchResult, i: Int, style: SpanStyle) { m.groups[i]?.range?.let { add(it.first, it.last + 1, style) } }

        heading.find(text)?.let { add(0, text.length, SpanStyle(c.heading, fontWeight = FontWeight.Bold)) }
        level.find(text)?.let { m ->
            group(m, 1, SpanStyle(c.dim))
            group(m, 2, SpanStyle(c.dim))
            group(m, 3, SpanStyle(c.muted))
            val lv = m.groupValues[4]
            group(m, 4, SpanStyle(when (lv) { "ERROR", "FATAL" -> c.error; "WARN" -> c.warn; "INFO" -> c.info; else -> c.muted }, fontWeight = FontWeight.Bold))
            group(m, 5, SpanStyle(c.dim))
            group(m, 6, SpanStyle(c.logger))
        }
        frame.find(text)?.let { m ->
            group(m, 2, SpanStyle(c.dim))
            group(m, 3, SpanStyle(c.dim))
            // the mod this code belongs to, as NeoForge writes it ("create@6.0.6/"); the game and loader stay quiet
            group(m, 4, if (m.groupValues[4] in notMods) SpanStyle(c.muted) else SpanStyle(c.mod, fontWeight = FontWeight.Bold))
            group(m, 5, SpanStyle(c.dim))
            group(m, 6, SpanStyle(c.dim))
            group(m, 7, SpanStyle(c.muted))
            group(m, 8, SpanStyle(c.text, fontWeight = FontWeight.SemiBold))
            group(m, 9, SpanStyle(c.text))
            group(m, 11, SpanStyle(c.link))
            // what's after the call: the jar and the transformers, dim around the mod names in it
            tail.find(text)?.let { t ->
                var from = t.range.first
                for (sp in spans.filter { it.start >= t.range.first }.sortedBy { it.start }) { add(from, sp.start, SpanStyle(c.dim)); from = sp.end }
                add(from, text.length, SpanStyle(c.dim))
            }
        }
        causedBy.find(text)?.let { m -> group(m, 1, SpanStyle(c.error, fontWeight = FontWeight.Bold)) }
        key.find(text)?.let { m -> if (level.find(text) == null) group(m, 1, SpanStyle(c.muted, fontWeight = FontWeight.SemiBold)) }
        exception.findAll(text).forEach { m -> add(m.range.first, m.range.last + 1, SpanStyle(c.error, fontWeight = FontWeight.SemiBold)) }

        return buildAnnotatedString {
            append(text)
            addStyle(SpanStyle(c.text), 0, text.length)
            spans.forEach { addStyle(it.style, it.start, it.end) }
        }
    }
}
