package dev.modmanager.desktop

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import dev.modmanager.core.Outcome
import dev.modmanager.core.model.PackId
import dev.modmanager.core.pakku.PakkuPackRepository
import dev.modmanager.desktop.state.PackListItem
import dev.modmanager.desktop.state.PackListState
import dev.modmanager.desktop.state.PackState
import dev.modmanager.desktop.theme.ModManagerTheme
import dev.modmanager.desktop.ui.PackScreen
import dev.modmanager.desktop.ui.Sidebar
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertTrue

/** Renders the main screen offscreen with the sample pack, so the UI can be reviewed without a display. */
class ScreenshotTest {
    @Test
    fun `render main screen with demo pack`() =
        render(Path.of(System.getProperty("samplesDir"), "demo-pack"), "main.png")

    @Test
    fun `render multiplatform edge cases`() =
        render(Path.of(System.getProperty("coreFixturesDir"), "multiplatform"), "multiplatform.png")

    private fun render(packDir: Path, fileName: String) {
        val details = runBlocking { (PakkuPackRepository().loadDetails(PackId.of(packDir)) as Outcome.Ok).value }
        val listState = PackListState.Success(listOf(PackListItem.Loaded(details.summary)))

        val scene = ImageComposeScene(width = 1280, height = 820, density = Density(1f)) {
            ModManagerTheme {
                Row(Modifier.fillMaxSize()) {
                    Sidebar(listState, details.summary.id, {}, {}, {})
                    PackScreen(PackState.Success(details), {}, {})
                }
            }
        }
        val image = scene.render()
        scene.close()

        val out = File(System.getProperty("screenshotDir")).apply { mkdirs() }.resolve(fileName)
        out.writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        assertTrue(out.length() > 10_000)
    }
}
