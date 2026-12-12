package dev.folia.domain.lyrics.style

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyricWord

/**
 * 上游 `utils/lyrics/cjkSemanticLayout.ts` 的移植：把解析器给出的逐词换成**排版单元**。
 *
 * 为什么要有这一层：解析器给的是「唱出来的时间切片」，不是「读起来的一个词组」。
 * 中文歌词常见 `海风 | 吹过 | 远方` 这种切法，若直接按词排，`海风` 和 `吹过` 会被丢进两个不同的
 * 视觉层（云阶会分到两行），读起来是断的。这里先用 word 粒度重新合一次词，再把标点/缩写
 * 碎片（`It` + `’` + `s`）贴回前一个单元，排版单元才是「看起来的一个词」。
 *
 * 时间轴不动：每个单元保留它包含的原始 [ParsedLyricWord]，逐字时间仍是唯一真值。
 */
data class LyricLayoutUnit(
    val text: String,
    val words: List<ParsedLyricWord>,
    val startMs: Long,
    val endMs: Long,
    /** 由 CJK 语义合词产生（上游 `isSemantic`）。 */
    val isSemantic: Boolean = false,
    /** 贴过标点或缩写（上游 `isSticky`）。 */
    val isSticky: Boolean = false,
) {
    val startTimeSeconds: Double get() = startMs / 1000.0
}

object SemanticLayout {

    private val CJK = Regex("[\\u4e00-\\u9fa5\\u3040-\\u30ff\\uac00-\\ud7af]")
    private val APOSTROPHE_ONLY = Regex("""^['’]\s*$""")
    private val CONTRACTION_SUFFIX = Regex("""^(s|t|m|d|ll|re|ve|em)\s*$""", RegexOption.IGNORE_CASE)
    private val DIRECT_CONTRACTION = Regex("""^['’](s|t|m|d|ll|re|ve|em)\s*$""", RegexOption.IGNORE_CASE)
    private val TRAILING_APOSTROPHE = Regex("""['’]\s*$""")
    private val TRAILING_WORD_CHAR = Regex("""[\p{L}\p{N}]$""")
    private val INLINE_CONTRACTION =
        Regex("""[\p{L}\p{N}]+['’](s|t|m|d|ll|re|ve|em)""", RegexOption.IGNORE_CASE)

    /**
     * 上游 `STICKY_TRAILING_PUNCTUATION_REGEX`：能被贴到前一个单元尾部的标点与收尾括号。
     * 开引号不在里面——它属于后一个单元。
     */
    private val STICKY_TRAILING = Regex(
        """^[,.;:!?，。！？、：；）】》」』〉〕］)}\}\]"'’”’]+$""",
    )

    private fun hasCjk(text: String) = CJK.containsMatchIn(text)

    private fun stripWhitespace(text: String) = text.filterNot { it.isWhitespace() }

    fun singleWordUnits(words: List<ParsedLyricWord>): List<LyricLayoutUnit> = words.map { word ->
        LyricLayoutUnit(
            text = word.text,
            words = listOf(word),
            startMs = word.startMs,
            endMs = word.endMs,
            isSemantic = false,
        )
    }

    /**
     * 上游 `buildPostLyricLayoutUnits(line, { semantic, sticky })`。
     *
     * 顺序是刻意的：先按语义合词，再贴标点。反过来的话标点会先粘到错误的词上。
     */
    fun buildPostLyricLayoutUnits(
        line: ParsedLyricLine,
        semantic: Boolean = true,
        sticky: Boolean = true,
    ): List<LyricLayoutUnit> {
        if (line.words.isEmpty()) return emptyList()
        val raw = if (semantic) buildCjkSemanticUnits(line) else singleWordUnits(line.words)
        return if (sticky) applyStickyPunctuation(raw) else raw
    }

    /**
     * 上游 `buildDisplayWordsFromLayoutUnits`：渲染层真正要画的词。
     *
     * 贴过标点、又不是语义单元的（`It` + `’` + `s`）合成一个词画；语义单元返回原始词，
     * 这样逐字时间还能用。
     */
    fun buildDisplayWords(units: List<LyricLayoutUnit>): List<ParsedLyricWord> =
        units.flatMap { unit ->
            if (!unit.isSticky || unit.isSemantic) {
                unit.words
            } else {
                listOf(ParsedLyricWord(unit.text, unit.startMs, unit.endMs))
            }
        }

    // ---- 语义合词 ----

    /** 上游 `buildCjkSemanticLayoutUnits`：非 CJK 行整体回落到单词元。 */
    private fun buildCjkSemanticUnits(line: ParsedLyricLine): List<LyricLayoutUnit> {
        val fallback = singleWordUnits(line.words)
        if (!hasCjk(line.text)) return fallback
        return mapSegmentsToWords(segmentWords(line.text), line.words) ?: fallback
    }

    private data class Segment(val text: String, val wordLike: Boolean)


    /**
     * 上游 `Intl.Segmenter(granularity: 'word')` 的等价物。
     *
     * **为什么不用 `java.text.BreakIterator`**：它在桌面 JDK 上对中文是「整串一个词」——
     * 词典分词器只在 Android 的 ICU 与浏览器的 `Intl.Segmenter` 里有。实测
     * `getWordInstance(CHINESE)` 把「灯火一盏一盏亮起」原样返回一段，云阶会因此只得到一块、
     * 退化成一行流光。所以这里自己做一遍：CJK 按双字切（吃掉常见虚词作单字词），
     * 拉丁/数字按连续段，标点与空白各自成段。
     *
     * 双字切不是真分词，但和 ICU 的结果在中文歌词上高度重合（`灯火/一盏/一盏/亮起`、
     * `夜色/落在/窗台/上`），而云阶只关心「块的长度是否参差」，不关心词性。
     * 若某个分段边界落在解析词的内部，[mapSegmentsToWords] 会把这个词整体并进来。
     */
    private fun segmentWords(text: String): List<Segment> {
        if (text.isEmpty()) return emptyList()
        val segments = ArrayList<Segment>()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val count = Character.charCount(cp)
            when {
                isCjkCodePoint(cp) -> {
                    // 常见虚词单独成段；否则两字一段（尾部不足两字时单独一段）。
                    val single = text[i] in SINGLE_CHAR_WORDS
                    val nextIsCjk = i + count < text.length && isCjkCodePoint(text.codePointAt(i + count))
                    val nextSingle = nextIsCjk && text[i + count] in SINGLE_CHAR_WORDS
                    if (single || !nextIsCjk || nextSingle) {
                        segments += Segment(text.substring(i, i + count), true)
                        i += count
                    } else {
                        val second = Character.charCount(text.codePointAt(i + count))
                        segments += Segment(text.substring(i, i + count + second), true)
                        i += count + second
                    }
                }

                Character.isLetterOrDigit(cp) -> {
                    var j = i
                    while (j < text.length) {
                        val c = text.codePointAt(j)
                        if (!Character.isLetterOrDigit(c) || isCjkCodePoint(c)) break
                        j += Character.charCount(c)
                    }
                    segments += Segment(text.substring(i, j), true)
                    i = j
                }

                else -> {
                    // 标点、空白、符号：连续一段，`isWordLike = false`，之后会被贴到前一个单元。
                    var j = i
                    while (j < text.length) {
                        val c = text.codePointAt(j)
                        if (isCjkCodePoint(c) || Character.isLetterOrDigit(c)) break
                        j += Character.charCount(c)
                    }
                    segments += Segment(text.substring(i, j), false)
                    i = j
                }
            }
        }
        return segments
    }

    private fun isCjkCodePoint(cp: Int): Boolean = when (cp) {
        in 0x4E00..0x9FA5, // 汉字
        in 0x3040..0x30FF, // 平假名 / 片假名
        in 0xAC00..0xD7AF, // 谚文音节
        in 0x3400..0x4DBF, // 汉字扩展 A
        in 0xF900..0xFAFF, // 兼容汉字
        -> true
        else -> false
    }

    /**
     * 强虚词：遇到它们就断开，避免把「的了」「是在」当成一个词。
     *
     * 刻意收得很窄——只收几乎不会作为双字词首字的那些。像「过」「会」「上」放进来虽然更准，
     * 却会把「吹过」「会面」「窗台」这类正常双字词拆开，得不偿失。
     */
    private val SINGLE_CHAR_WORDS = setOf(
        '的', '了', '是', '在', '和', '就', '都', '也', '不', '很', '又', '还', '而', '与',
        '或', '及', '等', '把', '被', '让', '给', '对', '从', '到', '向', '这', '那', '哪',
        '谁', '啊', '呀', '吧', '呢', '吗', '哦', '嗯',
    )

    /**
     * 上游 `mapSegmentsToWords`：把分段结果对回解析器的词。
     *
     * 单元必须由**完整的解析词**组成（逐字时间不能切），所以当一个分段边界落在某个词的中间时，
     * 只能把这个词整体并进来——两边边界一直对不齐，就一直并，直到下一个共同边界。
     *
     * 对齐用去空白后的文本：逐词歌词常把空格粘在前一个音节上（`更 | 迭␣␣ | 都`），
     * 而分段器会把空格单列一段；按原文比会整行对不上，按去空白比才对得齐。
     */
    private fun mapSegmentsToWords(
        segments: List<Segment>,
        words: List<ParsedLyricWord>,
    ): List<LyricLayoutUnit>? {
        val keyed = segments.map { Segment(stripWhitespace(it.text), it.wordLike) }.filter { it.text.isNotEmpty() }
        val wordKeys = words.map { stripWhitespace(it.text) }
        if (keyed.joinToString("") { it.text } != wordKeys.joinToString("")) return null

        val units = ArrayList<LyricLayoutUnit>()
        var wordIndex = 0
        var segmentIndex = 0

        // 纯空白词没有字，属于前一个单元（行首的空白由第一个分段收走）。
        fun absorbWhitespaceWords() {
            while (wordIndex < words.size && wordKeys[wordIndex].isEmpty()) {
                val previous = units.lastOrNull() ?: return
                units[units.lastIndex] = previous.copy(
                    text = previous.text + words[wordIndex].text,
                    words = previous.words + words[wordIndex],
                    endMs = words[wordIndex].endMs,
                )
                wordIndex += 1
            }
        }

        while (segmentIndex < keyed.size) {
            absorbWhitespaceWords()
            val startWordIndex = wordIndex
            var segmentLength = 0
            var wordLength = 0
            var wordLike = false

            do {
                val segment = keyed[segmentIndex]
                segmentLength += segment.text.length
                wordLike = wordLike || segment.wordLike
                segmentIndex += 1
                while (wordIndex < words.size && wordLength < segmentLength) {
                    wordLength += wordKeys[wordIndex].length
                    wordIndex += 1
                }
            } while (segmentLength != wordLength && segmentIndex < keyed.size)

            val segmentWords = words.subList(startWordIndex, wordIndex).toList()
            val first = segmentWords.firstOrNull() ?: return null
            val last = segmentWords.last()
            val unitText = segmentWords.joinToString("") { it.text }

            // 整段都不是 word-like：那是标点，贴到前一个单元（行首标点自己成单元）。
            if (!wordLike && units.isNotEmpty()) {
                val previous = units.last()
                units[units.lastIndex] = previous.copy(
                    text = previous.text + unitText,
                    words = previous.words + segmentWords,
                    endMs = last.endMs,
                )
                continue
            }

            val glyphWordCount = segmentWords.count { stripWhitespace(it.text).isNotEmpty() }
            units += LyricLayoutUnit(
                text = unitText,
                words = segmentWords,
                startMs = first.startMs,
                endMs = last.endMs,
                isSemantic = wordLike && hasCjk(unitText) && glyphWordCount > 1,
            )
        }

        absorbWhitespaceWords()
        if (wordIndex != words.size || units.isEmpty()) return null
        return units
    }

    // ---- 贴标点 / 缩写 ----

    private fun canonicalOf(text: String) = text.trim()

    private fun canAttachToPrevious(text: String) = TRAILING_WORD_CHAR.containsMatchIn(text.trimEnd())

    private fun endsWithApostrophe(text: String) = TRAILING_APOSTROPHE.containsMatchIn(text.trimEnd())

    private fun isApostropheOnly(unit: LyricLayoutUnit) = APOSTROPHE_ONLY.matches(canonicalOf(unit.text))

    private fun isContractionSuffix(unit: LyricLayoutUnit) = CONTRACTION_SUFFIX.matches(canonicalOf(unit.text))

    private fun isDirectContraction(unit: LyricLayoutUnit) = DIRECT_CONTRACTION.matches(canonicalOf(unit.text))

    private fun isStickyTrailingPunctuation(unit: LyricLayoutUnit) =
        STICKY_TRAILING.matches(canonicalOf(unit.text))

    private fun hasAttachedTrailingPunctuation(unit: LyricLayoutUnit): Boolean {
        if (unit.words.size <= 1) return false
        val last = unit.words.last()
        return STICKY_TRAILING.matches(canonicalOf(last.text))
    }

    private fun hasInlineContraction(unit: LyricLayoutUnit): Boolean =
        unit.words.size > 1 && !unit.isSemantic && INLINE_CONTRACTION.containsMatchIn(unit.text)

    /** 上游 `appendUnitToStickyUnit`：文本、词、结束时间一起并过去，并打上 sticky 标记。 */
    private fun mergeInto(target: LyricLayoutUnit, unit: LyricLayoutUnit): LyricLayoutUnit = target.copy(
        text = target.text + unit.text,
        words = target.words + unit.words,
        endMs = unit.endMs,
        isSticky = true,
    )

    /**
     * 上游 `applyStickyPunctuationLayoutUnits`：四种贴法，按顺序判定。
     *
     * 1. `'` + `s` → 一起贴到前一个词（`It` `’` `s` → `It’s`）；
     * 2. `’s` → 贴到前一个以撇号结尾的词；
     * 3. `s`（在撇号后面）→ 同上；
     * 4. 收尾标点 → 贴到前一个词。
     */
    fun applyStickyPunctuation(units: List<LyricLayoutUnit>): List<LyricLayoutUnit> {
        val merged = ArrayList<LyricLayoutUnit>()
        var index = 0
        while (index < units.size) {
            val current = units[index]
            val previous = merged.lastOrNull()
            if (previous == null) {
                merged += current
                index += 1
                continue
            }

            val next = units.getOrNull(index + 1)
            if (isApostropheOnly(current) && next != null &&
                canAttachToPrevious(previous.text) && isContractionSuffix(next)
            ) {
                merged[merged.lastIndex] = mergeInto(mergeInto(previous, current), next)
                index += 2
                continue
            }

            if (isDirectContraction(current) && canAttachToPrevious(previous.text)) {
                merged[merged.lastIndex] = mergeInto(previous, current)
                index += 1
                continue
            }

            if (isContractionSuffix(current) && endsWithApostrophe(previous.text)) {
                merged[merged.lastIndex] = mergeInto(previous, current)
                index += 1
                continue
            }

            if (isStickyTrailingPunctuation(current) && canAttachToPrevious(previous.text)) {
                merged[merged.lastIndex] = mergeInto(previous, current)
                index += 1
                continue
            }

            merged += current
            index += 1
        }

        return merged.map { unit ->
            if (hasAttachedTrailingPunctuation(unit) || hasInlineContraction(unit)) {
                unit.copy(isSticky = true)
            } else {
                unit
            }
        }
    }

    /** 按字素切分。上游用 `Intl.Segmenter(grapheme)`；这里用码点，够 CJK 与拉丁文用。 */
    fun splitGraphemes(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val result = ArrayList<String>(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val count = Character.charCount(cp)
            result += text.substring(i, i + count)
            i += count
        }
        return result
    }
}
