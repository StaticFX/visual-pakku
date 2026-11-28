package dev.visualpakku.desktop

import dev.visualpakku.desktop.ui.plainChangelog
import kotlin.test.Test
import kotlin.test.assertEquals

class ChangelogTest {
    @Test
    fun `markdown becomes plain text`() {
        val md = "## Fixes\n- Fixed **crash** with [Iris](https://modrinth.com/mod/iris)\n* `config` option\n\n\n\n<br>Done"
        assertEquals("Fixes\n• Fixed crash with Iris\n• config option\n\nDone", plainChangelog(md))
    }
}
