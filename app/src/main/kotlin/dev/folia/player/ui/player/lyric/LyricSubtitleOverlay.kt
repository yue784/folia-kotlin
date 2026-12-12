package dev.folia.player.ui.player.lyric

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.MonetVisuals
import dev.folia.player.ui.player.lyrics.findLineIndex
import dev.folia.player.ui.theme.FoliaColors

/**
 * 共享底部字幕（上游 `VisualizerSubtitleOverlay.tsx`，默认布局 `translation`）。
 *
 * 只画当前行（行间空档沿用上一行）的翻译：字号 `clamp(1.125rem, 2.6vw, 1.25rem)`，
 * 不透明度 .6，进场 opacity 0 + y 20 → 1 / 0，240ms easeOut；文字后有主题底色的柔光。
 *
 * 上游的「即将到来」行、罗马音行属于 `subtitleOverlayLayout` 的其他档位，本端默认档
 * 不显示，因此没有搬。莫奈样式自带行内副字幕，不经过这里。
 */
@Composable
internal fun LyricSubtitleOverlay(
    lyrics: ParsedLyrics?,
    clock: State<Long>,
    visuals: MonetVisuals,
    colors: FoliaColors,
    fontFamily: FontFamily,
    widthPx: Int,
    modifier: Modifier = Modifier,
) {
    val lines = lyrics?.lines.orEmpty()
    val index by remember(lines) { derivedStateOf { findLineIndex(lines, clock.value) } }
    val line = lines.getOrNull(index) ?: return
    if (!visuals.showTranslation) return
    val translation = line.translation?.takeIf { it.isNotBlank() } ?: return

    val density = LocalDensity.current
    val widthDp = widthPx / density.density
    // clamp(1.125rem, 2.6vw, 1.25rem) × 全局字号；CSS px 与 dp 同量级。
    val minSp = 1.125f * 16f * visuals.fontScale
    val vwSp = 2.6f * widthDp / 100f * visuals.fontScale
    val maxSp = 1.25f * 16f * visuals.fontScale
    val fontSizeSp = maxOf(minSp, minOf(vwSp, maxSp))

    AnimatedContent(
        targetState = line.startMs,
        transitionSpec = {
            (fadeIn(tween(240)) + slideInVertically(tween(240)) { it / 3 }) togetherWith
                (fadeOut(tween(240)) + slideOutVertically(tween(240)) { it / 3 })
        },
        label = "subtitleLine",
        modifier = modifier,
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                colors.background.copy(alpha = 0.78f),
                                colors.background.copy(alpha = 0.45f),
                                Color.Transparent,
                            ),
                            center = Offset.Unspecified,
                        ),
                    )
                    .padding(horizontal = 24.dp, vertical = 8.dp),
            ) {
                Text(
                    text = translation,
                    color = colors.secondary.copy(alpha = 0.60f),
                    fontFamily = fontFamily,
                    fontSize = fontSizeSp.sp,
                    lineHeight = (fontSizeSp * 1.35f).sp,
                    textAlign = TextAlign.Center,
                    style = androidx.compose.ui.text.TextStyle(
                        shadow = Shadow(
                            color = colors.background.copy(alpha = 0.24f),
                            blurRadius = with(density) { 2.dp.toPx() },
                        ),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
