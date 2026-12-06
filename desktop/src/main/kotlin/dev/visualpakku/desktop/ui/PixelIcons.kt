package dev.visualpakku.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.BitmapPainter
import dev.visualpakku.core.instances.LauncherKind
import dev.visualpakku.core.model.Platform
import kotlin.math.floor
import kotlin.math.max

/**
 * Minecraft-style pixel art drawn from a character grid, rendered monochrome.
 * Includes small 16x16 renditions of the GitHub, CurseForge and Modrinth logos (used to point to those services). Original artwork: generic symbols
 * (a git branch, an anvil), deliberately not the GitHub or CurseForge logos.
 */
/** Grid of characters: '.' empty, 'K' outline (not drawn), anything else is the shape. */
class PixelArt(val rows: List<String>) {
    init { require(rows.all { it.length == rows.first().length }) { "ragged pixel grid" } }

    /** The cells that are drawn (inclusive), for centring the mark itself rather than its grid. */
    val bounds: Bounds by lazy {
        val cells = rows.flatMapIndexed { y, r -> r.mapIndexedNotNull { x, c -> if (c != '.' && c != 'K') x to y else null } }
        if (cells.isEmpty()) Bounds(0, 0, rows.first().length - 1, rows.size - 1)
        else Bounds(cells.minOf { it.first }, cells.minOf { it.second }, cells.maxOf { it.first }, cells.maxOf { it.second })
    }

    data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int)
}

/** Draws [art] in a single [color]; outline pixels ('K') are left out, so only the shape remains. */
/**
 * Draws [art] in a single [color]; outline pixels ('K') are left out, so only the shape remains.
 * Each grid cell gets a whole number of device pixels (centered), so small icons stay crisp.
 */
@Composable
fun PixelIcon(art: PixelArt, size: Dp, modifier: Modifier = Modifier, color: Color = LocalContentColor.current) {
    Canvas(modifier.size(size)) {
        val w = art.rows.first().length
        val px = max(1f, floor(this.size.width / w))
        // centre what's drawn, not the grid: marks that sit high or left in their grid line up with the others
        val b = art.bounds
        val ox = floor((this.size.width - px * (b.right - b.left + 1)) / 2) - b.left * px
        val oy = floor((this.size.height - px * (b.bottom - b.top + 1)) / 2) - b.top * px
        art.rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, c ->
                if (c != '.' && c != 'K') drawRect(color, Offset(ox + x * px, oy + y * px), Size(px, px))
            }
        }
    }
}

object PixelIcons {
    /** GitHub mark (Octocat), 16x16 monochrome. */
    val GitHub = PixelArt(
        listOf(
            ".....XXXXXX.....",
            "...XXXXXXXXXX...",
            "..XXX.XXXX.XXX..",
            ".XXX..XXXX..XXX.",
            ".XXX........XXX.",
            "XXXX........XXXX",
            "XXX..........XXX",
            "XXX..........XXX",
            "XXX..........XXX",
            "XXXX........XXXX",
            ".XXXX......XXXX.",
            ".XX.XXX....XXXX.",
            "..XX.......XXX..",
            "...XXX.....XX...",
            ".....X.....X....",
            "................",
        ),
    )

    /** CurseForge anvil, 16x16 monochrome. */
    val CurseForge = PixelArt(
        listOf(
            "................",
            "................",
            "................",
            "XXXXXXXXXXXXXXXX",
            ".XXXXXXXXXXXXXXX",
            "...XXXXXXXXXXXXX",
            ".....XXXXXXXXXX.",
            ".......XXXXXXX..",
            "........XXXXX...",
            "........XXXXX...",
            ".......XXXXXXX..",
            "......XXXXXXXXX.",
            ".....XXXXXXXXXXX",
            "................",
            "................",
            "................",
        ),
    )

    /** Modrinth logo, 16x16 monochrome. */
    val Modrinth = PixelArt(
        listOf(
            "......XXX.......",
            "....XXXXX.......",
            "..XXXX..........",
            "..XX.........X..",
            ".XX...XXXX...XX.",
            ".XX..XX..XX..XX.",
            "XX..XX....XX..XX",
            "XX..X...X.....XX",
            "XX..X...XX....XX",
            "XX..XX..XXX...XX",
            ".XX..XX..XXX.XX.",
            ".XX...XXX.XXXXX.",
            "..XX.......XXX..",
            "..XXXX....XXXX..",
            "....XXXXXXXX....",
            "......XXXX......",
        ),
    )

    /** GDLauncher: the monkey head in a hexagon, 16x16 monochrome. */
    val GDLauncher = PixelArt(
        listOf(
            ".......XX.......",
            ".....XXXXXX.....",
            "...XXXXXXXXXX...",
            ".XXXXXXXXXXXXXX.",
            "XXX..XXXXXX..XXX",
            "XX....XXXX....XX",
            "XX............XX",
            "XX..XX....XX..XX",
            "XX..XX....XX..XX",
            "XX............XX",
            "XXX..........XXX",
            "XXXX..XXXX..XXXX",
            ".XXXX......XXXX.",
            "...XXXXXXXXXX...",
            ".....XXXXXX.....",
            ".......XX.......",
        ),
    )

    /** Prism Launcher: a cube cut into its three faces, 16x16 monochrome. */
    val Prism = PixelArt(
        listOf(
            ".......XX.......",
            ".....XXXXXX.....",
            "...XXXXXXXXXX...",
            ".XXXXXXXXXXXXXX.",
            "X.XXXXXXXXXXXX.X",
            "XX..XXXXXXXX..XX",
            "XXXX..XXXX..XXXX",
            "XXXXXX....XXXXXX",
            "XXXXXXX..XXXXXXX",
            "XXXXXXX..XXXXXXX",
            "XXXXXXX..XXXXXXX",
            "XXXXXXX..XXXXXXX",
            ".XXXXXX..XXXXXX.",
            "...XXXX..XXXX...",
            ".....XX..XX.....",
            ".......XX.......",
        ),
    )

    fun of(kind: LauncherKind): PixelArt? = when (kind) {
        LauncherKind.PRISM -> Prism
        LauncherKind.CURSEFORGE -> CurseForge
        LauncherKind.MODRINTH_APP -> Modrinth
        LauncherKind.GDLAUNCHER -> GDLauncher
        LauncherKind.FOLDER -> null
    }

    /** Fabric: a roll of striped cloth, like its logo. 16x16 monochrome. */
    val Fabric = PixelArt(
        listOf(
            "................",
            ".........XXXX...",
            "........XX..XX..",
            ".......XX.XX.XX.",
            "......XX.XX.XX..",
            ".....XX.XX.XX...",
            "....XX.XX.XX....",
            "...XX.XX.XX.....",
            "..XX.XX.XX......",
            ".XX.XX.XX.......",
            ".X.XX.XX........",
            ".XXXXXX.........",
            "..XXXX..........",
            "................",
            "................",
            "................",
        ),
    )

    /** Quilt: four patches. 16x16 monochrome. */
    val Quilt = PixelArt(
        listOf(
            "................",
            "................",
            "..XXXXX..XXXXX..",
            "..XXXXX..XXXXX..",
            "..XX.XX..XXXXX..",
            "..XXXXX..XX.XX..",
            "..XXXXX..XXXXX..",
            "................",
            "................",
            "..XXXXX..XXXXX..",
            "..XX.XX..XXXXX..",
            "..XXXXX..XX.XX..",
            "..XXXXX..XXXXX..",
            "..XXXXX..XXXXX..",
            "................",
            "................",
        ),
    )

    /** The mod loader's pixel mark and colour ("fabric", "Quilt", …); Forge gets the anvil. Null for unknown loaders (and NeoForge, which has its own logo: [LoaderIcon]). */
    /** Whether [LoaderIcon] has a mark for this loader. */
    fun hasLoaderMark(name: String): Boolean = name.equals("neoforge", ignoreCase = true) || loader(name) != null

    fun loader(name: String): Pair<PixelArt, Color>? = when (name.lowercase()) {
        "fabric" -> Fabric to Color(0xFFDBD0B4)
        "forge" -> CurseForge to Color(0xFF8FA3BF)
        "quilt" -> Quilt to Color(0xFFA77BE0)
        else -> null
    }

    fun of(platform: Platform): PixelArt = when (platform) {
        Platform.MODRINTH -> Modrinth
        Platform.CURSEFORGE -> CurseForge
        Platform.GITHUB -> GitHub
    }


}

/** A recessed inventory-style slot (inset bevel) that pixel icons sit in. */
@Composable
fun PixelSlot(size: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier.size(size).drawBehind {
            val b = 3.dp.toPx()
            drawRect(Color(0xFF34343C))
            drawRect(Color(0xFF111114), size = Size(this.size.width, b))
            drawRect(Color(0xFF111114), size = Size(b, this.size.height))
            drawRect(Color(0xFF4A4A55), Offset(0f, this.size.height - b), Size(this.size.width, b))
            drawRect(Color(0xFF4A4A55), Offset(this.size.width - b, 0f), Size(b, this.size.height))
        },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Draws [art] monochrome into a canvas (for animations). */
fun DrawScope.drawPixelArt(art: PixelArt, topLeft: Offset, size: Float, color: Color) {
    val px = size / art.rows.first().length
    art.rows.forEachIndexed { y, row -> row.forEachIndexed { x, c -> if (c != '.' && c != 'K') drawRect(color, Offset(topLeft.x + x * px, topLeft.y + y * px), Size(px + 0.5f, px + 0.5f)) } }
}

/**
 * The loaders' own logos, loaded once (see THIRD_PARTY_NOTICES.md): NeoForge's fox on a stone tile,
 * Fabric's roll of cloth. Both are pixel art already.
 */
private val loaderLogos: Map<String, ImageBitmap> by lazy {
    listOf("neoforge", "fabric").mapNotNull { name ->
        runCatching {
            Thread.currentThread().contextClassLoader.getResourceAsStream("icons/loaders/$name.png")?.use { it.readBytes() }
                ?.let { name to org.jetbrains.skia.Image.makeFromEncoded(it).toComposeImageBitmap() }
        }.getOrNull()
    }.toMap()
}

/**
 * A mod loader's mark at [size]: the loader's real logo (NeoForge, Fabric), else the pixel mark in the loader's colour
 * (or [fallbackTint] when not [active]). Pixel art is drawn without smoothing, so it stays crisp.
 */
@Composable
fun LoaderIcon(name: String, size: Dp, active: Boolean = true, inactiveTint: Color = Color.Gray, modifier: Modifier = Modifier) {
    loaderLogos[name.lowercase()]?.let { logo ->
        val fade = if (active) Modifier else Modifier.graphicsLayerAlpha(0.6f)
        if (logo.width <= 32) {
            // small pixel art (Fabric's 16x16): whole screen pixels per art pixel, centred, so it stays crisp
            androidx.compose.foundation.Canvas(modifier.size(size).then(fade)) {
                val scale = maxOf(1, (this.size.minDimension / logo.width).toInt())
                val w = logo.width * scale; val h = logo.height * scale
                drawImage(logo, dstOffset = androidx.compose.ui.unit.IntOffset(((this.size.width - w) / 2).toInt(), ((this.size.height - h) / 2).toInt()),
                    dstSize = androidx.compose.ui.unit.IntSize(w, h), filterQuality = FilterQuality.None)
            }
        } else androidx.compose.foundation.Image(BitmapPainter(logo, filterQuality = FilterQuality.None), contentDescription = name, modifier = modifier.size(size).then(fade))
        return
    }
    PixelIcons.loader(name)?.let { (art, color) -> PixelIcon(art, size, modifier, color = if (active) color else inactiveTint) }
}

private fun Modifier.graphicsLayerAlpha(a: Float): Modifier = this.alpha(a)
