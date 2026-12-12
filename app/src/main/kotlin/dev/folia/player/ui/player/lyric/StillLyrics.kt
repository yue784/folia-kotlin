package dev.folia.player.ui.player.lyric

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.model.MonetVisuals
import dev.folia.player.ui.player.lyrics.findLineIndex
import dev.folia.player.ui.theme.FoliaColors

/**
 * 静止（上游 `still/VisualizerStill.tsx`）。
 *
 * 三行静态排版：上一行 / 当前行 / 下一行。
 *  - 当前行 2.5rem、opacity 1、weight 700；其余 1.875rem（text-3xl）、opacity .3、weight 600；
 *  - 翻译：当前 1.5rem / .8 / mt 12px，其余 1.25rem / .3 / mt 8px；
 *  - 行间距 32px（gap-8），整体居中、底部留 64px；
 *  - 径向暗角：中心透明到边缘纯黑，深色 .65，浅色 .3 且 multiply（Compose 用 alpha 近似）。
 *
 * 该样式**不渲染背景**（上游 `background: false`），所以调用方要跳过莫奈背景。
 */
@Composable
internal fun StillLyrics(
    lyrics: ParsedLyrics?,
    clock: State<Long>,
    visuals: MonetVisuals,
    colors: FoliaColors,
    fontFamily: FontFamily,
    modifier: Modifier = Modifier,
) {
    val lines = lyrics?.lines.orEmpty()
    val current by remember(lines) {
        derivedStateOf {
            val index = findLineIndex(lines, clock.value)
            if (index < 0 && lines.isNotEmpty()) 0 else index
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val widthDp = maxWidth.value
        val heightDp = maxHeight.value
        // 手机竖屏：整行按宽度收一档，避免 8 字以上的行被拆开；横屏不缩。
        val compact = if (heightDp > widthDp) (widthDp / 480f).coerceIn(0.72f, 1f) else 1f
        val horizontal = if (widthDp < 480f) 16.dp else 48.dp

        // 暗角：径向渐变（ellipse at center, transparent 0% → #000 100%）。
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = if (colors.isDark) 0.65f else 0.30f),
                        ),
                        center = Offset.Unspecified,
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontal, vertical = 24.dp)
                .padding(bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            for (offset in -1..1) {
                val index = current + offset
                val line = lines.getOrNull(index)
                if (line == null) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 40.dp))
                } else {
                    StillLine(
                        line = line,
                        isCurrent = offset == 0,
                        visuals = visuals,
                        colors = colors,
                        fontFamily = fontFamily,
                        compact = compact,
                    )
                }
            }
        }
    }
}

@Composable
private fun StillLine(
    line: ParsedLyricLine,
    isCurrent: Boolean,
    visuals: MonetVisuals,
    colors: FoliaColors,
    fontFamily: FontFamily,
    compact: Float,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 720.dp)
            .graphicsLayer {
                val s = visuals.fontScale
                scaleX = s
                scaleY = s
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (line.text.isNotBlank()) {
            Text(
                text = line.text,
                color = colors.primary.copy(alpha = if (isCurrent) 1f else 0.30f),
                fontFamily = fontFamily,
                fontSize = ((if (isCurrent) 40f else 30f) * compact).sp,
                lineHeight = ((if (isCurrent) 44f else 36f) * compact).sp,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        val translation = line.translation?.takeIf { it.isNotBlank() }
        if (visuals.showTranslation && translation != null) {
            Text(
                text = translation,
                color = colors.secondary.copy(alpha = if (isCurrent) 0.80f else 0.30f),
                fontFamily = fontFamily,
                fontSize = ((if (isCurrent) 24f else 20f) * compact).sp,
                lineHeight = ((if (isCurrent) 29f else 24f) * compact).sp,
                fontWeight = if (isCurrent) FontWeight.Medium else FontWeight.Normal,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = if (isCurrent) 12.dp else 8.dp),
            )
        }
    }
}
