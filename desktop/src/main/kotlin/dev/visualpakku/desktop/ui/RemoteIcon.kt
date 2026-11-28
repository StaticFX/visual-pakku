package dev.visualpakku.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.MetadataService
import org.jetbrains.skia.Image as SkiaImage
import java.util.Collections

/** Provides icon bytes; null in previews/tests, where initials are shown instead. */
val LocalMetadata = staticCompositionLocalOf<MetadataService?> { null }

/** Opens a URL in the system browser (provided by the app; no-op in previews and tests). */
val LocalOpenUrl = staticCompositionLocalOf<(String) -> Unit> { {} }

private val decoded: MutableMap<String, ImageBitmap?> = Collections.synchronizedMap(object : LinkedHashMap<String, ImageBitmap?>(256, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap?>?) = size > 400
})

/** Project icon from [url], falling back to initials while loading or on failure. */
@Composable
fun ProjectIcon(url: String?, name: String, size: Dp = 44.dp, corner: Dp = 12.dp) {
    val metadata = LocalMetadata.current
    val bitmap by produceState(initialValue = url?.let { decoded[it] }, url, metadata) {
        if (url == null || metadata == null || decoded.containsKey(url)) return@produceState
        val bytes = metadata.icon(url)
        // Animated GIFs decode to their first frame, which is fine for an icon.
        val image = bytes?.let { runCatching { SkiaImage.makeFromEncoded(it).toComposeImageBitmap() }.getOrNull() }
        decoded[url] = image
        value = image
    }
    val b = bitmap
    if (b != null) {
        Image(b, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(RoundedCornerShape(corner)))
    } else {
        InitialsAvatar(name, size, corner)
    }
}

/** Picture from a local file (e.g. a launcher's instance icon), initials while loading or if unreadable. */
@Composable
fun LocalImageIcon(path: java.nio.file.Path?, name: String, size: Dp = 36.dp, corner: Dp = 8.dp, cacheKey: String? = null) {
    val key = cacheKey ?: path?.toString()
    val bitmap by produceState(initialValue = key?.let { decoded[it] }, key) {
        if (path == null || decoded.containsKey(key)) return@produceState
        val image = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { SkiaImage.makeFromEncoded(java.nio.file.Files.readAllBytes(path)).toComposeImageBitmap() }.getOrNull()
        }
        decoded[key!!] = image
        value = image
    }
    val b = bitmap
    if (b != null) Image(b, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size).clip(RoundedCornerShape(corner)))
    else InitialsAvatar(name, size, corner)
}

/** Bumped whenever a pack icon changes, so every [PackAvatar] reloads. */
object PackIcons {
    var version by androidx.compose.runtime.mutableStateOf(0)
    fun changed() { version++ }
}

/** The pack's own picture (`.visualpakku/icon.png` in the pack), or its initials. */
@Composable
fun PackAvatar(packDir: java.nio.file.Path, name: String, size: Dp = 40.dp, corner: Dp = 10.dp) {
    val v = PackIcons.version
    val icon = androidx.compose.runtime.remember(packDir, v) { dev.visualpakku.core.library.PackIcon.of(packDir) }
    if (icon != null) LocalImageIcon(icon, name, size, corner, cacheKey = "$icon#$v") else InitialsAvatar(name, size, corner)
}
