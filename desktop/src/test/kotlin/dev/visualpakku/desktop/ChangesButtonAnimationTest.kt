package dev.visualpakku.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.visualpakku.desktop.theme.VisualPakkuTheme
import dev.visualpakku.desktop.ui.ChangesButton
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test

/** Renders frames of the "added to changes" animation into one strip for review. */
class ChangesButtonAnimationTest {
    @Test
    fun `add animation frames`() {
        val count = mutableStateOf(2)
        val scene = ImageComposeScene(440, 150, Density(2f)) {
            VisualPakkuTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(top = 34.dp), contentAlignment = Alignment.TopCenter) {
                    ChangesButton(count.value) {}
                }
            }
        }
        scene.render(0)
        count.value = 3
        val times = listOf(16, 80, 160, 300, 500, 800).map { it * 1_000_000L }
        val frames: List<Image> = times.map { scene.render(1_000_000_000L + it) }
        scene.close()
        val w = frames.first().width; val h = frames.first().height
        val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(w * frames.size, h)
        frames.forEachIndexed { i, img -> surface.canvas.drawImage(img, (i * w).toFloat(), 0f) }
        val dir = File(System.getProperty("screenshotDir")).apply { mkdirs() }
        dir.resolve("changes-button-frames.png").writeBytes(surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes)
    }
}
