package dev.folia.player.ui.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetVisuals
import dev.folia.player.ui.feature.playerpanel.PanelLyricsTab
import dev.folia.player.ui.theme.FoliaColors
import dev.folia.player.ui.theme.LocalFoliaColors
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 歌词页签（莫奈参数入口）出图：只为肉眼检查排版是否有重叠、截断。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class PanelLyricsTabScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun lyricsTabTop() = shot("lyrics-panel-top", scroll = 0)

    @Test
    fun lyricsTabBottom() = shot("lyrics-panel-bottom", scroll = 1_400)

    private fun shot(name: String, scroll: Int) {
        val colors = FoliaColors.from(DomainFoliaTheme.MIDNIGHT)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalFoliaColors provides colors) {
                MaterialTheme {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(colors.background)
                            .padding(20.dp),
                    ) {
                        PanelLyricsTab(
                            visuals = MonetVisuals.DEFAULT,
                            style = LyricVisualStyle.CLASSIC,
                            styleSettings = LyricStyleSettings.DEFAULT,
                            onSetting = { _, _ -> },
                            modifier = Modifier.verticalScroll(rememberScrollState(scroll)),
                        )
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(600)
        val view = compose.activity.window.decorView
        // 面板是滚动容器里的一页，这里只截上半屏够看排版。
        val bmp = Bitmap.createBitmap(
            view.width.coerceAtLeast(1),
            view.height.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        view.draw(Canvas(bmp))
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
