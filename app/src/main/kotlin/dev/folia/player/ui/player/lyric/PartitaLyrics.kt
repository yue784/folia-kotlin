package dev.folia.player.ui.player.lyric

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.style.LyricStyleMath
import dev.folia.domain.lyrics.style.PartitaLayout
import dev.folia.domain.lyrics.style.WordColoring
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.WordColor
import dev.folia.player.ui.player.lyrics.findLineIndex
import dev.folia.player.ui.theme.FoliaColors
import kotlin.math.max

/**
 * 云阶（上游 `partita/VisualizerPartita.tsx` + `PartitaChunk.tsx` + `partitaLayout.ts`）。
 *
 * 与流光的差别只有排版：
 *  - 流光把整行当一条流水线，词在一条线上各自飞；
 *  - 云阶先把整行**切成块**，再把块竖着码成一列、左右交错成阶梯，块内仍是一个个小 GlowWord。
 *
 * 层级与上游一致，两层各自有三态：
 *  - 块：waiting 时透明、缩到 0.85、朝引导线一侧退开 40px；active 时 spring(200,20) 归位、100ms 淡入。
 *    注意上游 `passed` 与 `active` 的目标值**完全相同**，只是过渡从 spring 换成 0.4s easeOut——
 *    所以块落位之后不再移动，动的是块里的词。
 *  - 词：复用流光的 `GlowWord` 三态（[LyricStyleMath.classicWordFrame]），只是散布更小（6px / 15px）。
 */
@Composable
internal fun PartitaLyrics(
    lyrics: ParsedLyrics?,
    clock: State<Long>,
    widthPx: Int,
    heightPx: Int,
    visuals: MonetVisuals,
    settings: LyricStyleSettings,
    intensity: AnimationIntensity,
    colors: FoliaColors,
    fontFamily: FontFamily,
    wordColors: List<WordColor> = emptyList(),
) {
    if (lyrics == null || lyrics.lines.isEmpty()) {
        LyricWaiting(colors, widthPx)
        return
    }
    val lines = lyrics.lines
    val index by remember(lines) { derivedStateOf { findLineIndex(lines, clock.value) } }

    AnimatedContent(
        targetState = index,
        transitionSpec = {
            // 与流光同一条行容器动效（上游 `activeLineContainerMotion`，normal 档）。
            (fadeIn(tween(300)) + scaleIn(initialScale = 0.9f, animationSpec = tween(300))) togetherWith
                (fadeOut(tween(300)) + scaleOut(targetScale = 1.1f, animationSpec = tween(300)))
        },
        label = "partitaLine",
        modifier = Modifier.fillMaxSize(),
    ) { shownIndex ->
        val shown = lines.getOrNull(shownIndex)
        if (shown == null) {
            LyricWaiting(colors, widthPx)
        } else {
            PartitaLine(
                line = shown,
                clock = clock,
                widthPx = widthPx,
                heightPx = heightPx,
                visuals = visuals,
                settings = settings,
                intensity = intensity,
                colors = colors,
                fontFamily = fontFamily,
                wordColors = wordColors,
            )
        }
    }
}

@Composable
private fun PartitaLine(
    line: ParsedLyricLine,
    clock: State<Long>,
    widthPx: Int,
    heightPx: Int,
    visuals: MonetVisuals,
    settings: LyricStyleSettings,
    intensity: AnimationIntensity,
    colors: FoliaColors,
    fontFamily: FontFamily,
    wordColors: List<WordColor>,
) {
    if (widthPx <= 0 || heightPx <= 0) return
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 32)

    val widthDp = widthPx / density.density
    val heightDp = heightPx / density.density

    // 上游 `densityScale = (totalGraphemes > 40 ? 0.8 : 1) * overlapFit`，字号
    // `clamp(2.5rem, 5.5vw, 4.5rem)` 全乘这个系数：长句先降一档，块才不会撞满整屏。
    val graphemes = remember(line) { PartitaLayout.lineGraphemeCount(line) }
    val densityScale = if (graphemes > 40) 0.8f else 1f
    val fontScale = visuals.fontScale

    // `2.5rem` 这个下限是按桌面 520px 以上的歌词区定的；手机的歌词列只有 345dp（竖屏）
    // 或 443dp（横屏左半屏），照搬会让一块两个字撑满整列。按列宽收一档，横竖屏都收。
    val compact = (widthDp / 520f).coerceIn(0.62f, 1f)
    val minSp = 2.5f * densityScale * fontScale * 16f * compact
    val vwSp = 5.5f * densityScale * fontScale * widthDp / 100f
    val maxSp = 4.5f * densityScale * fontScale * 16f
    val fontSp = minOf(maxOf(minSp, minOf(vwSp, maxSp)), heightDp / 3.2f).coerceAtLeast(14f)
    // 交错幅度、块内抖动都是上游按桌面 72px 字号调的绝对值，按字号等比缩。
    val poseScale = (fontSp / (4.5f * 16f)).coerceIn(0.35f, 1f)

    fun styleFor(sizeSp: Float) = TextStyle(
        fontFamily = fontFamily,
        fontSize = sizeSp.sp,
        lineHeight = (sizeSp * LyricStyleMath.GLOW_WORD_LINE_HEIGHT).sp,
        fontWeight = FontWeight.Bold,
    )

    /**
     * 排一次版：先切块，再按块内实际字数测量宽度，算出每块多宽。
     *
     * 上游把这一切放进 `PartitaLayoutCache` 按 key 缓存；这里靠 `remember` 做同一件事——
     * 每帧只读 `clock`，排版不会重算。
     */
    fun layoutAt(sizeSp: Float): PartitaRender {
        val style = styleFor(sizeSp)
        val layout = PartitaLayout.buildLine(
            line = line,
            intensity = intensity,
            // 上游算行数用的是 `window.innerHeight`（整窗），而歌词容器只有 70vh；
            // 这里把歌词区高度还原回窗口口径，否则手机横屏上会少排一行、把字挤成一块。
            areaHeight = heightDp / 0.7f,
            staggerMin = settings.partitaStaggerMin,
            staggerMax = settings.partitaStaggerMax,
            semantic = settings.partitaSemanticLayout,
            poseScale = poseScale,
        )
        val widths = layout.chunks.map { chunk ->
            // 块会被 `chunk.scale`（0.8–1.7）整体放大，词再叠 1.4 倍的 active 缩放。
            // 宽度必须按放大后的字号量，否则块宽被低估，居中后左右直接压到一起。
            val scaled = if (chunk.scale == 1f) style else styleFor(sizeSp * chunk.scale)
            chunk.words.map { partitaWord ->
                measurer.measure(partitaWord.text, scaled, maxLines = 1, softWrap = false)
                    .size.width / density.density
            }
        }
        val chunkWidths = layout.chunks.mapIndexed { index, chunk ->
            widths[index].sumOf { (it + PartitaLayout.WORD_GAP_REM_PX).toDouble() }.toFloat() +
                PartitaLayout.CHUNK_PAD_X_PX * 2
        }
        return PartitaRender(layout, chunkWidths, style, sizeSp)
    }

    fun columnHeightOf(r: PartitaRender): Float {
        var height = 0f
        r.layout.chunks.forEach {
            height += r.fontSp * it.scale + it.gapBelowPx + PartitaLayout.CHUNK_PAD_Y_PX * 2
        }
        return height
    }

    var render = layoutAt(fontSp)
    // 手机竖屏的列宽只有桌面一半，块里若塞了四五个字就会撑出边界。上游没处理（桌面 `max-w-5xl`
    // 够宽），这里按最宽的块收一次字号，下限 0.6；再窄就让它溢出，也不把字缩成芝麻。
    val widest = render.chunkWidths.maxOrNull() ?: 0f
    if (widest > widthDp * 0.94f) {
        val ratio = (widthDp * 0.94f / widest).coerceIn(0.6f, 1f)
        render = layoutAt(fontSp * ratio)
    }

    // 上游 chunk 是 `lineHeight: 1`，且每块还会被随机放大到 0.8–1.7 倍（`scale: 0.8 + random()*0.9`）。
    // 桌面 80px 字号下这点参差只是错落；手机屏小、块少，放大的词会直接压到上下块。所以列高按
    // 每块**放大后**的视觉高度排，总高仍超出歌词区就整体再收一档字号（下限 0.55，保住可读性）。
    var columnHeight = columnHeightOf(render)
    if (columnHeight > heightDp) {
        val ratio = (heightDp / columnHeight * 0.98f).coerceIn(0.55f, 1f)
        render = layoutAt(render.fontSp * ratio)
        columnHeight = columnHeightOf(render)
    }

    val style = render.style
    val top = ((heightDp - columnHeight) / 2f).coerceAtLeast(0f)

    // 整行呼吸浮动（上游 `lyricContainerFloat`）：y 四段关键帧 + 极轻微缩放，按强度取幅度与周期。
    val float = remember(intensity) {
        when (intensity) {
            AnimationIntensity.CALM -> 10f to 8_500
            AnimationIntensity.NORMAL -> 14f to 7_000
            AnimationIntensity.CHAOTIC -> 18f to 5_800
        }
    }
    val infinite = rememberInfiniteTransition(label = "partitaFloat")
    val floatY = infinite.animateFloat(
        initialValue = 0f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = float.second
                0f at 0
                -float.first at float.second / 4
                0f at float.second / 2
                float.first * 0.45f at float.second * 3 / 4
                0f at float.second
            },
        ),
        label = "partitaFloatY",
    )
    val floatScale = infinite.animateFloat(
        initialValue = 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = float.second
                1f at 0
                1.01f at float.second / 4
                1f at float.second / 2
                0.995f at float.second * 3 / 4
                1f at float.second
            },
        ),
        label = "partitaFloatScale",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = floatY.value
                val s = floatScale.value
                scaleX = s
                scaleY = s
            },
    ) {
        var cursor = top
        render.layout.chunks.forEachIndexed { index, chunk ->
            val blockHeight = render.fontSp * chunk.scale
            PartitaChunkView(
                chunk = chunk,
                chunkTop = cursor,
                chunkHeight = blockHeight + PartitaLayout.CHUNK_PAD_Y_PX * 2,
                chunkWidth = render.chunkWidths[index],
                areaWidth = widthDp,
                clock = clock,
                style = style,
                fontSp = render.fontSp,
                baseColor = colors.primary,
                accentColor = colors.accent,
                wordColors = wordColors,
                keywordColoring = visuals.keywordColoringEnabled,
                intensity = intensity,
                showGuideLines = settings.partitaGuideLines,
                poseScale = poseScale,
            )
            cursor += blockHeight + PartitaLayout.CHUNK_PAD_Y_PX * 2 + chunk.gapBelowPx
        }
    }
}

private class PartitaRender(
    val layout: PartitaLayout.PartitaLineLayout,
    val chunkWidths: List<Float>,
    val style: TextStyle,
    val fontSp: Float,
)

/**
 * 一个块：容器负责位移/交错/入场，内部横向排词并画引导线。
 *
 * 位移走 layout `offset` 而不是 `graphicsLayer.translationX/Y`——后者在 Robolectric 的 Skia 下
 * 会把字形按图层边界裁掉；这里语义等价，逐帧改也只是一次摆放。
 */
@Composable
private fun PartitaChunkView(
    chunk: PartitaLayout.PartitaChunk,
    chunkTop: Float,
    chunkHeight: Float,
    chunkWidth: Float,
    areaWidth: Float,
    clock: State<Long>,
    style: TextStyle,
    fontSp: Float,
    baseColor: Color,
    accentColor: Color,
    wordColors: List<WordColor>,
    keywordColoring: Boolean,
    intensity: AnimationIntensity,
    showGuideLines: Boolean,
    poseScale: Float,
) {
    val now = clock.value
    val firstWord = chunk.words.firstOrNull()?.word ?: return
    val chunkStartMs = firstWord.startMs - LyricStyleMath.GLOW_WORD_LOOKAHEAD_MS
    // 上游 `chunkEndTime = getGlowWordActiveEndTime(最后词, profile)`；normal 档就是词尾。
    val chunkEndMs = chunk.words.last().word.endMs

    val settled = LyricStyleMath.springProgress(now - chunkStartMs)
    val entered = now >= chunkStartMs
    // 上游 `transition: { opacity: { duration: 0.1 } }`：进场后 100ms 淡到位。
    val chunkAlpha = if (!entered) 0f else ((now - chunkStartMs) / 100f).coerceIn(0f, 1f)
    val isPassed = now > chunkEndMs
    val entryMix = if (entered) settled else 0f
    val offsetX = chunk.offsetX + LyricStyleMath.lerp(chunk.entrySlidePx, 0f, entryMix)
    val scale = LyricStyleMath.lerp(PartitaLayout.CHUNK_WAITING_SCALE, 1f, entryMix)
    val left = (areaWidth - chunkWidth) / 2f + offsetX

    Box(
        modifier = Modifier
            .offset { IntOffset(left.dp.roundToPx(), (chunkTop + chunk.offsetY).dp.roundToPx()) }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationZ = chunk.rotate
                alpha = chunkAlpha
            },
    ) {
        if (showGuideLines) {
            ChunkGuides(
                guideLeft = chunk.guideLeft,
                chunkWidth = chunkWidth,
                chunkHeight = chunkHeight,
                active = entered && !isPassed,
                passed = isPassed,
                activeColor = keywordColorOf(
                    chunk.words.joinToString(" ") { it.text },
                    wordColors,
                    accentColor,
                    keywordColoring,
                ),
                progress = entryMix,
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(PartitaLayout.WORD_GAP_REM_PX.dp),
            // 上游 `items-center`：块内各词缩放不同，按中线对齐才不会一个浮一个沉。
            verticalAlignment = Alignment.CenterVertically,
        ) {
            chunk.words.forEach { partitaWord ->
                ClassicWord(
                    text = partitaWord.text,
                    word = partitaWord.word,
                    clock = clock,
                    style = style,
                    baseX = 0f,
                    baseY = 0f,
                    pose = partitaWord.pose,
                    baseColor = baseColor,
                    activeColor = keywordColorOf(
                        partitaWord.text,
                        wordColors,
                        accentColor,
                        keywordColoring,
                    ),
                    // 云阶没有独立的「逐词旋转」开关，旋转幅度由强度决定（calm 0 / normal 3 / chaotic 8）。
                    rotationEnabled = true,
                    intensity = intensity,
                    poseScale = poseScale,
                )
            }
        }
    }
}

/**
 * 上游 `PartitaChunk` 的引导线：块左侧（偶数行）或右侧（奇数行）一竖一横，
 * waiting 时从零长度长出来；active 取强调色（外加一圈柔光），passed 退成白色 22%。
 *
 * 坐标全部相对块的左上角，竖向那条的底边比块底再低 16px、高 32px。
 */
@Composable
private fun ChunkGuides(
    guideLeft: Boolean,
    chunkWidth: Float,
    chunkHeight: Float,
    active: Boolean,
    passed: Boolean,
    activeColor: Color,
    progress: Float,
) {
    val color = when {
        active -> activeColor
        passed -> Color.White.copy(alpha = 0.22f)
        else -> Color.White.copy(alpha = 0.14f)
    }
    val grow = progress.coerceIn(0f, 1f)

    // 上游 `left: -8px` / `right: -8px`：线宽 1px，所以右侧那条的左边在 `chunkWidth + 7`。
    val verticalX = if (guideLeft) -8f else chunkWidth + 7f
    // 竖线：高 32，底边在块底 +16，所以顶边在块底 -16。
    Box(
        Modifier
            .offset { IntOffset(verticalX.dp.roundToPx(), (chunkHeight - 16f).dp.roundToPx()) }
            .graphicsLayer {
                // 上游 `transformOrigin: 'bottom'`：从底部长出来。
                transformOrigin = TransformOrigin(0.5f, 1f)
                scaleY = grow
                alpha = grow
            }
            .size(width = 1.dp, height = 32.dp)
            .background(color),
    )
    if (active) {
        // 上游 `boxShadow: 0 0 10px <accent>45`：这里用一条更宽的半透明线代替（Compose 的
        // `shadow` 只作用于矩形轮廓，对 1dp 宽的细线没有柔光效果）。
        Box(
            Modifier
                .offset { IntOffset((verticalX - 1.5f).dp.roundToPx(), (chunkHeight - 16f).dp.roundToPx()) }
                .graphicsLayer {
                    transformOrigin = TransformOrigin(0.5f, 1f)
                    scaleY = grow
                    alpha = grow
                }
                .size(width = 4.dp, height = 32.dp)
                .background(activeColor.copy(alpha = 0.27f)),
        )
    }

    // 横线：块宽 +36，底边比块底低 8px（即顶边在块底 +7）。
    // 上游写的是 `left: -16px`（左行）/ `right: -16px`（右行），所以右行整条线要再往左挪 4px。
    val horizontalX = if (guideLeft) -16f else -20f
    Box(
        Modifier
            .offset { IntOffset(horizontalX.dp.roundToPx(), (chunkHeight + 7f).dp.roundToPx()) }
            .graphicsLayer {
                transformOrigin = TransformOrigin(if (guideLeft) 0f else 1f, 0.5f)
                scaleX = grow
                alpha = grow
            }
            .size(width = (chunkWidth + 36f).dp, height = 1.dp)
            .background(color),
    )
    if (active) {
        Box(
            Modifier
                .offset { IntOffset(horizontalX.dp.roundToPx(), (chunkHeight + 5.5f).dp.roundToPx()) }
                .graphicsLayer {
                    transformOrigin = TransformOrigin(if (guideLeft) 0f else 1f, 0.5f)
                    scaleX = grow
                    alpha = grow
                }
                .size(width = (chunkWidth + 36f).dp, height = 4.dp)
                .background(activeColor.copy(alpha = 0.21f)),
        )
    }
}

/**
 * 上游 `resolveWordColor(text, theme.wordColors, theme.accentColor)`：
 * 命中主题关键词就用主题色，否则回落到强调色。
 */
internal fun keywordColorOf(
    text: String,
    wordColors: List<WordColor>,
    fallback: Color,
    enabled: Boolean,
): Color {
    if (!enabled || wordColors.isEmpty()) return fallback
    val resolved = WordColoring.resolve(text, wordColors, fallback = 0L, enabled = true)
    return if (resolved == 0L) fallback else Color(resolved)
}
