package dev.folia.player.ui.player.lyric

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.player.lyrics.rememberLyricClock
import dev.folia.player.ui.player.monet.MonetLyricsRail
import dev.folia.player.ui.player.monet.toFontFamily
import dev.folia.player.ui.theme.FoliaColors

/**
 * 播放页歌词层的统一入口：按设置里的 [LyricVisualStyle] 分发到各样式。
 *
 * 布局约定（手机竖屏 / 横屏）：
 *  - 竖屏：歌词列左右各留 24dp，顶部让开 Chrome 88dp，底部让开胶囊与字幕 132dp；
 *  - 横屏：只有莫奈是「左词右封」（它在本函数开头就转给 [MonetLyricsRail]，自己排左侧 52%）；
 *    其余样式和竖屏一样占满整幅宽度，左右各留 32dp，顶部 24dp、底部 132dp。
 *
 * 「左词右封」是莫奈的版式而不是播放页的通用规则——上游 classic / partita 的容器是
 * `max-w-6xl` 居中 + `p-8`，从不给封面让位。样式自身再按源码的 vw / 高度上限做第二次收放。
 */
@Composable
fun LyricStage(
    lyrics: ParsedLyrics?,
    positionMs: Long,
    playing: Boolean,
    style: LyricVisualStyle,
    visuals: MonetVisuals,
    styleSettings: LyricStyleSettings,
    intensity: AnimationIntensity,
    title: String,
    artist: String,
    colors: FoliaColors,
    wordColors: List<WordColor> = emptyList(),
    onSeek: (Long) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (style == LyricVisualStyle.MONET) {
        MonetLyricsRail(
            lyrics = lyrics,
            positionMs = positionMs,
            playing = playing,
            visuals = visuals,
            title = title,
            artist = artist,
            colors = colors,
            onSeek = onSeek,
            modifier = modifier.fillMaxSize(),
        )
        return
    }

    val clock = rememberLyricClock(positionMs, playing)
    val fontFamily = visuals.lyricFontStyle.toFontFamily()

    BoxWithConstraints(modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        val density = LocalDensity.current

        if (style == LyricVisualStyle.STILL) {
            // 静止样式不渲染背景，也不占左栏：整屏居中，只让开顶部与底部控制。
            StillLyrics(
                lyrics = lyrics,
                clock = clock,
                visuals = visuals,
                colors = colors,
                fontFamily = fontFamily,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        top = if (landscape) 16.dp else 56.dp,
                        bottom = if (landscape) 16.dp else 96.dp,
                    ),
            )
            return@BoxWithConstraints
        }

        val horizontalPad = if (landscape) 32.dp else 24.dp
        val columnWidth = maxWidth - horizontalPad * 2
        val topPad = if (landscape) 24.dp else 88.dp
        // 横屏底部只有两层：胶囊（8–64）与字幕（76–98），歌词从 116 起。
        // 频谱条只跟莫奈走，其余样式不必再为它留位置；留这 18dp 是让最后一块
        // 与字幕之间还有一口气（云阶的列高常常正好填满歌词区）。
        val bottomPad = if (landscape) 116.dp else 132.dp
        val columnPx = with(density) { columnWidth.toPx().toInt() }
        val contentHeight = maxHeight - topPad - bottomPad
        val contentPx = with(density) { contentHeight.toPx().toInt() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = horizontalPad,
                    end = horizontalPad,
                    top = topPad,
                    bottom = bottomPad,
                ),
            // 横竖屏都居中：其余样式的歌词列在横屏下已经是整幅宽度，不再需要靠左。
            contentAlignment = Alignment.Center,
        ) {
            when (style) {
                LyricVisualStyle.CLASSIC -> Box(
                    Modifier
                        .width(columnWidth)
                        .height(contentHeight),
                ) {
                    ClassicLyrics(
                        lyrics = lyrics,
                        clock = clock,
                        widthPx = columnPx,
                        heightPx = contentPx,
                        visuals = visuals,
                        settings = styleSettings,
                        intensity = intensity,
                        colors = colors,
                        fontFamily = fontFamily,
                        wordColors = wordColors,
                    )
                }

                LyricVisualStyle.PARTITA -> Box(
                    Modifier
                        .width(columnWidth)
                        .height(contentHeight),
                ) {
                    PartitaLyrics(
                        lyrics = lyrics,
                        clock = clock,
                        widthPx = columnPx,
                        heightPx = contentPx,
                        visuals = visuals,
                        settings = styleSettings,
                        intensity = intensity,
                        colors = colors,
                        fontFamily = fontFamily,
                        wordColors = wordColors,
                    )
                }

                LyricVisualStyle.TILT -> Box(
                    Modifier
                        .width(columnWidth)
                        .height(contentHeight),
                ) {
                    TiltLyrics(
                        lyrics = lyrics,
                        clock = clock,
                        widthPx = columnPx,
                        heightPx = contentPx,
                        visuals = visuals,
                        settings = styleSettings,
                        colors = colors,
                        fontFamily = fontFamily,
                    )
                }

                // 莫奈与静止在进入这里之前已经 return。
                LyricVisualStyle.MONET, LyricVisualStyle.STILL -> Unit
            }
        }

        // 共享底部字幕：流光 / 倾诉 / 云阶都用上游默认的 translation 档（当前行翻译）。
        // 三种样式横屏都是整幅宽度，字幕也居中占满，不再往左栏里收。
        if (style == LyricVisualStyle.CLASSIC ||
            style == LyricVisualStyle.TILT ||
            style == LyricVisualStyle.PARTITA
        ) {
            LyricSubtitleOverlay(
                lyrics = lyrics,
                clock = clock,
                visuals = visuals,
                colors = colors,
                fontFamily = fontFamily,
                widthPx = with(density) { columnWidth.toPx().toInt() },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .width(columnWidth)
                    // 横屏 76dp：紧贴在胶囊（8–64）上方。
                    .padding(bottom = if (landscape) 76.dp else 124.dp),
            )
        }
    }
}
