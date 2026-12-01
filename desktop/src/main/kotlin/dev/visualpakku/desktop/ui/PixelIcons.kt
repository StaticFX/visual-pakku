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

/**
 * Minecraft-style pixel art drawn from a character grid, rendered monochrome.
 * Includes small 16x16 renditions of the GitHub, CurseForge and Modrinth logos (used to point to those services). Original artwork: generic symbols
 * (a git branch, an anvil), deliberately not the GitHub or CurseForge logos.
 */
/** Grid of characters: '.' empty, 'K' outline (not drawn), anything else is the shape. */
class PixelArt(val rows: List<String>) {
    init { require(rows.all { it.length == rows.first().length }) { "ragged pixel grid" } }
}

/** Draws [art] in a single [color]; outline pixels ('K') are left out, so only the shape remains. */
/**
 * Draws [art] in a single [color]; outline pixels ('K') are left out, so only the shape remains.
 * Each grid cell gets a whole number of device pixels (centered), so small icons stay crisp.
 */
@Composable
fun PixelIcon(art: PixelArt, size: Dp, modifier: Modifier = Modifier, color: Color = androidx.compose.material3.LocalContentColor.current) {
    Canvas(modifier.size(size)) {
        val w = art.rows.first().length
        val px = kotlin.math.max(1f, kotlin.math.floor(this.size.width / w))
        val offset = kotlin.math.floor((this.size.width - px * w) / 2)
        art.rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, c ->
                if (c != '.' && c != 'K') drawRect(color, Offset(offset + x * px, offset + y * px), Size(px, px))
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

    fun of(kind: dev.visualpakku.core.instances.LauncherKind): PixelArt? = when (kind) {
        dev.visualpakku.core.instances.LauncherKind.PRISM -> Prism
        dev.visualpakku.core.instances.LauncherKind.CURSEFORGE -> CurseForge
        dev.visualpakku.core.instances.LauncherKind.MODRINTH_APP -> Modrinth
        dev.visualpakku.core.instances.LauncherKind.GDLAUNCHER -> GDLauncher
        dev.visualpakku.core.instances.LauncherKind.FOLDER -> null
    }

    /** NeoForge: the fox head of its logo, in its orange. 16x16 monochrome. */
    val NeoForge = PixelArt(
        listOf(
            "................",
            ".XX..........XX.",
            ".XXX........XXX.",
            ".XXXX......XXXX.",
            ".XXXXXXXXXXXXXX.",
            "XXXXXXXXXXXXXXXX",
            "XXX..XXXXXX..XXX",
            "XXX..XXXXXX..XXX",
            "XXXXXXXXXXXXXXXX",
            ".XXXXXXXXXXXXXX.",
            "..XXXXX..XXXXX..",
            "...XXXXXXXXXX...",
            "....XXXXXXXX....",
            ".....XXXXXX.....",
            "......XXXX......",
            "................",
        ),
    )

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

    /** The mod loader's mark and colour ("neoforge", "NeoForge", …); Forge gets the anvil. Null for unknown loaders. */
    fun loader(name: String): Pair<PixelArt, Color>? = when (name.lowercase()) {
        "neoforge" -> NeoForge to Color(0xFFE0782B)
        "fabric" -> Fabric to Color(0xFFDBD0B4)
        "forge" -> CurseForge to Color(0xFF8FA3BF)
        "quilt" -> Quilt to Color(0xFFA77BE0)
        else -> null
    }

    fun of(platform: dev.visualpakku.core.model.Platform): PixelArt = when (platform) {
        dev.visualpakku.core.model.Platform.MODRINTH -> Modrinth
        dev.visualpakku.core.model.Platform.CURSEFORGE -> CurseForge
        dev.visualpakku.core.model.Platform.GITHUB -> GitHub
    }


}

/** A recessed inventory-style slot (inset bevel) that pixel icons sit in. */
@Composable
fun PixelSlot(size: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Box(
        modifier.size(size).drawBehind {
            val b = 3.dp.toPx()
            drawRect(Color(0xFF34343C))
            drawRect(Color(0xFF111114), size = Size(this.size.width, b))
            drawRect(Color(0xFF111114), size = Size(b, this.size.height))
            drawRect(Color(0xFF4A4A55), Offset(0f, this.size.height - b), Size(this.size.width, b))
            drawRect(Color(0xFF4A4A55), Offset(this.size.width - b, 0f), Size(b, this.size.height))
        },
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) { content() }
}

/** Draws [art] monochrome into a canvas (for animations). */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPixelArt(art: PixelArt, topLeft: Offset, size: Float, color: Color) {
    val px = size / art.rows.first().length
    art.rows.forEachIndexed { y, row -> row.forEachIndexed { x, c -> if (c != '.' && c != 'K') drawRect(color, Offset(topLeft.x + x * px, topLeft.y + y * px), Size(px + 0.5f, px + 0.5f)) } }
}
