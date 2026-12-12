package dev.folia.player.ui.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.ParsedLyricWord
import dev.folia.domain.model.FoliaTheme as DomainFoliaTheme
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetLyricFontStyle
import dev.folia.domain.model.MonetVisuals
import dev.folia.player.ui.player.lyric.LyricStage
import dev.folia.player.ui.theme.FoliaColors
import dev.folia.player.ui.theme.LocalFoliaColors
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 歌词样式出图：流光 / 静止 / 倾诉 / 云阶 × 竖屏 / 横屏。
 *
 * 只为肉眼校对排版（是否出界、是否压到封面卡、行距是否合理），不做像素断言。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class LyricStylesPortraitScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun classic() = shot("lyric-classic-portrait", LyricVisualStyle.CLASSIC, 5_200L)

    /** 正在「飞进来」的一帧：4.98s 时第 6 个字刚进入 active，弹簧走到一半。 */
    @Test
    fun classicFlyIn() = shot("lyric-classic-flyin", LyricVisualStyle.CLASSIC, 4_830L, advanceMs = 150)

    @Test
    fun still() = shot("lyric-still-portrait", LyricVisualStyle.STILL)

    @Test
    fun tilt() = shot("lyric-tilt-portrait", LyricVisualStyle.TILT)

    @Test
    fun partita() = shot("lyric-partita-portrait", LyricVisualStyle.PARTITA, 5_650L)

    /**
     * 云阶的入场：4.7s 时第三块刚跳过 150ms 预读窗口、正从引导线一侧往中间落位，
     * 前两块已停在位（一块 passed、一块 active），第四块还没入场——三层同框。
     */
    @Test
    fun partitaFlyIn() = shot("lyric-partita-flyin", LyricVisualStyle.PARTITA, 4_700L, advanceMs = 120)

    private fun shot(
        name: String,
        style: LyricVisualStyle,
        positionMs: Long = 5_200L,
        advanceMs: Long = 1_200L,
    ) {
        val colors = FoliaColors.from(DomainFoliaTheme.MIDNIGHT)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalFoliaColors provides colors) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize().background(colors.background)) {
                        LyricStage(
                            lyrics = sampleLyrics(),
                            positionMs = positionMs,
                            playing = advanceMs != 1_200L,
                            style = style,
                            visuals = MonetVisuals.DEFAULT.copy(lyricFontStyle = MonetLyricFontStyle.SANS),
                            styleSettings = LyricStyleSettings.DEFAULT,
                            intensity = dev.folia.domain.model.AnimationIntensity.NORMAL,
                            title = "夜行",
                            artist = "Folia",
                            colors = colors,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(advanceMs)
        capture(name)
    }

    private fun capture(name: String) {
        val view = compose.activity.window.decorView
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

/** 同一组歌词，横屏单独一个类（Robolectric 的屏幕尺寸按类生效）。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w852dp-h393dp-xxhdpi")
class LyricStylesLandscapeScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun classic() = shot("lyric-classic-landscape", LyricVisualStyle.CLASSIC, 6_850L)

    @Test
    fun tilt() = shot("lyric-tilt-landscape", LyricVisualStyle.TILT)

    @Test
    fun partita() = shot("lyric-partita-landscape", LyricVisualStyle.PARTITA, 6_850L)

    private fun shot(
        name: String,
        style: LyricVisualStyle,
        positionMs: Long = 5_200L,
        advanceMs: Long = 1_200L,
    ) {
        val colors = FoliaColors.from(DomainFoliaTheme.MIDNIGHT)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalFoliaColors provides colors) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize().background(colors.background)) {
                        LyricStage(
                            lyrics = sampleLyrics(),
                            positionMs = positionMs,
                            playing = advanceMs != 1_200L,
                            style = style,
                            visuals = MonetVisuals.DEFAULT.copy(lyricFontStyle = MonetLyricFontStyle.SANS),
                            styleSettings = LyricStyleSettings.DEFAULT,
                            intensity = dev.folia.domain.model.AnimationIntensity.NORMAL,
                            title = "夜行",
                            artist = "Folia",
                            colors = colors,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(1_200)
        val view = compose.activity.window.decorView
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

/** 四行示例歌词，逐字时间按 90% 行时长均分（与 `LyricTiming` 的退化规则一致）。 */
internal fun sampleLyrics(): ParsedLyrics {
    val rows = listOf(
        Triple(0L, 3_000L, "夜色落在窗台上"),
        Triple(3_000L, 7_000L, "灯火一盏一盏亮起"),
        Triple(7_000L, 11_000L, "雨停之后我们出发"),
        Triple(11_000L, 15_000L, "沿着没有名字的河"),
    )
    val translations = listOf(
        "Night falls on the windowsill",
        "Lights come on one by one",
        "We leave after the rain stops",
        "Along the nameless river",
    )
    val lines = rows.mapIndexed { index, (start, end, text) ->
        val span = (end - start) * 9 / 10
        val n = text.length
        val words = text.mapIndexed { i, ch ->
            ParsedLyricWord(
                text = ch.toString(),
                startMs = start + span * i / n,
                endMs = start + span * (i + 1) / n,
            )
        }
        ParsedLyricLine(
            startMs = start,
            endMs = end,
            text = text,
            translation = translations[index],
            words = words,
        )
    }
    return ParsedLyrics(lines = lines, isWordByWord = true)
}
