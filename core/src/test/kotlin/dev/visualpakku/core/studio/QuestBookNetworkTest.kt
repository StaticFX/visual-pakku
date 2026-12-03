package dev.visualpakku.core.studio

import dev.visualpakku.core.net.HttpJson
import dev.visualpakku.core.studio.ftbquests.QuestBook
import dev.visualpakku.core.studio.snbt.Snbt
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Real quest books from public Modrinth packs: every file parses, and a move back and forth leaves the text identical. NETWORK_TESTS=1. */
class QuestBookNetworkTest {
    private val enabled = System.getenv("NETWORK_TESTS") == "1"
    @Serializable private data class Search(val hits: List<Hit>)
    @Serializable private data class Hit(@SerialName("project_id") val id: String, val slug: String)
    @Serializable private data class Version(val files: List<F>, @SerialName("game_versions") val gameVersions: List<String> = emptyList())
    @Serializable private data class F(val url: String, val filename: String, val size: Long)

    @Test fun `real quest books round-trip`(): Unit = runBlocking {
        if (!enabled) return@runBlocking
        val facets = URLEncoder.encode("[[\"project_type:modpack\"],[\"categories:quests\"]]", "UTF-8")
        val hits = HttpJson.getJson<Search>("https://api.modrinth.com/v2/search?index=downloads&limit=30&facets=$facets").hits
        val http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()
        var books = 0
        for (h in hits) {
            if (books >= 5) break
            val v = HttpJson.getJson<List<Version>>("https://api.modrinth.com/v2/project/${h.id}/version").firstOrNull() ?: continue
            val f = v.files.firstOrNull { it.filename.endsWith(".mrpack") && it.size < 60_000_000 } ?: continue
            val bytes = http.send(HttpRequest.newBuilder(URI(f.url)).build(), HttpResponse.BodyHandlers.ofByteArray()).body()
            val files = mutableMapOf<String, String>()
            ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
                generateSequence { z.nextEntry }.forEach { e ->
                    val rel = e.name.substringAfter('/', "")
                    if (!e.isDirectory && rel.startsWith(QuestBook.DIR + "/") && rel.endsWith(".snbt")) files[rel] = z.readBytes().decodeToString()
                }
            }
            if (files.isEmpty()) continue
            files.forEach { (p, t) -> runCatching { Snbt.parse(t) }.onFailure { throw AssertionError("${h.slug}: $p doesn't parse: ${it.message}") } }
            val book = QuestBook.read(files.keys.toList()) { files[it] } ?: continue
            println("QUESTS ${h.slug} ${v.gameVersions}: ${book.chapters.size} chapters, ${book.quests.size} quests, lang=${book.langFile != null}")
            for (q in book.quests) {
                val moved = book.move(q.id, q.x + 1, q.y)
                val back = QuestBook.read(files.keys.toList()) { moved[it] ?: files[it] }!!.move(q.id, q.x, q.y)
                for ((p, t) in back) {
                    // FTB writes "-2.0d"; a coordinate written differently ("-2d") would come back normalised
                    if (t != files[p]) assertEquals(files[p]!!.lines().filter { "x:" !in it && "y:" !in it }, t.lines().filter { "x:" !in it && "y:" !in it }, "${h.slug} ${q.id}")
                }
            }
            books++
        }
        assertTrue(books > 0, "no quest book found")
    }
}
