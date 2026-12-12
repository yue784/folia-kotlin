package dev.folia.domain.lyrics.style

import dev.folia.domain.model.AnimationIntensity
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 上游 `classic/Visualizer.tsx` 与 `glowWordOverlap.ts` 的纯数学部分：
 * 确定性随机、词位/旋转/缩放、词间距、换行与对齐。全部只依赖传入的宽度与字号，
 * 因此可以脱离 Compose 做 JVM 单测。
 *
 * 单位：长度统一 px，角度统一度。上游用「秒」作种子（`activeLine.startTime`），这里保持同样单位。
 */
object LyricStyleMath {

    const val GLOW_WORD_ACTIVE_SCALE = 1.4f
    const val GLOW_WORD_LINE_HEIGHT = 1.22f
    private const val GLYPH_HEIGHT_EM = 1f
    private const val PASSED_TURN_SAMPLES = 8
    private const val REM_PX = 16f

    /** 上游 classic 的确定性随机：`frac(sin(seed + wordIndex + offset) * 10000)`。 */
    fun classicRandom(seedSeconds: Double, wordIndex: Int, offset: Int): Float {
        val x = sin(seedSeconds + wordIndex + offset) * 10000.0
        return (x - floor(x)).toFloat()
    }

    /** 上游 tilt 的确定性随机：`frac(sin(seed * 1000 + offset) * 10000)`。 */
    fun tiltRandom(seedSeconds: Double, offset: Int): Float {
        val x = sin(seedSeconds * 1000.0 + offset) * 10000.0
        return (x - floor(x)).toFloat()
    }

    /**
     * 上游 tilt `determineLineCount`：按字数取对数，乘以 0.7~1.3 的抖动与断行概率，
     * 落在四个阈值区间里决定 1~4 行。
     */
    fun determineTiltLineCount(charCount: Int, seedSeconds: Double, splitProbability: Float): Int {
        val normalized = Math.log(charCount + 4.0) / Math.log(20.0 + 4.0)
        val jitter = tiltRandom(seedSeconds, 1) * 0.6f + 0.7f
        val score = normalized * jitter * splitProbability
        return when {
            score < 0.45 -> 1
            score < 1.05 -> 2
            score < 1.7 -> 3
            else -> 4
        }
    }

    // ---- 词绘制范围（交给 avoidOverlap 用）----

    data class Reach(val halfWidth: Float, val halfHeight: Float)

    private fun reachAt(width: Float, glyphHeight: Float, scale: Float, rotateDeg: Float): Reach {
        val radians = rotateDeg * Math.PI / 180.0
        val cosA = abs(cos(radians)).toFloat()
        val sinA = abs(sin(radians)).toFloat()
        return Reach(
            halfWidth = scale * (width * cosA + glyphHeight * sinA) / 2f,
            halfHeight = scale * (glyphHeight * cosA + width * sinA) / 2f,
        )
    }

    /** active（scale × 1.4）与 passed 的慢转全程里最宽的包围盒。 */
    fun glowWordReach(width: Float, fontPx: Float, scale: Float, rotate: Float, passedRotate: Float): Reach {
        val glyphHeight = fontPx * GLYPH_HEIGHT_EM
        val active = reachAt(width, glyphHeight, scale * GLOW_WORD_ACTIVE_SCALE, rotate)
        var halfWidth = active.halfWidth
        var halfHeight = active.halfHeight
        for (step in 0..PASSED_TURN_SAMPLES) {
            val passed = reachAt(
                width,
                glyphHeight,
                scale,
                rotate + passedRotate * step / PASSED_TURN_SAMPLES,
            )
            halfWidth = max(halfWidth, passed.halfWidth)
            halfHeight = max(halfHeight, passed.halfHeight)
        }
        return Reach(halfWidth, halfHeight)
    }

    private fun pairGap(
        firstWidth: Float,
        first: ClassicWordPose,
        secondWidth: Float,
        second: ClassicWordPose,
        fontPx: Float,
        rtl: Boolean,
    ): Float {
        val firstReach = glowWordReach(firstWidth, fontPx, first.scale, first.rotate, first.passedRotate)
        val secondReach = glowWordReach(secondWidth, fontPx, second.scale, second.rotate, second.passedRotate)
        val toward = if (rtl) second.offsetX - first.offsetX else first.offsetX - second.offsetX
        return (firstReach.halfWidth - firstWidth / 2f) +
            (secondReach.halfWidth - secondWidth / 2f) +
            toward
    }

    private fun overflowVertical(
        width: Float,
        fontPx: Float,
        pose: ClassicWordPose,
    ): Pair<Float, Float> {
        val reach = glowWordReach(width, fontPx, pose.scale, pose.rotate, pose.passedRotate)
        val overHeight = reach.halfHeight - fontPx * GLOW_WORD_LINE_HEIGHT / 2f
        return max(0f, overHeight - pose.offsetY) to max(0f, overHeight + pose.offsetY)
    }

    // ---- classic 布局 ----

    enum class Justify { START, CENTER, END, SPACE_AROUND, SPACE_BETWEEN }

    enum class CrossAlign { START, CENTER, END }

    /** 一个词的变换参数（对应上游 `WordLayoutConfig` 的 x/y/rotate/scale/passedRotate）。 */
    data class ClassicWordPose(
        val offsetX: Float,
        val offsetY: Float,
        val rotate: Float,
        val scale: Float,
        val passedRotate: Float,
    )

    /**
     * 一个词在行里的最终落位。
     *
     * `baseX / baseY` 是 flex 排版给出的盒位置（相对歌词区内容框的左上角），
     * `pose` 里的 `offsetX / offsetY` 是上游 `config.x / config.y`——**相对盒位置的抖动**，
     * 不是绝对坐标：它由 `transform: translate()` 叠加，不占排版空间。
     */
    data class ClassicWordLayout(
        val text: String,
        val widthPx: Float,
        val baseX: Float,
        val baseY: Float,
        val pose: ClassicWordPose,
        val marginEndPx: Float,
        val rowIndex: Int = 0,
    )

    data class ClassicLineLayout(
        val words: List<ClassicWordLayout>,
        val justify: Justify,
        val align: CrossAlign,
        val perspective: Int,
        val contentWidthPx: Float,
        val contentHeightPx: Float,
        val lineHeightPx: Float,
        /** 换行时两行之间补的净空（上游 `lineConfig.rowGap`，由词画出来的上下伸展量取最大值）。 */
        val rowGapPx: Float = 0f,
        /** 所有词排成一行时的总宽（含词间距），用来判断「要不要为了不折行而收字号」。 */
        val singleRowWidthPx: Float = 0f,
    )

    /**
     * 逐条照搬上游 `wordConfigs` 的构造：
     *  - `intensity` 决定随机散布（calm 0 / normal 20 / chaotic 60）与旋转幅度（0 / 5 / 30）；
     *  - 非 legacy 布局按「两侧放大后的溢出 + 偏移差 + 0.05em 缝」算词间距；
     *  - `avoidOverlap` 再用旋转包围盒把间距撑到两词刚好不碰。
     *
     * @param widths 每个词的排版宽度（px），顺序与 [texts] 一致。
     * @param containerWidthPx 歌词区可用宽度，用于换行与 justify。
     */
    @Suppress("LongParameterList")
    fun buildClassicLine(
        texts: List<String>,
        widths: List<Float>,
        seedSeconds: Double,
        intensity: AnimationIntensity,
        fontPx: Float,
        containerWidthPx: Float,
        rotationEnabled: Boolean,
        wordSpacing: Float,
        legacyLayout: Boolean,
        avoidOverlap: Boolean,
        rtl: Boolean,
        isInterlude: Boolean,
        poseScale: Float = 1f,
    ): ClassicLineLayout {
        val isChaotic = intensity == AnimationIntensity.CHAOTIC
        val isCalm = intensity == AnimationIntensity.CALM
        // 上游的散布是无单位 px（20 / 60），在桌面 72px 字号下调出来的。这里按 `poseScale`
        // 等比缩到当前字号，桌面（字号撞到 4.5rem 上限）时它正好是 1，与源码逐像素一致。
        val baseSpread = (if (isChaotic) 60f else if (isCalm) 0f else 20f) * poseScale
        val baseRotate = if (isChaotic) 30f else if (isCalm) 0f else 5f

        val justify = when {
            isInterlude || isCalm -> Justify.CENTER
            else -> {
                val options = listOf(
                    Justify.START,
                    Justify.CENTER,
                    Justify.END,
                    Justify.SPACE_AROUND,
                    Justify.SPACE_BETWEEN,
                )
                options[floor(seedSeconds % options.size).toInt().coerceIn(0, options.lastIndex)]
            }
        }
        val align = when {
            isCalm -> CrossAlign.CENTER
            else -> {
                val options = listOf(CrossAlign.START, CrossAlign.CENTER, CrossAlign.END)
                options[floor(seedSeconds * 2 % options.size).toInt().coerceIn(0, options.lastIndex)]
            }
        }
        val perspective = if (isChaotic) (500 + (seedSeconds % 500)).toInt() else 1000

        fun poseAt(index: Int): ClassicWordPose {
            val r = { offset: Int -> classicRandom(seedSeconds, index, offset) }
            if (isInterlude) {
                return ClassicWordPose(
                    offsetX = 0f,
                    offsetY = (r(2) - 0.5f) * 15f * poseScale,
                    rotate = 0f,
                    scale = 1.5f,
                    passedRotate = 0f,
                )
            }
            val scale = if (isChaotic) 0.8f + r(4) * 0.6f else 1.1f + r(4) * 0.2f
            return ClassicWordPose(
                offsetX = (r(1) - 0.5f) * baseSpread * 2f,
                offsetY = (r(2) - 0.5f) * baseSpread * 2f,
                rotate = if (rotationEnabled) (r(3) - 0.5f) * baseRotate * 2f else 0f,
                scale = scale,
                passedRotate = if (rotationEnabled) (r(8) - 0.5f) * 45f else 0f,
            )
        }

        val poses = texts.indices.map { poseAt(it) }

        // 词间距（margin-inline-end）。legacy 布局固定 0.8rem；非 legacy 走溢出公式。
        val margins = FloatArray(texts.size)
        var rowReachTop = 0f
        var rowReachBottom = 0f
        for (i in texts.indices) {
            if (isInterlude) {
                margins[i] = 3f * REM_PX
                continue
            }
            if (legacyLayout) {
                margins[i] = if (isChaotic) {
                    classicRandom(seedSeconds, i, 5) * 1.5f * REM_PX
                } else {
                    0.8f * REM_PX
                }
                continue
            }
            val w = widths.getOrElse(i) { 0f }
            val s = poses[i].scale * GLOW_WORD_ACTIVE_SCALE
            val halfOverflow = w * (s - 1f) / 2f
            var nextScale = 1f
            var nextX = 0f
            var nextW = 0f
            if (i + 1 < texts.size) {
                nextScale = poses[i + 1].scale * GLOW_WORD_ACTIVE_SCALE
                nextX = poses[i + 1].offsetX
                nextW = widths.getOrElse(i + 1) { 0f }
            }
            val nextHalfOverflow = nextW * (nextScale - 1f) / 2f
            val gap = 0.05f * fontPx
            val xDiff = if (rtl) nextX - poses[i].offsetX else poses[i].offsetX - nextX
            val calculated = (halfOverflow + nextHalfOverflow + xDiff + gap) * wordSpacing
            val minMargin = (if (isChaotic) 0.08f else 0.12f) * fontPx * wordSpacing
            var finalMargin = max(minMargin, calculated)
            if (avoidOverlap && i + 1 < texts.size) {
                finalMargin = max(
                    finalMargin,
                    pairGap(w, poses[i], nextW, poses[i + 1], fontPx, rtl) + gap,
                )
            }
            // 行距用的上下伸展量：上游只在 avoidOverlap 下算，但换行时它同样决定行间距。
            val (top, bottom) = overflowVertical(w, fontPx, poses[i])
            rowReachTop = max(rowReachTop, top)
            rowReachBottom = max(rowReachBottom, bottom)
            margins[i] = finalMargin
        }

        // 换行：上游是 `flex-wrap`，一个词连同它的 margin-inline-end 放不进本行剩余宽度就换行。
        val lineHeight = fontPx * GLOW_WORD_LINE_HEIGHT
        val rows = ArrayList<MutableList<Int>>()
        var current = ArrayList<Int>()
        var cursor = 0f
        for (i in texts.indices) {
            val outer = widths.getOrElse(i) { 0f } + margins[i]
            if (current.isNotEmpty() && cursor + outer > containerWidthPx) {
                rows += current
                current = ArrayList()
                cursor = 0f
            }
            current += i
            cursor += outer
        }
        if (current.isNotEmpty()) rows += current

        // 上游只在 avoidOverlap 下补行距；但换行时放大 1.4 倍的词本来就会压到上一行，
        // 而单行时这个值是 0，所以对上游的单行观感没有任何影响。
        val rowGap = rowReachTop + rowReachBottom
        val placed = arrayOfNulls<ClassicWordLayout>(texts.size)
        var y = 0f
        rows.forEachIndexed { rowIndex, row ->
            // flex 行宽 = 各词外框之和；行尾的 margin 也占位（CSS 就是这么算剩余空间的）。
            val rowOuter = row.sumOf { (widths.getOrElse(it) { 0f } + margins[it]).toDouble() }.toFloat()
            val free = max(0f, containerWidthPx - rowOuter)
            val gap = when (justify) {
                Justify.SPACE_BETWEEN -> if (row.size > 1) free / (row.size - 1) else 0f
                Justify.SPACE_AROUND -> free / row.size
                else -> 0f
            }
            var x = when (justify) {
                Justify.START -> 0f
                Justify.CENTER -> free / 2f
                Justify.END -> free
                Justify.SPACE_AROUND -> gap / 2f
                Justify.SPACE_BETWEEN -> 0f
            }
            for (index in row) {
                val w = widths.getOrElse(index) { 0f }
                // RTL 的流向是右到左：先按 LTR 排好，再对内容宽度镜像一次，`justify-start` 就落到右边。
                val boxX = if (rtl) containerWidthPx - x - w else x
                placed[index] = ClassicWordLayout(
                    text = texts[index],
                    widthPx = w,
                    baseX = boxX,
                    baseY = y,
                    pose = poses[index],
                    marginEndPx = margins[index],
                    rowIndex = rowIndex,
                )
                x += w + margins[index] + gap
            }
            y += lineHeight + rowGap
        }

        val contentWidth = rows.maxOfOrNull { row ->
            row.sumOf { widths.getOrElse(it) { 0f }.toDouble() }.toFloat() +
                row.dropLast(1).sumOf { margins[it].toDouble() }.toFloat()
        } ?: 0f

        return ClassicLineLayout(
            words = placed.filterNotNull(),
            justify = justify,
            align = align,
            perspective = perspective,
            contentWidthPx = contentWidth,
            // 末行之后没有 rowGap，去掉多算的那一份。
            contentHeightPx = if (rows.isEmpty()) 0f else y - rowGap,
            lineHeightPx = lineHeight,
            rowGapPx = rowGap,
            singleRowWidthPx = texts.indices.sumOf { (widths.getOrElse(it) { 0f } + margins[it]).toDouble() }.toFloat(),
        )
    }

    // ---- classic 逐词三态（上游 `GlowWord` + `glowWordVariants`）----

    /** 上游 `renderProfile.wordLookahead`：normal 档 150ms。 */
    const val GLOW_WORD_LOOKAHEAD_MS = 150L

    /**
     * 上游 `wordGlow.ts` 的发光包络（classic / partita 共用的那层 halo）。
     *
     * 它是一条独立于文字本身的强度曲线：
     *  - waiting：0（上游把 halo 预先放好但 opacity 0）；
     *  - active：`times [0, 0.9, 1]` + `peaks [0, 1, 1]`——前 10% 冲到 1，之后一直保持；
     *  - passed：0.9s 内从 1 淡回 0（instant 档 0.12s、fast 档 0.22s，这里只做 normal）。
     *
     * 返回 0..1，乘到 `Shadow` 的 alpha 上即可。此前这里是一条常量，导致唱过的词一直亮着。
     */
    fun glowAlpha(
        nowMs: Long,
        startMs: Long,
        endMs: Long,
        lookaheadMs: Long = GLOW_WORD_LOOKAHEAD_MS,
        passedFadeMs: Float = 900f,
    ): Float {
        val activeStart = startMs - lookaheadMs
        if (nowMs < activeStart) return 0f
        val duration = (endMs - startMs).coerceAtLeast(1L).toFloat()
        if (nowMs <= endMs) {
            // 峰值出现在 10% 处（`times [0, 0.9, 1]` 的三段关键帧在 0.1 处到达 1）。
            val rise = (duration * 0.1f).coerceAtLeast(1f)
            return ((nowMs - activeStart) / rise).coerceIn(0f, 1f)
        }
        val fade = ((nowMs - endMs) / passedFadeMs).coerceIn(0f, 1f)
        return 1f - fade
    }

    /** 一帧里某个词的绘制参数，全部相对它的排版盒（`baseX / baseY`）。 */
    data class ClassicWordFrame(
        val alpha: Float,
        val scale: Float,
        val translationX: Float,
        val translationY: Float,
        val rotate: Float,
        val blurPx: Float,
        /** 0 = baseColor，1 = activeColor。 */
        val activeMix: Float,
    )

    /** framer 默认缓动 `[0.25, 0.1, 0.25, 1]`（CSS `ease`）。 */
    fun cssEase(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        // 三次贝塞尔 (0.25,0.1)-(0.25,1)：用牛顿法反解 x→t 后再取 y。
        var u = x
        repeat(4) {
            val x1 = 3f * 0.25f * u * (1 - u) * (1 - u) + 3f * 0.25f * u * u * (1 - u) + u * u * u
            val dx = 3f * 0.25f * (1 - u) * (1 - u) + 6f * (0.25f - 0.25f) * u * (1 - u) + 3f * (1f - 0.25f) * u * u
            if (abs(dx) < 1e-4f) return@repeat
            u = (u - (x1 - x) / dx).coerceIn(0f, 1f)
        }
        return 3f * 0.1f * u * (1 - u) * (1 - u) + 3f * 1f * u * u * (1 - u) + u * u * u
    }

    /**
     * 上游 spring `stiffness 200 / damping 20 / mass 1` 的解析解（欠阻尼，会轻微过冲）。
     * 返回 0..>1 的落位进度，直接拿来做 waiting → active 的插值。
     */
    fun springProgress(elapsedMs: Long): Float {
        if (elapsedMs <= 0L) return 0f
        val t = elapsedMs / 1000f
        val stiffness = 200f
        val damping = 20f
        val mass = 1f
        val w0 = sqrt(stiffness / mass)
        val zeta = damping / (2f * sqrt(stiffness * mass))
        if (zeta >= 1f) return 1f - exp(-w0 * t) * (1f + w0 * t)
        val wd = w0 * sqrt(1f - zeta * zeta)
        return 1f - exp(-zeta * w0 * t) * (cos(wd * t) + (zeta * w0 / wd) * sin(wd * t))
    }

    /**
     * 逐词三态。上游 `glowWordVariants`：
     *  - waiting：`opacity 0 / scale .5 / x = config.x + sin(config.y)*100 / y = config.y + cos(config.x)*50 / rotate +20°`；
     *  - active：spring 回到 `config`，`scale = config.scale * 1.4`，`opacity` 100ms 到 1；
     *  - passed：`opacity .82`（chaotic .9），`scale` 500ms 回到 `config.scale`，
     *    `rotate` 用 5s 线性加上 `config.passedRotate`。
     *
     * 注意 waiting 的 `sin(config.y)`：上游把 px 当弧度直接喂给 `Math.sin`，这里照抄，不做「修正」。
     */
    @Suppress("LongParameterList")
    fun classicWordFrame(
        pose: ClassicWordPose,
        nowMs: Long,
        startMs: Long,
        endMs: Long,
        rotationEnabled: Boolean,
        passedAlpha: Float,
        lookaheadMs: Long = GLOW_WORD_LOOKAHEAD_MS,
        poseScale: Float = 1f,
    ): ClassicWordFrame {
        // 100 / 50 同样是上游在 72px 字号下的量，按 `poseScale` 等比缩。
        val waitX = pose.offsetX + sin(pose.offsetY.toDouble()).toFloat() * 100f * poseScale
        val waitY = pose.offsetY + cos(pose.offsetX.toDouble()).toFloat() * 50f * poseScale
        val waitRotate = if (rotationEnabled) pose.rotate + 20f else 0f
        val activeStart = startMs - lookaheadMs

        if (nowMs < activeStart) {
            return ClassicWordFrame(
                alpha = 0f,
                scale = 0.5f,
                translationX = waitX,
                translationY = waitY,
                rotate = waitRotate,
                blurPx = 10f,
                activeMix = 0f,
            )
        }

        if (nowMs <= endMs) {
            val t = nowMs - activeStart
            val p = springProgress(t)
            val duration = (endMs - startMs).coerceAtLeast(1L)
            return ClassicWordFrame(
                alpha = (t / 100f).coerceIn(0f, 1f),
                scale = lerp(0.5f, pose.scale * GLOW_WORD_ACTIVE_SCALE, p),
                translationX = lerp(waitX, pose.offsetX, p),
                translationY = lerp(waitY, pose.offsetY, p),
                rotate = lerp(waitRotate, pose.rotate, p),
                blurPx = 10f * (1f - (t / 200f).coerceIn(0f, 1f)),
                activeMix = (t.toFloat() / duration).coerceIn(0f, 1f),
            )
        }

        // passed：从弹簧在行尾停下的位置继续，而不是假设它已经落位。
        val settled = springProgress(endMs - activeStart)
        val fromScale = lerp(0.5f, pose.scale * GLOW_WORD_ACTIVE_SCALE, settled)
        val fromX = lerp(waitX, pose.offsetX, settled)
        val fromY = lerp(waitY, pose.offsetY, settled)
        val fromRotate = lerp(waitRotate, pose.rotate, settled)
        val tp = nowMs - endMs
        val e = cssEase((tp / 500f).coerceIn(0f, 1f))
        return ClassicWordFrame(
            alpha = lerp(1f, passedAlpha, e),
            scale = lerp(fromScale, pose.scale, e),
            translationX = lerp(fromX, pose.offsetX, e),
            translationY = lerp(fromY, pose.offsetY, e),
            rotate = fromRotate + pose.passedRotate * (tp / 5000f).coerceIn(0f, 1f),
            blurPx = 0f,
            activeMix = 1f - cssEase((tp / 800f).coerceIn(0f, 1f)),
        )
    }

    fun lerp(from: Float, to: Float, t: Float): Float = from + (to - from) * t

    /** 上游 `getGlowWordLineContainerMotion` 的行容器位移：呼吸浮动，周期与幅度按强度取。 */
    fun breathingFloat(intensity: AnimationIntensity, multiplier: Float): BreathingSpec? {
        if (multiplier <= 0f) return null
        val (distance, duration) = when (intensity) {
            AnimationIntensity.CALM -> 10f to 8_500
            AnimationIntensity.NORMAL -> 14f to 7_000
            AnimationIntensity.CHAOTIC -> 18f to 5_800
        }
        return BreathingSpec(distance * multiplier, duration, multiplier)
    }

    data class BreathingSpec(val distancePx: Float, val durationMs: Int, val multiplier: Float)
}
