package dev.visualpakku.core.share

import java.nio.file.Files
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.io.path.readLines
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Public / private / unknown repositories, and the user's confirmations for private ones. */
class UploadPolicyTest {
    private val arr = SharedFile(".pakku/overrides/mods/examplemod-1.0.jar", "aaa", Sharing.NotShareable("All Rights Reserved"))
    private val other = SharedFile(".pakku/overrides/mods/othermod-2.0.jar", "bbb", Sharing.NotShareable(null))
    private val mit = SharedFile(".pakku/overrides/mods/openmod-1.0.jar", "ccc", Sharing.OpenLicense("MIT"))

    @Test fun `public and unknown block, private asks until confirmed, open files always go`() {
        for (v in Visibility.entries) assertEquals(UploadDecision.ALLOW, UploadPolicy.decide(v, listOf(mit), acknowledged = false))
        assertEquals(UploadDecision.BLOCK, UploadPolicy.decide(Visibility.PUBLIC, listOf(mit, arr), acknowledged = true))
        assertEquals(UploadDecision.BLOCK, UploadPolicy.decide(Visibility.UNKNOWN, listOf(arr), acknowledged = true))
        assertEquals(UploadDecision.ASK, UploadPolicy.decide(Visibility.PRIVATE, listOf(arr), acknowledged = false))
        assertEquals(UploadDecision.ALLOW, UploadPolicy.decide(Visibility.PRIVATE, listOf(arr), acknowledged = true))
    }

    @Test fun `one repository, whichever address`() {
        assertEquals("github.com/owner/pack", UploadPolicy.repoKey("https://github.com/Owner/Pack.git"))
        assertEquals("github.com/owner/pack", UploadPolicy.repoKey("git@github.com:Owner/Pack.git"))
        assertEquals("github.com/owner/pack", UploadPolicy.repoKey("https://token@github.com/owner/pack/"))
    }

    @Test fun `a confirmation covers that repository and those files only, and is recorded`() {
        val file = Files.createTempDirectory("acks").resolve("share-confirmations.jsonl")
        val acks = ShareAcknowledgements(file) { 1234L }
        val repo = "https://github.com/owner/pack.git"
        assertFalse(acks.covers(repo, listOf(arr)))
        acks.record(repo, listOf(arr, mit))
        assertTrue(acks.covers("git@github.com:owner/pack.git", listOf(arr, mit)), "same repo, other address")
        assertFalse(acks.covers(repo, listOf(arr, other)), "a new file asks again")
        assertFalse(acks.covers("https://github.com/owner/other.git", listOf(arr)), "another repo asks again")
        val r = acks.records().single()
        assertEquals(ShareAcknowledgements.Record(1234L, "github.com/owner/pack", listOf(ShareAcknowledgements.FileRef("examplemod-1.0.jar", "aaa"))), r)
        assertEquals(1, file.readLines().size, "one line per confirmation")
    }

    @Test fun `the guard asks, records a private confirmation, and stops on cancel`() = runBlocking {
        val dir = Files.createTempDirectory("guard")
        var vis = Visibility.PRIVATE
        val guard = UploadGuard({ RepoVisibility(vis) }, ShareAcknowledgements(dir.resolve("acks.jsonl")))
        val repo = "https://github.com/owner/pack.git"
        assertNull(guard.review(dir, repo, listOf(mit)), "nothing to ask")

        val first = async { guard.review(dir, repo, listOf(arr)) }
        assertEquals(UploadDecision.ASK, guard.pending.first { it != null }!!.decision)
        guard.answer(UploadGuard.Answer.Confirm)
        assertNull(first.await(), "confirmed: upload goes on")
        assertNull(guard.review(dir, repo, listOf(arr)), "confirmed before: not asked again")

        vis = Visibility.PUBLIC
        val blocked = async { guard.review(dir, repo, listOf(arr)) }
        assertEquals(UploadDecision.BLOCK, guard.pending.first { it != null }!!.decision)
        guard.answer(UploadGuard.Answer.Confirm)   // there's no "upload anyway" for public ones
        assertEquals(UploadGuard.Answer.Cancel, blocked.await())
    }
}
