package dev.visualpakku.core.issues

import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class IgnoredIssuesTest {
    private val issue = PackIssue(IssueKind.MISSING_DEPENDENCY, IssueSeverity.ERROR, "CoroUtil is missing", "…", listOf("watut"), emptyList(), subject = "coroutil")

    @Test
    fun `ignore and restore round trip in the pack folder`() = runTest {
        val pack = Files.createTempDirectory("pack")
        assertTrue(IgnoredIssues.read(pack).isEmpty())
        IgnoredIssues.ignore(pack, issue, now = 1)
        IgnoredIssues.ignore(pack, issue, now = 2) // twice: still one entry
        val list = IgnoredIssues.read(pack)
        assertEquals(listOf(issue.key), list.map { it.key })
        assertEquals("CoroUtil is missing", list.single().title)
        assertTrue(IgnoredIssues.file(pack).exists())
        IgnoredIssues.restore(pack, issue.key)
        assertTrue(IgnoredIssues.read(pack).isEmpty())
        assertTrue(!IgnoredIssues.file(pack).exists(), "no empty file left behind")
    }
}
