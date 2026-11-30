package dev.visualpakku.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.meta.ModrinthPage
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import org.jetbrains.skia.Image as SkiaImage

/** A Modrinth project's page inside the app: what it is, numbers, links, pictures and its text. */
@Composable
fun ModrinthPageModal(
    slugOrId: String, fallbackName: String, preloaded: ModrinthPage? = null,
    /** E.g. "Add" when opened from the search; shown next to the title. */
    action: (@Composable () -> Unit)? = null,
    onClose: () -> Unit,
) {
    val extra = AppTheme.extra
    val openUrl = LocalOpenUrl.current
    val page by produceState<Outcome<ModrinthPage>?>(preloaded?.let { Outcome.Ok(it) }, slugOrId) { if (preloaded == null) value = ModrinthPage.load(slugOrId) }
    Modal(onClose, width = 900.dp) {
        when (val p = page) {
            null -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(fallbackName, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconAction(Icons.X, tr("Close", "Schließen"), onClick = onClose)
                }
                LoadingState(tr("Loading the page from Modrinth …", "Lade die Seite von Modrinth …"), Modifier.fillMaxWidth().height(480.dp))
            }
            is Outcome.Failure -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(fallbackName, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconAction(Icons.X, tr("Close", "Schließen"), onClick = onClose)
                }
                WarningText(tr("Couldn't load the page: ", "Seite konnte nicht geladen werden: ") + p.error.message)
            }
            is Outcome.Ok -> PageContent(p.value, openUrl, action, onClose)
        }
    }
}

@Composable
private fun PageContent(page: ModrinthPage, openUrl: (String) -> Unit, action: (@Composable () -> Unit)?, onClose: () -> Unit) {
    val extra = AppTheme.extra
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        ProjectIcon(page.iconUrl, page.title, 72.dp, 14.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(page.title, style = MaterialTheme.typography.headlineSmall)
            Text(page.description, color = extra.muted)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Fact(Icons.Download, compact(page.downloads) + tr(" downloads", " Downloads"))
                Fact(Icons.Sparkles, compact(page.followers) + tr(" followers", " Follower"))
                page.updated?.take(10)?.let { Fact(Icons.Clock, tr("updated $it", "aktualisiert $it")) }
                page.license?.id?.takeIf { it.isNotBlank() }?.let { Fact(Icons.FileDiff, it) }
            }
        }
        action?.let { it() }
        IconAction(Icons.X, tr("Close", "Schließen"), onClick = onClose)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        page.categories.forEach { Pill(it, extra.muted) }
        Spacer(Modifier.weight(1f))
        page.sourceUrl?.let { u -> BlockButton(variant = BlockVariant.Secondary, onClick = { openUrl(u) }) { Text(tr("Source", "Quellcode")) } }
        page.issuesUrl?.let { u -> BlockButton(variant = BlockVariant.Secondary, onClick = { openUrl(u) }) { Text(tr("Issues", "Fehler melden")) } }
        page.wikiUrl?.let { u -> BlockButton(variant = BlockVariant.Secondary, onClick = { openUrl(u) }) { Text("Wiki") } }
        // with an action (e.g. Add) that one is the main button
        BlockButton(variant = if (action != null) BlockVariant.Secondary else BlockVariant.Primary, onClick = { openUrl(page.pageUrl) }) {
            IconLabel(Icons.ExternalLink, tr("Open on Modrinth", "Auf Modrinth öffnen"))
        }
    }
    Column(
        Modifier.fillMaxWidth().heightIn(max = 560.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (page.gallery.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            page.gallery.sortedByDescending { it.featured }.take(8).forEach { img ->
                RemoteImage(img.url, Modifier.height(150.dp).widthIn(max = 280.dp).clip(MaterialTheme.shapes.medium))
            }
        }
        Markdown(page.body)
    }
}

@Composable
private fun Fact(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        AppIcon(icon, AppTheme.extra.muted, 13.dp)
        Text(text, style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
    }
}

private fun compact(n: Long): String = when {
    n >= 1_000_000 -> "%.1fM".format(n / 1_000_000.0)
    n >= 1_000 -> "%.1fk".format(n / 1_000.0)
    else -> "$n"
}

private val images: MutableMap<String, ImageBitmap?> = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, ImageBitmap?>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap?>?) = size > 60
})

/** A picture from the web (cached); nothing while loading or when it can't be loaded. */
@Composable
fun RemoteImage(url: String, modifier: Modifier = Modifier) {
    val metadata = LocalMetadata.current
    val bitmap by produceState(images[url], url, metadata) {
        if (metadata == null || images.containsKey(url)) return@produceState
        val bytes = metadata.icon(url)
        val img = bytes?.let { runCatching { SkiaImage.makeFromEncoded(it).toComposeImageBitmap() }.getOrNull() }
        images[url] = img
        value = img
    }
    bitmap?.let { Image(it, null, modifier, contentScale = ContentScale.Fit) }
}

/**
 * Just enough Markdown for mod pages: headings, paragraphs, lists, quotes, code blocks, images,
 * links (as text), bold and italics. HTML tags are dropped.
 */
@Composable
fun Markdown(source: String) {
    val extra = AppTheme.extra
    val text = source.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
    var inCode = false
    val code = StringBuilder()
    val paragraph = StringBuilder()
    @Composable fun flush() {
        if (paragraph.isNotBlank()) { InlineText(paragraph.toString().trim()); paragraph.clear() }
    }
    for (raw in text.lines()) {
        val line = raw.trimEnd()
        if (line.trimStart().startsWith("```")) {
            if (inCode) {
                Text(code.toString().trimEnd(), Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(extra.card).padding(10.dp),
                    fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                code.clear()
            } else flush()
            inCode = !inCode
            continue
        }
        if (inCode) { code.appendLine(line); continue }
        val t = line.trim()
        val image = Regex("!\\[[^]]*]\\(([^)\\s]+)[^)]*\\)").find(t) ?: Regex("<img[^>]*src=\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(t)
        when {
            t.isEmpty() -> flush()
            image != null && t.replace(image.value, "").replace(Regex("<[^>]+>"), "").isBlank() -> {
                flush()
                RemoteImage(image.groupValues[1], Modifier.heightIn(max = 360.dp).fillMaxWidth())
            }
            t.startsWith("#") -> {
                flush()
                val level = t.takeWhile { it == '#' }.length
                Text(clean(t.drop(level).trim()), style = if (level <= 2) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 6.dp))
            }
            t.startsWith("- ") || t.startsWith("* ") || Regex("^\\d+[.)] ").containsMatchIn(t) -> {
                flush()
                Row(Modifier.padding(start = 6.dp)) {
                    Text("•", color = extra.muted, modifier = Modifier.width(16.dp))
                    InlineText(t.replaceFirst(Regex("^([-*]|\\d+[.)]) "), ""))
                }
            }
            t.startsWith(">") -> { flush(); Text(clean(t.trimStart('>', ' ')), color = extra.muted, modifier = Modifier.padding(start = 12.dp)) }
            t.matches(Regex("^(-{3,}|\\*{3,}|_{3,})$")) -> { flush(); androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outline) }
            else -> { if (paragraph.isNotEmpty()) paragraph.append(' '); paragraph.append(t) }
        }
    }
    flush()
}

/** Removes Markdown/HTML syntax that isn't styled: links keep their text, images and tags go. */
private fun clean(s: String) = s
    .replace(Regex("!\\[[^]]*]\\([^)]*\\)"), "")
    .replace(Regex("\\[([^]]*)]\\([^)]*\\)"), "$1")
    .replace(Regex("<[^>]+>"), "")
    .replace("&nbsp;", " ").replace("&amp;", "&")

/** A paragraph with **bold**, *italic* and `code`. */
@Composable
private fun InlineText(raw: String) {
    val s = clean(raw)
    val annotated = buildAnnotatedString {
        var i = 0
        val pattern = Regex("\\*\\*([^*]+)\\*\\*|__([^_]+)__|\\*([^*]+)\\*|`([^`]+)`")
        for (m in pattern.findAll(s)) {
            append(s.substring(i, m.range.first))
            when {
                m.groupValues[1].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(m.groupValues[1]) }
                m.groupValues[2].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(m.groupValues[2]) }
                m.groupValues[3].isNotEmpty() -> withStyle(SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)) { append(m.groupValues[3]) }
                else -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(m.groupValues[4]) }
            }
            i = m.range.last + 1
        }
        append(s.substring(i))
    }
    Text(annotated, style = MaterialTheme.typography.bodyMedium)
}

/** CurseForge pages open in the browser; ask first, since that leaves the app. */
@Composable
fun CurseForgeOpenConfirm(name: String, url: String, onClose: () -> Unit) {
    val openUrl = LocalOpenUrl.current
    Modal(onClose, width = 460.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PixelIcon(PixelIcons.CurseForge, 20.dp, color = AppTheme.extra.curseForge)
            Text(tr("Open on curseforge.com?", "Auf curseforge.com öffnen?"), style = MaterialTheme.typography.titleLarge)
        }
        Text(tr("$name is a CurseForge project. Its page opens in your browser.", "$name ist ein CurseForge-Projekt. Seine Seite öffnet sich in deinem Browser."),
            color = AppTheme.extra.muted)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            BlockButton(variant = BlockVariant.Secondary, onClick = onClose) { Text(tr("Cancel", "Abbrechen")) }
            BlockButton(onClick = { openUrl(url); onClose() }) { IconLabel(Icons.ExternalLink, tr("Open in browser", "Im Browser öffnen")) }
        }
    }
}
