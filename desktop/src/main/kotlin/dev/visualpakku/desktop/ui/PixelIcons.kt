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
 * Minecraft-style pixel art drawn from a character grid, rendered monochrome. Original artwork: generic symbols
 * (a git branch, an anvil), deliberately not the GitHub or CurseForge logos.
 */
/** Grid of characters: '.' empty, 'K' outline (not drawn), anything else is the shape. */
class PixelArt(val rows: List<String>) {
    init { require(rows.all { it.length == rows.first().length }) { "ragged pixel grid" } }
}

/** Draws [art] in a single [color]; outline pixels ('K') are left out, so only the shape remains. */
@Composable
fun PixelIcon(art: PixelArt, size: Dp, modifier: Modifier = Modifier, color: Color = androidx.compose.material3.LocalContentColor.current) {
    Canvas(modifier.size(size)) {
        val w = art.rows.first().length
        val px = this.size.width / w
        art.rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, c ->
                if (c != '.' && c != 'K') {
                    // +0.5 closes hairline gaps between pixels at fractional scales
                    drawRect(color, Offset(x * px, y * px), Size(px + 0.5f, px + 0.5f))
                }
            }
        }
    }
}

object PixelIcons {
    /** Version control: three commits and a branch. */
    val GitBranch = PixelArt(
        listOf(
            ".KKKK...........",
            "KWWGGK....KKKK..",
            "KWGGDK...KWWGGK.",
            "KGGDDK...KWGGDK.",
            ".KLLK....KGGDDK.",
            ".KLLK.....KLLK..",
            ".KLLK.....KLLK..",
            ".KLLKKKKKKLLLK..",
            ".KLLLLLLLLLLK...",
            ".KLLLLLLLLLK....",
            ".KLLKKKKKKK.....",
            "KWWGGK..........",
            "KWGGDK..........",
            "KGGDDK..........",
            ".KKKK...........",
            "................",
        ),
    )

    /** Forging: an iron anvil with a glowing edge. */
    val Anvil = PixelArt(
        listOf(
            "................",
            "................",
            "................",
            "KKKKKKKKKKKKKKKK",
            "KOOHHHHHHHHHHHHK",
            "KMMMMMMMMMMMMMMK",
            ".KKKMMMMMMMMMKK.",
            "....KKMMMMMMK...",
            "......KMMMMK....",
            "......KMMMMK....",
            "......KMMDDK....",
            ".....KMMMMDDK...",
            "....KHHMMMMDDK..",
            "...KMMMMMMMMDDK.",
            "...KKKKKKKKKKKK.",
            "................",
        ),
    )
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
