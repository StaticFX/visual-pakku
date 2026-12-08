package dev.visualpakku.desktop

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Keeps screens on the UI kit (ui/kit/Kit.kt): no screen builds its own heading, tag or Material text
 * button, and colours come from the theme. A screen that needs something the kit doesn't have gets it
 * added to the kit, not a private look-alike. The lists below are the known exceptions, each with why.
 */
class KitGuardTest {
    private val ui = File("src/main/kotlin/dev/visualpakku/desktop/ui")
    private fun files() = ui.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    private fun rel(f: File) = f.relativeTo(ui).path

    /** Files allowed to define their own colours: drawings and brand/art colours, not UI chrome. */
    private val colourFiles = setOf(
        "OnboardingScreen.kt", "OnboardingPages.kt", // first-run illustrations
        "PixelIcons.kt", "LauncherLogos.kt", "RemoteIcon.kt", "AppLogo.kt", // icons and logos in their own colours
        "InstanceList.kt", // launcher brand colours (GDLauncher's blue)
        "Block.kt", "McControls.kt", // the bevel's light and dark edges (translucent white/black)
        "LogHighlight.kt", // syntax colours of the game log, light and dark
        "SettingsScreen.kt", // the cache chart's series palette
        "GitHistory.kt", // the history graph's lane palette
        "KeybindEditor.kt", // the "pack only" blue has no theme token yet
    )

    @Test fun `screens use the kit's links, not Material text buttons`() {
        val hits = files().flatMap { f -> f.readLines().mapIndexedNotNull { i, l -> if (Regex("""(^|[^\w.])TextButton\(""").containsMatchIn(l)) "${rel(f)}:${i + 1}" else null } }
        assertTrue(hits.isEmpty(), "Use TextLink (or BlockButton Secondary) instead of TextButton:\n" + hits.joinToString("\n"))
    }

    @Test fun `screens don't define their own headings or tags`() {
        val lookAlike = Regex("""private fun (\w*(Badge|Pill)|SectionHeader|SectionTitle|GroupHeader|MenuHeader|LauncherGroupHeader)\(""")
        val hits = files().filter { rel(it) != "kit/Kit.kt" }.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, l -> if (lookAlike.containsMatchIn(l)) "${rel(f)}:${i + 1}: ${l.trim()}" else null }
        }
        assertTrue(hits.isEmpty(), "Use SectionLabel / Tag from the kit:\n" + hits.joinToString("\n"))
    }

    @Test fun `texts live in the language files`() {
        // every text the app shows is in core/src/main/i18n/strings.*.properties and used as S.<key>
        val call = Regex("""(^|[^\w.])trn?\(\s*"""")
        val roots = listOf(File("src/main/kotlin"), File("../core/src/main/kotlin"))
        val hits = roots.flatMap { r -> r.walkTopDown().filter { it.isFile && it.extension == "kt" && "/i18n/" !in it.path }.toList() }.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, l -> if (call.containsMatchIn(l)) "${f.path}:${i + 1}" else null }
        }
        assertTrue(hits.isEmpty(), "Put the text into strings.en/de.properties and use S.<key>:\n" + hits.joinToString("\n"))
    }

    @Test fun `colours come from the theme`() {
        val hits = files().filter { it.name !in colourFiles }.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, l -> if ("Color(0x" in l && !l.trimStart().startsWith("//")) "${rel(f)}:${i + 1}" else null }
        }
        assertTrue(hits.isEmpty(), "Use AppTheme.extra / MaterialTheme colours instead of Color(0x…):\n" + hits.joinToString("\n"))
    }
}
