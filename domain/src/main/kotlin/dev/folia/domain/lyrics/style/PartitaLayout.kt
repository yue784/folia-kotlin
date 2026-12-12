package dev.folia.domain.lyrics.style

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyricWord
import dev.folia.domain.model.AnimationIntensity
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 上游 `components/visualizer/partita/partitaLayout.ts`（云阶）的纯逻辑部分。
 *
 * 云阶和流光共用同一套 `GlowWord` 三态（见 [LyricStyleMath.classicWordFrame]），差别只在**排版**：
 * 流光把整行当一条流水，云阶先把整行切成若干块（chunk），再把块竖着码成一列、左右交错。
 *
 * 一个 chunk 就是一个「阶梯」：`x` 左右交错 ±stagger、`y` 按行序轻微扇形展开、`scale` 0.8~1.7。
 *
 * 单位：长度 px，角度度，种子秒。`poseScale` 把上游按桌面 72px 字号调的绝对值等比缩到手机字号，
 * 桌面撞到 4.5rem 上限时它正好是 1，与源码逐像素一致。
 */
object PartitaLayout {

    /** 上游 `buildSequentialColumns` 的 `baseRowHeight`（CSS px）。 */
    private const val BASE_ROW_HEIGHT = 100f

    /** 上游 `availableHeight = windowHeight * 0.65`。 */
    private const val AVAILABLE_HEIGHT_RATIO = 0.65f

    /** 上游 `PARTITA_WORD_LAYOUT_STYLE.marginInlineEnd`：两个词之间最小间距（0.8rem）。 */
    const val WORD_GAP_REM_PX = 12.8f

    /** 上游 `PartitaChunk` 的 `padding: '0.2rem 0.5rem'`。 */
    const val CHUNK_PAD_Y_PX = 3.2f
    const val CHUNK_PAD_X_PX = 8f

    /** chunk 之间的垂直间距（0.6rem；chaotic 0.4rem）。 */
    const val CHUNK_GAP_REM_PX = 9.6f
    const val CHUNK_GAP_CHAOTIC_PX = 6.4f

    /** 上游 waiting 态从引导线一侧滑入的额外位移。 */
    const val ENTRY_SLIDE_PX = 40f

    /** 上游 waiting 态的行缩放。 */
    const val CHUNK_WAITING_SCALE = 0.85f

    /** 一个词在 chunk 内的落位。`pose` 里的偏移是相对**排版位置**的抖动，不是绝对坐标。 */
    data class PartitaWord(
        val word: ParsedLyricWord,
        val text: String,
        val pose: LyricStyleMath.ClassicWordPose,
    )

    /**
     * 一个 chunk（阶梯）。
     *
     * `offsetX / offsetY` 对应上游 `config.x / config.y`：整个块的**位移**，不占排版空间；
     * 块本身在列里按顺序竖排，间距是 [gapBelowPx]。
     */
    data class PartitaChunk(
        val words: List<PartitaWord>,
        val offsetX: Float,
        val offsetY: Float,
        val rotate: Float,
        val scale: Float,
        val passedRotate: Float,
        val rowIndex: Int,
        /** 引导线在块的左侧（偶数行）还是右侧（奇数行）。 */
        val guideLeft: Boolean,
        val gapBelowPx: Float,
    ) {
        /** waiting 态额外朝引导线一侧退开的位移。 */
        val entrySlidePx: Float get() = if (guideLeft) -ENTRY_SLIDE_PX else ENTRY_SLIDE_PX
    }

    data class PartitaLineLayout(
        val chunks: List<PartitaChunk>,
        val perspective: Int,
        val totalGraphemes: Int,
    ) {
        /** 整个块列的高度（含块间距），用来判断要不要收字号。 */
        val contentHeightPx: Float
            get() = chunks.sumOf { (it.gapBelowPx + CHUNK_PAD_Y_PX * 2).toDouble() }.toFloat()
    }

    /**
     * 上游 `totalGraphemes`：`max(整行去空白的字素数, 词数, 1)`。
     *
     * 它决定字号要不要降一档（>40 字 ×0.8），与排版无关，所以先单独算一次。
     */
    fun lineGraphemeCount(line: ParsedLyricLine): Int = max(
        max(SemanticLayout.splitGraphemes(line.text.filterNot { it.isWhitespace() }).size, line.words.size),
        1,
    )

    /** 上游 `getTargetColumnCount`（当前版本只排一列，保留以对齐源码语义）。 */
    fun targetColumnCount(totalGraphemes: Int, wordCount: Int): Int = when {
        wordCount <= 2 || totalGraphemes <= 5 -> 1
        totalGraphemes <= 10 -> 2
        totalGraphemes <= 16 -> 3
        totalGraphemes <= 24 -> 4
        else -> 5
    }

    /**
     * 上游 `buildSequentialColumns`：把一行切成块。
     *
     * 切法刻意不均匀——上游注释写着「perfectly even splitting looked too mechanical」，
     * 每块长度是 `round(avg + (rand-0.5)*avg)`，最后一块吃掉剩下的全部。
     */
    @Suppress("LongParameterList", "CyclomaticComplexMethod")
    fun buildLine(
        line: ParsedLyricLine,
        intensity: AnimationIntensity,
        /** 歌词区高度（与上游 `window.innerHeight` 同单位，CSS px ≈ dp）。 */
        areaHeight: Float,
        staggerMin: Float = 20f,
        staggerMax: Float = 100f,
        semantic: Boolean = true,
        poseScale: Float = 1f,
    ): PartitaLineLayout {
        val units = SemanticLayout.buildPostLyricLayoutUnits(line, semantic = semantic, sticky = true)
        if (units.isEmpty()) return PartitaLineLayout(emptyList(), 1000, 0)

        val isChaotic = intensity == AnimationIntensity.CHAOTIC
        val isCalm = intensity == AnimationIntensity.CALM
        val totalGraphemes = max(
            max(SemanticLayout.splitGraphemes(line.text.filterNot { it.isWhitespace() }).size, line.words.size),
            1,
        )

        // 上游：可用高度 = 窗口高 65%，每行按 100px 计。`baseRowHeight` 随字号等比缩，
        // 手机上行高变小，行数自然变多，才能在小屏上仍然「一块一块」看得出来。
        val baseRowHeight = BASE_ROW_HEIGHT * poseScale
        val targetRowCount = max(1, floor(areaHeight * AVAILABLE_HEIGHT_RATIO / baseRowHeight).toInt())
        val rowCount = min(units.size, targetRowCount)

        var seed = line.startMs / 1000.0
        fun random(): Float {
            val x = sin(seed) * 10000.0
            seed += 1.0
            return (x - floor(x)).toFloat()
        }

        // 切块长度：非末块在平均数附近抖，末块收尾。
        val chunkSizes = IntArray(rowCount)
        var remainingUnits = units.size
        var remainingChunks = rowCount
        var unitIndex = 0
        for (c in 0 until rowCount) {
            val isLast = c == rowCount - 1
            val avg = remainingUnits.toFloat() / remainingChunks
            var length = if (isLast) {
                remainingUnits
            } else {
                val maxLength = ceil(avg * 1.5).toInt()
                val rand = random()
                max(1, min(maxLength, (avg + (rand - 0.5f) * avg).roundToInt()))
            }
            length = max(1, min(length, remainingUnits - (remainingChunks - 1)))
            chunkSizes[c] = length
            unitIndex += length
            remainingUnits -= length
            remainingChunks -= 1
        }

        val staggerLo = min(staggerMin, staggerMax)
        val staggerHi = max(staggerMin, staggerMax)

        val chunks = ArrayList<PartitaChunk>(rowCount)
        var cursor = 0
        chunkSizes.forEachIndexed { rowIndex, size ->
            val chunkUnits = units.subList(cursor, cursor + size)
            cursor += size
            val displayWords = SemanticLayout.buildDisplayWords(chunkUnits)
            if (displayWords.isEmpty()) return@forEachIndexed

            // chaotic 时块的字数会参与放大（块越长越放大一点），calm 时不算。
            val graphemeCount = if (isChaotic) {
                SemanticLayout.splitGraphemes(
                    chunkUnits.joinToString("") { it.text }.filterNot { it.isWhitespace() },
                ).size
            } else {
                0
            }
            val rowBias = rowIndex - (rowCount - 1) / 2f
            val staggerLeft = rowIndex % 2 == 0

            // 交错是云阶的核心动作：块与块左右错开，读起来仍是一行。
            val magnitude = (staggerLo + random() * max(staggerHi - staggerLo, 0f)) * poseScale
            val staggerX = if (staggerLeft) -magnitude else magnitude
            val staggerScale = if (isCalm) 1f else 0.8f + random() * 0.9f

            val chunkScale = (if (isChaotic) 1f + min(graphemeCount * 0.01f, 0.05f) else 1f) * staggerScale
            val baseOffsetY = if (isCalm) 0f else rowBias * 2.5f * poseScale

            val wordPoses = buildWordPoses(displayWords, chunkScale, intensity, poseScale)
            chunks += PartitaChunk(
                words = displayWords.mapIndexed { i, word ->
                    PartitaWord(word, word.text, wordPoses[i])
                },
                offsetX = staggerX,
                offsetY = baseOffsetY,
                rotate = if (isChaotic) (if (staggerLeft) -3f else 3f) else 0f,
                scale = chunkScale,
                passedRotate = (if (rowIndex % 2 == 0) 1f else -1f) * (if (isChaotic) 6f else 3f),
                rowIndex = rowIndex,
                guideLeft = staggerLeft,
                // 块间距是 0.6rem（根字号），不随歌词字号缩——上游也是这样：字小的时候
                // 反而更需要这点缝，否则放大 1.4 倍的词会压到下一块。
                gapBelowPx = if (isChaotic) CHUNK_GAP_CHAOTIC_PX else CHUNK_GAP_REM_PX,
            )
        }

        return PartitaLineLayout(
            chunks = chunks,
            perspective = if (isChaotic) 720 else 1000,
            totalGraphemes = totalGraphemes,
        )
    }

    /**
     * 上游 `buildPartitaWordConfigs`：块内每个词自己的小抖动。
     *
     * 与流光的区别：这里的散布小得多（calm 0 / normal 6 / chaotic 15），因为块已经提供了主要动势；
     * 词的 `scale` 直接取块的 scale（块容器自己不缩放，只做 0.85 的入场）。
     */
    fun buildWordPoses(
        displayWords: List<ParsedLyricWord>,
        chunkScale: Float,
        intensity: AnimationIntensity,
        poseScale: Float = 1f,
    ): List<LyricStyleMath.ClassicWordPose> {
        if (displayWords.isEmpty()) return emptyList()
        val isCalm = intensity == AnimationIntensity.CALM
        val isChaotic = intensity == AnimationIntensity.CHAOTIC
        val spread = (if (isChaotic) 15f else if (isCalm) 0f else 6f) * poseScale
        val rotateAmount = if (isChaotic) 8f else if (isCalm) 0f else 3f
        val baseSeed = displayWords[0].startMs / 1000.0

        return displayWords.mapIndexed { index, _ ->
            val wordSeed = baseSeed + index * 7.13
            fun r(offset: Int): Float {
                val x = sin(wordSeed + offset) * 10000.0
                return (x - floor(x)).toFloat()
            }
            LyricStyleMath.ClassicWordPose(
                offsetX = (r(1) - 0.5f) * spread * 2f,
                offsetY = (r(2) - 0.5f) * spread * 2f,
                rotate = (r(3) - 0.5f) * rotateAmount * 2f,
                scale = chunkScale,
                passedRotate = (r(8) - 0.5f) * 20f,
            )
        }
    }

    /**
     * 上游 `partitaOverlap.ts` 的 `rowReach`：一个块里的词上下各伸出盒子多少，用来在
     * `avoidOverlap` 打开时把块间距撑到刚好不碰。
     *
     * 上游把 em 与 px 两部分分开算（字号由 CSS clamp 决定，写代码时拿不到），这里统一换成 px。
     */
    fun chunkReach(
        words: List<PartitaWord>,
        widthsPx: List<Float>,
        fontPx: Float,
        chunkRotate: Float,
    ): Pair<Float, Float> {
        var top = 0f
        var bottom = 0f
        var rowWidth = 0f
        words.forEachIndexed { index, partitaWord ->
            val width = widthsPx.getOrElse(index) { 0f }
            val reach = LyricStyleMath.glowWordReach(
                width = width,
                fontPx = fontPx,
                scale = partitaWord.pose.scale,
                rotate = partitaWord.pose.rotate,
                passedRotate = partitaWord.pose.passedRotate,
            )
            val over = reach.halfHeight - fontPx * LyricStyleMath.GLOW_WORD_LINE_HEIGHT / 2f
            top = max(top, over - partitaWord.pose.offsetY)
            bottom = max(bottom, over + partitaWord.pose.offsetY)
            rowWidth += max(width, 2f * reach.halfWidth) + WORD_GAP_REM_PX
        }
        // 整块被转过一个角度，两端各抬高/压低半个块宽乘正弦。
        val turn = (rowWidth / 2f) * abs(sin(chunkRotate * Math.PI / 180.0)).toFloat()
        return (top + turn) to (bottom + turn)
    }

    /**
     * 上游 `getPartitaOverlapSpacing` 的纵向部分：相邻两块之间至少留「上一块向下伸出 + 下一块向上伸出」。
     * 结果是每块在基础间距之外还要补多少 px。
     */
    fun overlapGaps(
        chunks: List<PartitaChunk>,
        reachOf: (index: Int) -> Pair<Float, Float>,
    ): FloatArray {
        val gaps = FloatArray(chunks.size) { chunks[it].gapBelowPx }
        chunks.indices.forEach { index ->
            val reach = reachOf(index)
            val below = if (index + 1 < chunks.size) reachOf(index + 1) else null
            val needed = if (below != null) {
                reach.second + below.first
            } else {
                reach.second
            }
            // 上游减掉 chunk 自己的上下 padding（两个 0.2rem）再取 max。
            gaps[index] = max(gaps[index], needed - CHUNK_PAD_Y_PX * 2)
        }
        return gaps
    }
}
