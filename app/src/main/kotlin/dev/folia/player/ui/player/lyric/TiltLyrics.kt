package dev.folia.player.ui.player.lyric

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyrics
import dev.folia.domain.lyrics.style.LyricStyleMath
import dev.folia.domain.lyrics.style.SentenceSplitter
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.MonetVisuals
import dev.folia.domain.model.TiltColorScheme
import dev.folia.player.ui.player.lyrics.findLineIndex
import dev.folia.player.ui.theme.FoliaColors
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 倾诉（上游 `tilt/VisualizerTilt.tsx`）。
 *
 * 一行按 [SentenceSplitter] 拆成 1~4 段，其中一段随机变成「斜体大字」：
 *  - 普通段：水平、weight 400、字距 0.08em，从下方 20px 淡入（550ms）；
 *  - 斜体段：italic、weight 300、字距 0.15em，从下方 24px + 0.92 缩放进场（600ms），
 *    字符按奇偶上下错开 `fontPx / 6`，进场时错开两倍距离；
 *  - 段按时间顺序依次出现（当前时刻 >= 段首 - 250ms 即显示），字符再按 40/50ms 逐个淡入；
 *  - 正在唱的字符有一个 `sin` 脉冲，普通段最高 +15%，斜体段 +18%。
 */
@Composable
internal fun TiltLyrics(
    lyrics: ParsedLyrics?,
    clock: State<Long>,
    widthPx: Int,
    heightPx: Int,
    visuals: MonetVisuals,
    settings: LyricStyleSettings,
    colors: FoliaColors,
    fontFamily: FontFamily,
) {
    if (lyrics == null || lyrics.lines.isEmpty()) {
        LyricWaiting(colors, widthPx)
        return
    }
    val lines = lyrics.lines
    val index by remember(lines) { derivedStateOf { findLineIndex(lines, clock.value) } }

    AnimatedContent(
        targetState = index,
        transitionSpec = { fadeIn(tween(450)) togetherWith fadeOut(tween(450)) },
        label = "tiltLine",
        modifier = Modifier.fillMaxSize(),
    ) { shownIndex ->
        val line = lines.getOrNull(shownIndex)
        if (line == null) {
            LyricWaiting(colors, widthPx)
        } else {
            TiltLineBlock(
                line = line,
                clock = clock,
                widthPx = widthPx,
                heightPx = heightPx,
                visuals = visuals,
                settings = settings,
                colors = colors,
                fontFamily = fontFamily,
            )
        }
    }
}

private data class TiltSegment(
    val text: String,
    val isTilt: Boolean,
    val isShortLastLine: Boolean,
    val charOffset: Int,
)

private data class TiltLayout(
    val segments: List<TiltSegment>,
    val fontPx: Float,
)

/** 一段的时间轴：段起止 + 每个非空格字符的起止（用于脉冲）。 */
private data class SegmentTiming(
    val startMs: Long,
    val endMs: Long,
    val charStarts: LongArray,
    val charEnds: LongArray,
)

private val TILT_EASE = CubicBezierEasing(0.25f, 0.46f, 0.45f, 0.94f)

@Composable
private fun TiltLineBlock(
    line: ParsedLyricLine,
    clock: State<Long>,
    widthPx: Int,
    heightPx: Int,
    visuals: MonetVisuals,
    settings: LyricStyleSettings,
    colors: FoliaColors,
    fontFamily: FontFamily,
) {
    if (widthPx <= 0 || heightPx <= 0) return
    val measurer = rememberTextMeasurer(cacheSize = 24)
    val seedSeconds = line.startMs / 1000.0

    val density = androidx.compose.ui.platform.LocalDensity.current
    val widthDp = widthPx / density.density
    val heightDp = heightPx / density.density
    // 上游 clamp(3.125rem, 6.875vw, 5.625rem)；CSS px 与 dp 同量级，这里用 dp/sp。
    val normalBaseSp = remember(widthDp, visuals.fontScale) {
        val vw = widthDp * 0.06875f * visuals.fontScale
        val cap = 5.625f * 16f * visuals.fontScale
        vw.coerceIn(3.125f * 16f * visuals.fontScale, cap)
    }
    val normalStyle = remember(normalBaseSp, fontFamily) {
        TextStyle(
            fontFamily = fontFamily,
            fontSize = normalBaseSp.sp,
            lineHeight = (normalBaseSp * 1.35f).sp,
            fontWeight = FontWeight.Normal,
            letterSpacing = 0.08.em,
        )
    }
    val tiltStyle = remember(normalBaseSp, fontFamily) {
        TextStyle(
            fontFamily = fontFamily,
            fontSize = normalBaseSp.sp,
            lineHeight = (normalBaseSp * 1.25f).sp,
            fontWeight = FontWeight.Light,
            fontStyle = FontStyle.Italic,
            letterSpacing = 0.15.em,
        )
    }

    val layout = remember(line.text, line.startMs, settings, normalBaseSp, widthPx, fontFamily) {
        buildTiltLayout(
            fullText = line.text,
            seedSeconds = seedSeconds,
            splitProbability = settings.tiltSplitProbability,
            tiltStyleProbability = settings.tiltStyleProbability,
            widthPx = widthPx,
            basePx = normalBaseSp,
            measure = { text, style ->
                measurer.measure(text, style, maxLines = 1, softWrap = false).size.width.toFloat()
            },
            normalStyle = normalStyle,
            tiltStyle = tiltStyle,
        )
    }

    // 手机适配：行数 × 行高不能超过可用高度，等比例收字号。
    val lineCount = layout.segments.size.coerceAtLeast(1)
    val heightCapSp = heightDp / (lineCount * 1.55f)
    val finalSp = min(layout.fontPx, heightCapSp).coerceAtLeast(18f)

    val timings = remember(line, layout) { buildSegmentData(line, layout.segments) }
    val (normalColor, tiltColor) = remember(settings.tiltColorScheme, colors) {
        when (settings.tiltColorScheme) {
            TiltColorScheme.DEFAULT -> colors.primary to colors.accent
            TiltColorScheme.SWAP -> colors.accent to colors.primary
            TiltColorScheme.ACCENT_ALL -> colors.accent to colors.accent
            TiltColorScheme.PRIMARY_ALL -> colors.primary to colors.primary
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        layout.segments.forEachIndexed { si, segment ->
            val timing = timings.getOrNull(si)
            if (timing != null) {
                TiltSegmentRow(
                    segment = segment,
                    clock = clock,
                    timing = timing,
                    fontSp = finalSp,
                    normalColor = normalColor,
                    tiltColor = tiltColor,
                    normalStyle = normalStyle,
                    tiltStyle = tiltStyle,
                )
            }
        }
    }
}

@Composable
private fun TiltSegmentRow(
    segment: TiltSegment,
    clock: State<Long>,
    timing: SegmentTiming,
    fontSp: Float,
    normalColor: Color,
    tiltColor: Color,
    normalStyle: TextStyle,
    tiltStyle: TextStyle,
) {
    // 上游 markShortLastLine：末段只有 1~2 字时放大 1.18 倍。
    val sizeSp = fontSp * if (segment.isShortLastLine) 1.18f else 1f
    val style = remember(segment.isTilt, sizeSp, normalStyle, tiltStyle) {
        val base = if (segment.isTilt) tiltStyle else normalStyle
        base.copy(fontSize = sizeSp.sp, lineHeight = (sizeSp * if (segment.isTilt) 1.25f else 1.35f).sp)
    }
    val color = if (segment.isTilt) tiltColor else normalColor
    val chars = remember(segment.text) { splitCodePoints(segment.text) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val yOffsetPx = with(density) { (sizeSp / 6f).dp.toPx() }
    val visibleFromMs = timing.startMs - 250L

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val elapsed = clock.value - visibleFromMs
                val duration = if (segment.isTilt) 600f else 550f
                val eased = TILT_EASE.transform((elapsed / duration).coerceIn(0f, 1f))
                // 普通段 y 20→0；斜体段 y 24→0 + scale .92→1。
                translationY = (if (segment.isTilt) 24f else 20f).dp.toPx() * (1f - eased)
                val s = if (segment.isTilt) 0.92f + 0.08f * eased else 1f
                scaleX = s
                scaleY = s
                alpha = eased
            },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        var visualIndex = 0
        chars.forEach { ch ->
            if (ch.isBlank()) {
                Text(
                    text = "\u00A0",
                    style = style,
                    color = Color.Transparent,
                    maxLines = 1,
                    softWrap = false,
                )
            } else {
                val ci = visualIndex
                val stagger = if (ci % 2 == 0) -1f else 1f
                TiltChar(
                    char = ch,
                    style = style,
                    color = color,
                    clock = clock,
                    visibleFromMs = visibleFromMs,
                    delayMs = ci * (if (segment.isTilt) 50L else 40L),
                    yOffsetPx = if (segment.isTilt) yOffsetPx else 0f,
                    pulseBoost = if (segment.isTilt) 0.18f else 0.15f,
                    charStartMs = timing.charStarts.getOrElse(ci) { timing.startMs },
                    charEndMs = timing.charEnds.getOrElse(ci) { timing.endMs },
                    staggerSign = stagger,
                )
                visualIndex++
            }
        }
    }
}

@Composable
private fun TiltChar(
    char: String,
    style: TextStyle,
    color: Color,
    clock: State<Long>,
    visibleFromMs: Long,
    delayMs: Long,
    yOffsetPx: Float,
    pulseBoost: Float,
    charStartMs: Long,
    charEndMs: Long,
    staggerSign: Float,
) {
    Text(
        text = char,
        style = style,
        color = color,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.graphicsLayer {
            val now = clock.value
            val elapsed = now - visibleFromMs - delayMs
            val eased = TILT_EASE.transform((elapsed / 500f).coerceIn(0f, 1f))
            alpha = eased
            translationY = if (yOffsetPx > 0f) staggerSign * yOffsetPx * (2f - eased) else 0f

            val pulse = charPulse(now, charStartMs, charEndMs)
            val s = 1f + pulse * pulseBoost
            scaleX = s
            scaleY = s
        },
    )
}

/**
 * 上游 `getCharPulseIntensity`：单字时长夹在 0.2~0.9s，唱完有 1.2×duration 的余晖，
 * 余晖结束仍留 0.25 的底。
 */
private fun charPulse(now: Long, charStartMs: Long, charEndMs: Long): Float {
    val raw = ((charEndMs - charStartMs) / 1000f).coerceAtLeast(0.05f)
    val duration = raw.coerceIn(0.2f, 0.9f)
    val elapsed = (now - charStartMs) / 1000f
    if (elapsed < 0f) return 0f
    if (elapsed <= duration) return sin(elapsed / duration * PI.toFloat())
    val after = elapsed - duration
    val ramp = duration * 1.2f
    if (after >= ramp) return 0.25f
    return 0.25f * (after / ramp)
}

private fun splitCodePoints(text: String): List<String> {
    val out = ArrayList<String>(text.length)
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        out += String(Character.toChars(cp))
        i += Character.charCount(cp)
    }
    return out
}

/**
 * 段的时间轴：按上游 `buildCharTimings`。
 *
 * 先取与该段字符区间相交的词；每个词把自身时长均分给它的非空格字符。
 * 字符数对不上（分词/空白差异）时退化为把段时长均分给每个非空格字符。
 */
private fun buildSegmentData(
    line: ParsedLyricLine,
    segments: List<TiltSegment>,
): List<SegmentTiming> {
    val wordOffsets = ArrayList<Int>(line.words.size)
    var acc = 0
    for (word in line.words) {
        wordOffsets += acc
        acc += word.text.length
    }
    return segments.map { seg ->
        val segEnd = seg.charOffset + seg.text.length
        val intersecting = line.words.indices.filter { i ->
            val ws = wordOffsets[i]
            val we = ws + line.words[i].text.length
            we > seg.charOffset && ws < segEnd
        }
        val segStart = intersecting.firstOrNull()?.let { line.words[it].startMs } ?: line.startMs
        val segEndTime = intersecting.lastOrNull()?.let { line.words[it].endMs } ?: line.endMs

        val nonSpaceCount = seg.text.count { !it.isWhitespace() }
        val starts = ArrayList<Long>(nonSpaceCount)
        val ends = ArrayList<Long>(nonSpaceCount)
        for (wi in intersecting) {
            val word = line.words[wi]
            val chars = splitCodePoints(word.text).filter { !it.isBlank() }
            if (chars.isEmpty()) continue
            val duration = max(word.endMs - word.startMs, 50L)
            chars.forEachIndexed { i, _ ->
                starts += word.startMs + duration * i / chars.size
                ends += word.startMs + duration * (i + 1) / chars.size
            }
        }

        if (starts.size != nonSpaceCount || starts.isEmpty()) {
            starts.clear()
            ends.clear()
            val span = max(segEndTime - segStart, 100L)
            val n = nonSpaceCount.coerceAtLeast(1)
            repeat(n) { i ->
                starts += segStart + span * i / n
                ends += segStart + span * (i + 1) / n
            }
        }
        SegmentTiming(segStart, segEndTime, starts.toLongArray(), ends.toLongArray())
    }
}

/**
 * 上游 `buildTiltLayout`：确定段数 → 断句 → 随机挑斜体段 → 测量宽度 → 溢出时重切或缩放。
 */
@Suppress("LongParameterList")
private fun buildTiltLayout(
    fullText: String,
    seedSeconds: Double,
    splitProbability: Float,
    tiltStyleProbability: Float,
    widthPx: Int,
    basePx: Float,
    measure: (String, TextStyle) -> Float,
    normalStyle: TextStyle,
    tiltStyle: TextStyle,
): TiltLayout {
    val trimmed = fullText.trim()
    val isEllipsisOnly = Regex("^[\\s.…·。]+$").matches(trimmed)
    val available = widthPx.toFloat()

    fun makeSegments(count: Int): List<TiltSegment> {
        val texts = if (isEllipsisOnly) listOf(fullText) else SentenceSplitter.splitIntoSentences(fullText, count)
        var offset = 0
        return texts.map { raw ->
            val lead = raw.length - raw.trimStart().length
            val seg = TiltSegment(
                text = raw.trim(),
                isTilt = false,
                isShortLastLine = false,
                charOffset = offset + lead,
            )
            offset += raw.length
            seg
        }
    }

    fun pickTilt(segments: List<TiltSegment>, seedOffset: Int, probability: Float): List<TiltSegment> {
        val candidates = segments.indices.filter { i ->
            LyricStyleMath.tiltRandom(seedSeconds, seedOffset + i) < probability
        }
        if (candidates.isEmpty()) return segments
        val pick = candidates[
            floor(LyricStyleMath.tiltRandom(seedSeconds, 200) * candidates.size)
                .toInt().coerceIn(0, candidates.lastIndex)
        ]
        return segments.mapIndexed { i, seg -> if (i == pick) seg.copy(isTilt = true) else seg }
    }

    fun markShortLast(segments: List<TiltSegment>): List<TiltSegment> {
        if (segments.size < 2) return segments
        val last = segments.last()
        if (last.isTilt || last.text.trim().length > 2) return segments
        val prev = segments[segments.size - 2]
        if (last.text.trim().length * 2 <= prev.text.length) {
            return segments.dropLast(1) + last.copy(isShortLastLine = true)
        }
        return segments
    }

    fun widthOf(seg: TiltSegment): Float = measure(seg.text, if (seg.isTilt) tiltStyle else normalStyle)

    val count = if (isEllipsisOnly) 1 else {
        LyricStyleMath.determineTiltLineCount(trimmed.length, seedSeconds, splitProbability)
    }
    var segments = markShortLast(pickTilt(makeSegments(count), 100, tiltStyleProbability))
    var scale = 1f

    val widest = segments.maxOfOrNull { widthOf(it) } ?: 0f
    val overflow = if (available > 0f) widest / available else 0f
    if (overflow > 1f) {
        if (overflow >= RESPLIT_THRESHOLD) {
            val targetWidth = available * (RESPLIT_THRESHOLD - 0.15f)
            val totalWidth = measure(fullText, normalStyle)
            val extra = min(4, max(segments.size + 1, ceil(totalWidth / targetWidth).toInt()))
            if (extra > segments.size) {
                val re = makeSegments(extra)
                val rePicked = if (LyricStyleMath.tiltRandom(seedSeconds, 300) < tiltStyleProbability) {
                    val idx = floor(LyricStyleMath.tiltRandom(seedSeconds, 301) * re.size)
                        .toInt().coerceIn(0, re.lastIndex)
                    re.mapIndexed { i, seg -> if (i == idx) seg.copy(isTilt = true) else seg }
                } else {
                    re
                }
                segments = markShortLast(rePicked)
                val reWidest = segments.maxOfOrNull { widthOf(it) } ?: 0f
                if (reWidest > available) scale = max(SCALE_FLOOR, available / reWidest)
            } else {
                scale = max(SCALE_FLOOR, available / widest)
            }
        } else {
            scale = max(SCALE_FLOOR, available / widest)
        }
    }

    return TiltLayout(segments = segments, fontPx = basePx * scale)
}

private const val RESPLIT_THRESHOLD = 1.6f
private const val SCALE_FLOOR = 0.5f
