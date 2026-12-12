package dev.folia.domain.lyrics.style

import java.text.BreakIterator
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin

/**
 * 上游 `src/utils/lyrics/sentenceLayout.ts` 的逐条移植（只保留 tilt 用到的
 * `splitIntoSentences(text, targetCount, timeSeed)` 路径）。
 *
 * 五级切分顺序与上游完全一致：
 *  1. 标点（`splitByPunctuation`）
 *  2. 成对括号 / 引号（`splitByBracketsQuotes`）
 *  3. 中文行里的西文多词块（`splitByWesternWords`）
 *  4. 中文按空格（`splitCJKBySpace`）
 *  5. 特殊符号 `: ： / ／ \ | ｜ ~ ～`（`splitBySpecialChars`）
 *
 * 不足目标段数时走上游的 `secondarySplit`：优先在词边界切（上游用 `Intl.Segmenter`
 * 的 word 粒度，这里用 Java/ICU 的 [BreakIterator] 词实例——同为 ICU 词典分词，
 * 对中日韩的切点等价），找不到词边界才退回「文本哈希 + 时间种子」的中点切。
 *
 * 超过目标段数时按上游 `mergeSentences` 合并最短的相邻两段。
 */
object SentenceSplitter {

    private val CJK = Regex("[\\u4e00-\\u9fa5\\u3040-\\u30ff\\uac00-\\ud7af]")
    private val PUNCT = Regex("[，。；！？、…·.,;!?]+")
    private val SPECIAL = Regex("[：:/／\\\\|｜~～]+")
    private val WESTERN_WORD = Regex("[a-zA-Z0-9]+(?:-[a-zA-Z0-9]+)*")
    private val WESTERN_BLOCK = Regex(
        "[a-zA-Z0-9]+(?:[a-zA-Z0-9'\\-]*[a-zA-Z0-9]+)?" +
            "(?:\\s+[a-zA-Z0-9]+(?:[a-zA-Z0-9'\\-]*[a-zA-Z0-9]+)?)+" +
            "[.,;:!?。，；：！？]?\\s*",
    )

    /** 成对符号：开 / 闭各一个正则。 */
    private val PAIRS: List<Pair<Regex, Regex>> = listOf(
        Regex("「") to Regex("」"),
        Regex("『") to Regex("』"),
        Regex("《") to Regex("》"),
        Regex("【") to Regex("】"),
        Regex("｛") to Regex("｝"),
        Regex("［") to Regex("］"),
        Regex("\\[") to Regex("\\]"),
        Regex("（") to Regex("）"),
        Regex("\\(") to Regex("\\)"),
    )

    /** 同字符开闭的引号：取第一次与第二次出现。 */
    private val QUOTES = listOf("\"", "'")

    /** 上游 `splitIntoSentences`。`targetCount` 为正数时才做二次切分与合并。 */
    fun splitIntoSentences(text: String, targetCount: Int, timeSeed: Long = 0L): List<String> {
        if (targetCount in 0..1) return listOf(text)

        val maxLevel = when (targetCount) {
            -1 -> 1
            -2 -> 2
            -3 -> 3
            -4 -> 4
            else -> 5
        }
        var sentences = listOf(text)
        for (level in 1..maxLevel) {
            if (targetCount > 0 && sentences.size >= targetCount) break
            sentences = sentences.flatMap { splitByLevel(it, level) }
        }
        var result = sentences
        if (targetCount > 0 && result.size < targetCount) {
            result = secondarySplit(result, targetCount, timeSeed)
        }
        if (targetCount > 0 && result.size > targetCount && result.size > 1) {
            result = mergeSentences(result, targetCount)
        }
        return result
    }

    private fun splitByLevel(text: String, level: Int): List<String> = when (level) {
        1 -> splitByPunctuation(text)
        2 -> splitByBracketsQuotes(text)
        3 -> splitByWesternWords(text)
        4 -> splitCjkBySpace(text)
        5 -> splitBySpecialChars(text)
        else -> listOf(text)
    }

    // ---- 1. 标点 ----

    private fun splitByPunctuation(text: String): List<String> {
        val matches = PUNCT.findAll(text).toList()
        if (matches.isEmpty()) return listOf(text)
        val result = ArrayList<String>()
        var lastIndex = 0
        for (match in matches) {
            val punctStart = match.range.first
            val punctEnd = match.range.last + 1
            val trailing = Regex("^\\s+").find(text.substring(punctEnd))?.value.orEmpty()
            val before = text.substring(lastIndex, punctStart)
            val punctWithSpaces = match.value + trailing
            if (before.isNotEmpty()) {
                result += before + punctWithSpaces
            } else if (result.isNotEmpty()) {
                result[result.lastIndex] = result.last() + punctWithSpaces
            } else {
                result += punctWithSpaces
            }
            lastIndex = punctEnd + trailing.length
        }
        if (lastIndex < text.length) result += text.substring(lastIndex)
        return result.filter { it.isNotEmpty() }
    }

    private fun Char.isAsciiWordChar(): Boolean =
        this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'

    // ---- 2. 括号 / 引号 ----

    private fun splitByBracketsQuotes(text: String): List<String> {
        val result = extractOutermostPairs(text)
        return if (result.size > 1) result else listOf(text)
    }

    private fun extractOutermostPairs(text: String): List<String> {
        val best = findOutermostPair(text) ?: return listOf(text)
        val before = text.substring(0, best[0])
        val paired = text.substring(best[0], best[3])
        val remainder = text.substring(best[3])
        val result = ArrayList<String>()
        if (before.isNotEmpty()) result += extractOutermostPairs(before)
        result += paired
        if (remainder.isNotEmpty()) result += extractOutermostPairs(remainder)
        return result.filter { it.isNotEmpty() }
    }

    /** 返回 (openStart, openEnd, closeStart, closeEnd)。 */
    private fun findOutermostPair(text: String): IntArray? {
        var best: IntArray? = null
        fun consider(candidate: IntArray) {
            val current = best
            if (current == null ||
                candidate[0] < current[0] ||
                (candidate[0] == current[0] && candidate[3] > current[3])
            ) {
                best = candidate
            }
        }

        for ((open, close) in PAIRS) {
            val openMatch = open.find(text) ?: continue
            val openStart = openMatch.range.first
            val openEnd = openMatch.range.last + 1
            val closeMatch = close.find(text, openEnd) ?: continue
            consider(
                intArrayOf(
                    openStart,
                    openEnd,
                    closeMatch.range.first,
                    closeMatch.range.last + 1,
                ),
            )
        }

        for (quote in QUOTES) {
            val openStart = text.indexOf(quote)
            if (openStart < 0) continue
            val closeStart = text.indexOf(quote, openStart + quote.length)
            if (closeStart < 0) continue
            consider(
                intArrayOf(
                    openStart,
                    openStart + quote.length,
                    closeStart,
                    closeStart + quote.length,
                ),
            )
        }
        return best
    }

    // ---- 3. 中文行里的西文多词块 ----

    private fun splitByWesternWords(text: String): List<String> {
        if (!CJK.containsMatchIn(text)) return listOf(text)
        val matches = WESTERN_BLOCK.findAll(text).toList()
        val hasMultiWordBlock = matches.any { m ->
            Regex("[a-zA-Z0-9]+").findAll(m.value).count() > 1
        }
        if (!hasMultiWordBlock) return listOf(text)

        val parts = ArrayList<String>()
        var lastIndex = 0
        for (match in matches) {
            val blockStart = match.range.first
            val blockEnd = match.range.last + 1
            val beforeBlock = text.substring(lastIndex, blockStart)
            if (shouldSkipBoundary(text, beforeBlock)) {
                parts += beforeBlock + match.value
            } else if (blockStart > lastIndex) {
                parts += beforeBlock
                parts += match.value
            } else {
                parts += match.value
            }
            lastIndex = blockEnd
        }
        if (lastIndex < text.length) parts += text.substring(lastIndex)
        return if (parts.size > 1) parts else listOf(text)
    }

    private fun shouldSkipBoundary(fullText: String, beforeBlock: String): Boolean {
        if (beforeBlock.isEmpty()) return false
        val sep = beforeBlock.last()
        if (sep == '-') return true
        if (sep in listOf(':', '：', '/', '／', '|', '｜')) {
            return fullText.count { it == sep } >= 2
        }
        return false
    }

    // ---- 4. 中文按空格 ----

    private fun splitCjkBySpace(text: String): List<String> {
        if (!CJK.containsMatchIn(text)) return listOf(text)
        val segments = ArrayList<String>()
        var current = StringBuilder()
        var inCjkBlock = false

        for (ch in text) {
            when {
                CJK.matches(ch.toString()) -> {
                    current.append(ch)
                    inCjkBlock = true
                }
                ch.isAsciiWordChar() -> current.append(ch)
                ch.isWhitespace() -> {
                    if (ch == '\u3000' && current.isNotEmpty()) {
                        current.append(ch)
                        segments += current.toString()
                        current = StringBuilder()
                        inCjkBlock = false
                    } else if (inCjkBlock && current.isNotEmpty() && CJK.matches(current.last().toString())) {
                        current.append(ch)
                        segments += current.toString()
                        current = StringBuilder()
                        inCjkBlock = false
                    } else if (current.isEmpty() && segments.isNotEmpty()) {
                        segments[segments.lastIndex] = segments.last() + ch
                    } else {
                        current.append(ch)
                    }
                }
                else -> {
                    if (current.isEmpty() && segments.isNotEmpty()) {
                        segments[segments.lastIndex] = segments.last() + ch
                    } else {
                        current.append(ch)
                    }
                }
            }
        }
        if (current.isNotEmpty()) {
            if (segments.isNotEmpty() && current.all { it.isWhitespace() }) {
                segments[segments.lastIndex] = segments.last() + current
            } else {
                segments += current.toString()
            }
        }
        return if (segments.size > 1) segments else listOf(text)
    }

    // ---- 5. 特殊符号 ----

    private fun splitBySpecialChars(text: String): List<String> {
        val parts = text.split(SPECIAL)
        if (parts.count { it.isNotEmpty() } <= 1) return listOf(text)
        val result = ArrayList<String>()
        var lastIndex = 0
        for (part in parts) {
            val index = text.indexOf(part, lastIndex)
            if (index > lastIndex) {
                val special = text.substring(lastIndex, index)
                if (result.isNotEmpty()) {
                    result[result.lastIndex] = result.last() + special
                } else {
                    result += special
                }
            }
            if (part.isNotEmpty()) {
                result += part
                lastIndex = index + part.length
            } else if (index != -1) {
                lastIndex = index
            }
        }
        if (lastIndex < text.length) {
            val tail = text.substring(lastIndex)
            if (result.isNotEmpty()) result[result.lastIndex] = result.last() + tail else result += tail
        }
        return result.filter { it.isNotEmpty() }
    }

    // ---- 二次切分：词边界优先 ----

    private fun secondarySplit(sentences: List<String>, targetCount: Int, timeSeed: Long): List<String> {
        val working = sentences.toMutableList()
        while (working.size < targetCount) {
            val candidates = working.filter { it.length > 2 }
            if (candidates.isEmpty()) break

            data class Semantic(val index: Int, val splitPos: Int, val score: Double)

            val semantic = ArrayList<Semantic>()
            for (s in candidates) {
                val positions = wordPositions(s)
                if (positions.size < 2) continue
                val mid = s.length / 2.0
                var bestGap = 1
                var bestDist = Double.MAX_VALUE
                for (g in 1 until positions.size) {
                    val dist = abs(positions[g].first - mid)
                    if (dist < bestDist) {
                        bestDist = dist
                        bestGap = g
                    }
                }
                val splitPos = positions[bestGap].first
                val balance = 1 - abs(splitPos - mid) / mid
                semantic += Semantic(
                    index = working.indexOf(s),
                    splitPos = splitPos,
                    score = balance * 10 + positions.size,
                )
            }

            if (semantic.isNotEmpty()) {
                val best = semantic.maxByOrNull { it.score } ?: continue
                val text = working[best.index]
                working.removeAt(best.index)
                working.add(best.index, text.substring(0, best.splitPos))
                working.add(best.index + 1, text.substring(best.splitPos))
                continue
            }

            val textHash = working.sumOf { s -> s.sumOf { it.code } }
            val seed = textHash.toLong() + working.size + timeSeed
            val pick = floor(pseudoRandom(seed) * candidates.size).toInt().coerceIn(0, candidates.size - 1)
            val selected = candidates[pick]
            val index = working.indexOf(selected)
            val mid = selected.length / 2
            working.removeAt(index)
            working.add(index, selected.substring(0, mid))
            working.add(index + 1, selected.substring(mid))
        }
        return working
    }

    /** 词边界（UTF-16 下标）。用 ICU 词典分词，等价于上游 `Intl.Segmenter` 的 word 粒度。 */
    private fun wordPositions(text: String): List<Pair<Int, Int>> {
        val iterator = BreakIterator.getWordInstance()
        iterator.setText(text)
        val out = ArrayList<Pair<Int, Int>>()
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            val token = text.substring(start, end)
            if (token.any { it.isLetterOrDigit() }) out += start to end
            start = end
            end = iterator.next()
        }
        return out
    }

    private fun pseudoRandom(seed: Long): Double {
        val x = sin(seed.toDouble()) * 10000
        return x - floor(x)
    }

    // ---- 合并 ----

    private fun mergeSentences(sentences: List<String>, targetCount: Int): List<String> {
        val working = sentences.toMutableList()
        while (working.size > targetCount) {
            var bestIndex = 0
            var shortest = Int.MAX_VALUE
            for (i in 0 until working.size - 1) {
                val combined = working[i].length + working[i + 1].length
                if (combined < shortest) {
                    shortest = combined
                    bestIndex = i
                }
            }
            val merged = working[bestIndex] + working[bestIndex + 1]
            working.removeAt(bestIndex)
            working.removeAt(bestIndex)
            working.add(bestIndex, merged)
        }
        return working
    }
}
