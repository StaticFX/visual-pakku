package dev.visualpakku.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.ui.input.pointer.pointerHoverIcon
import dev.visualpakku.desktop.i18n.tr
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp

/**
 * The app's logo: our own isometric pixel grass block. Used by the intro animation, the top bar,
 * and (via tools/icons/make_icons.py, which reads the grid below) the window and installer icons.
 */
object AppLogo {
    // BEGIN GRID (tools/icons/make_icons.py reads these rows; keep the markers)
    val rows = listOf(
    ".......TT.......",
    ".....TTTtTT.....",
    "...tTtTTTTTTT...",
    ".TtTTtTTtTttTTT.",
    "GTtTTTTtTtTtTTtg",
    "GGGtTTTtTtTtTggg",
    "GGGGGTtTTTtggggg",
    "DGGGGGGTTggggggg",
    "DDDDGGGGggggggdd",
    "DDDDEDGGggggeedd",
    "DDDDDEDGgdeddded",
    "DDDDDDDDdeeddede",
    ".DDDDDDDdddeddd.",
    "...DDDEDdddee...",
    ".....DDDdee.....",
    ".......Dd.......",
)
    // END GRID

    val palette = mapOf(
        'T' to Color(0xFF7BC74D), 't' to Color(0xFF96D66C), 'G' to Color(0xFF62AA3C), 'g' to Color(0xFF4A872D),
        'D' to Color(0xFF866043), 'E' to Color(0xFF6E4E36), 'd' to Color(0xFF684A34), 'e' to Color(0xFF563D2B),
    )
}

/**
 * Where a click on the logo goes: the library. Wherever the logo shows, it leads home; null (the
 * first-run guide, before there is a home) leaves it a plain picture.
 */
val LocalGoHome = androidx.compose.runtime.staticCompositionLocalOf<(() -> Unit)?> { null }

/** The logo at [size], snapped to whole pixels so it stays crisp. Clicking it goes home ([LocalGoHome]). */
@Composable
fun AppLogoIcon(size: Dp, modifier: Modifier = Modifier) {
    val goHome = LocalGoHome.current
    val clickable = if (goHome != null) Modifier
        .pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon.Hand)
        .clickable(onClickLabel = tr("Library", "Bibliothek"), onClick = goHome) else Modifier
    Canvas(modifier.then(clickable).size(size)) {
        val px = kotlin.math.max(1f, kotlin.math.floor(this.size.width / 16f))
        val off = kotlin.math.floor((this.size.width - px * 16) / 2)
        AppLogo.rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, c -> AppLogo.palette[c]?.let { drawRect(it, Offset(off + x * px, off + y * px), Size(px, px)) } }
        }
    }
}

/** Draws the logo in its colors into a canvas (for animations). */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawAppLogo(topLeft: Offset, size: Float, alpha: Float = 1f) {
    val px = size / 16f
    AppLogo.rows.forEachIndexed { y, row ->
        row.forEachIndexed { x, c -> AppLogo.palette[c]?.let { drawRect(it.copy(alpha = alpha), Offset(topLeft.x + x * px, topLeft.y + y * px), Size(px + 0.5f, px + 0.5f)) } }
    }
}
