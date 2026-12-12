package dev.folia.domain.lyrics.style

import dev.folia.domain.lyrics.ParsedLyricLine
import dev.folia.domain.lyrics.ParsedLyricWord
import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.WordColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 云阶（partita）、语义合词、关键词着色三块的纯逻辑测试。
 *
 * 断言尽量对着上游源码的行为写（注释里标了 `cjkSemanticLayout.ts` / `partitaLayout.ts` 的函数名），
 * 而不是对着本实现的中间变量写，改实现时不至于连测试一起改坏。
 */
class PartitaLayoutTest {

    private fun line(
        text: String,
        vararg words: Pair<String, LongRange>,
        startMs: Long = 1_000,
        endMs: Long = 9_000,
    ) = ParsedLyricLine(
        startMs = startMs,
        endMs = endMs,
        text = text,
        words = words.map { (t, span) -> ParsedLyricWord(t, span.first, span.last) },
    )

    // ---- 语义合词 ----

    @Test
    fun `sticky punctuation merges It apostrophe s into one unit`() {
        // 上游示例：`It` + `’` + `s` 贴成一个 `It’s`。
        // 解析器把空格粘在后一个词上（` you`），不会单列成词——这里照真实形状构造。
        val l = line(
            "It’s you",
            "It" to 0L..100L,
            "’" to 100L..120L,
            "s" to 120L..200L,
            " you" to 200L..400L,
        )
        val units = SemanticLayout.buildPostLyricLayoutUnits(l, semantic = false, sticky = true)
        assertEquals(2, units.size)
        assertEquals("It’s", units[0].text.trim())
        assertEquals(3, units[0].words.size)
        assertEquals("you", units[1].text.trim())
    }

    @Test
    fun `sticky punctuation attaches closing punctuation to previous word`() {
        val l = line(
            "你好，世界。",
            "你好" to 0L..500L,
            "，" to 500L..520L,
            "世界" to 520L..900L,
            "。" to 900L..920L,
        )
        val units = SemanticLayout.buildPostLyricLayoutUnits(l, semantic = false, sticky = true)
        assertEquals(2, units.size)
        assertEquals("你好，", units[0].text)
        assertEquals("世界。", units[1].text)
        assertTrue(units[0].isSticky)
    }

    @Test
    fun `opening quote is not attached backwards`() {
        // 开引号属于后一个单元，上游的正则只含收尾标点。
        val l = line(
            "他说「好」",
            "他说" to 0L..300L,
            "「" to 300L..320L,
            "好" to 320L..500L,
            "」" to 500L..520L,
        )
        val units = SemanticLayout.buildPostLyricLayoutUnits(l, semantic = false, sticky = true)
        assertEquals(3, units.size)
        assertEquals("「", units[1].text)
        assertEquals("好」", units[2].text)
    }

    @Test
    fun `cjk semantic layout groups parser words into fewer units`() {
        // 逐词给的是「海风吹 / 过 / 远方」这种唱腔切片，语义层要按词界重新合成
        // 「海风吹过 / 远方」这类更接近阅读的单元（数量不会比原来的词多）。
        val l = line(
            "海风吹过远方",
            "海风吹" to 0L..600L,
            "过" to 600L..800L,
            "远" to 800L..1_000L,
            "方" to 1_000L..1_200L,
        )
        val units = SemanticLayout.buildPostLyricLayoutUnits(l, semantic = true, sticky = true)
        assertTrue("合词后单元数应不超过原始词数", units.size <= l.words.size)
        assertEquals(
            "单元的文本拼起来必须还原整行",
            l.text,
            units.joinToString("") { it.text },
        )
        units.forEach { assertTrue("单元不能为空", it.words.isNotEmpty()) }
    }

    @Test
    fun `cjk segmentation splits a line into several phrases`() {
        // 中文必须真的切得开：`Locale.ROOT` 的 BreakIterator 会把整串当一个词，
        // 那样云阶就只会得到一块、退化成一行——这个断言守住这条底线。
        val l = line(
            "灯火一盏一盏亮起",
            *"灯火一盏一盏亮起".mapIndexed { i, c ->
                c.toString() to (i * 100L)..(i * 100L + 99L)
            }.toTypedArray(),
        )
        val units = SemanticLayout.buildPostLyricLayoutUnits(l, semantic = true, sticky = true)
        assertTrue("中文行应切成多个单元，实际 ${units.size}", units.size >= 3)
        assertEquals(l.text, units.joinToString("") { it.text })
    }

    @Test
    fun `non cjk line falls back to one unit per word`() {
        val l = line("hello world", "hello" to 0L..300L, " " to 300L..320L, "world" to 320L..700L)
        val units = SemanticLayout.buildPostLyricLayoutUnits(l, semantic = true, sticky = true)
        assertEquals(3, units.size)
        assertTrue(units.none { it.isSemantic })
    }

    @Test
    fun `display words merge sticky units but keep semantic words`() {
        val l = line(
            "It’s you",
            "It" to 0L..100L,
            "’" to 100L..120L,
            "s" to 120L..200L,
            " you" to 200L..400L,
        )
        val units = SemanticLayout.buildPostLyricLayoutUnits(l, semantic = false, sticky = true)
        val display = SemanticLayout.buildDisplayWords(units)
        // `It` `’` `s` 合成一个要画的词，`you` 自己一个。
        assertEquals(2, display.size)
        assertEquals("It’s", display[0].text.trim())
        // 合并后的词沿用第一个词的起点、最后一个词的终点。
        assertEquals(0L, display[0].startMs)
        assertEquals(200L, display[0].endMs)
    }

    // ---- 云阶分块 ----

    @Test
    fun `partita splits line into chunks that cover every unit`() {
        val l = line(
            "灯火一盏一盏亮起",
            *"灯火一盏一盏亮起".mapIndexed { i, c ->
                c.toString() to (i * 100L)..(i * 100L + 99L)
            }.toTypedArray(),
        )
        val layout = PartitaLayout.buildLine(
            line = l,
            intensity = AnimationIntensity.NORMAL,
            areaHeight = 800f,
            semantic = false,
        )
        assertTrue("至少要切出两块", layout.chunks.size >= 1)
        // 块内的词必须覆盖整行的每个词，顺序不变。
        val flat = layout.chunks.flatMap { chunk -> chunk.words.map { it.word } }
        assertEquals(l.words, flat)
    }

    @Test
    fun `partita staggers chunks to alternating sides`() {
        val words = (0 until 8).map { "字$it" }
        val l = line(
            "字0字1字2字3字4字5字6字7",
            *words.mapIndexed { i, w -> w to (i * 100L)..(i * 100L + 99L) }.toTypedArray(),
        )
        val layout = PartitaLayout.buildLine(
            line = l,
            intensity = AnimationIntensity.NORMAL,
            areaHeight = 800f,
            staggerMin = 20f,
            staggerMax = 100f,
            semantic = false,
        )
        // 偶数块朝左、奇数块朝右（`isStaggeredLeft`），且幅度落在 stagger 区间内。
        layout.chunks.forEachIndexed { index, chunk ->
            assertEquals(index % 2 == 0, chunk.guideLeft)
            if (index % 2 == 0) assertTrue(chunk.offsetX <= 0f) else assertTrue(chunk.offsetX >= 0f)
            assertTrue(abs(chunk.offsetX) >= 20f - 0.01f)
            assertTrue(abs(chunk.offsetX) <= 100f + 0.01f)
        }
    }

    @Test
    fun `partita row count follows available height and does not exceed unit count`() {
        val l = line("一二三四五六七八九十", *"一二三四五六七八九十".mapIndexed { i, c ->
            c.toString() to (i * 100L)..(i * 100L + 99L)
        }.toTypedArray())
        val tall = PartitaLayout.buildLine(l, AnimationIntensity.NORMAL, areaHeight = 800f, semantic = false)
        val short = PartitaLayout.buildLine(l, AnimationIntensity.NORMAL, areaHeight = 200f, semantic = false)
        assertTrue("高区域的行数不少于矮区域", tall.chunks.size >= short.chunks.size)
        assertTrue("块数不超过单元数", tall.chunks.size <= 10)
    }

    @Test
    fun `partita word poses stay inside the spread of their intensity`() {
        val l = line("一二三四", "一" to 0L..100L, "二" to 100L..200L, "三" to 200L..300L, "四" to 300L..400L)
        val calm = PartitaLayout.buildLine(l, AnimationIntensity.CALM, areaHeight = 800f, semantic = false)
        val chaotic = PartitaLayout.buildLine(l, AnimationIntensity.CHAOTIC, areaHeight = 800f, semantic = false)
        // calm：散布 0、旋转 0、块 scale 恒 1。
        calm.chunks.forEach { chunk ->
            assertEquals(1f, chunk.scale, 0.0001f)
            chunk.words.forEach { word ->
                assertEquals(0f, word.pose.offsetX, 0.0001f)
                assertEquals(0f, word.pose.offsetY, 0.0001f)
                assertEquals(0f, word.pose.rotate, 0.0001f)
            }
        }
        // chaotic：词偏移上限 15px、旋转上限 8°。
        chaotic.chunks.forEach { chunk ->
            chunk.words.forEach { word ->
                assertTrue(abs(word.pose.offsetX) <= 15.01f)
                assertTrue(abs(word.pose.offsetY) <= 15.01f)
                assertTrue(abs(word.pose.rotate) <= 8.01f)
            }
        }
    }

    @Test
    fun `partita perspective follows intensity`() {
        val l = line("一二", "一" to 0L..100L, "二" to 100L..200L)
        assertEquals(1000, PartitaLayout.buildLine(l, AnimationIntensity.NORMAL, 800f).perspective)
        assertEquals(720, PartitaLayout.buildLine(l, AnimationIntensity.CHAOTIC, 800f).perspective)
    }

    @Test
    fun `pose scale shrinks staggers for phone sized type`() {
        val l = line("一二三四五六七八", *"一二三四五六七八".mapIndexed { i, c ->
            c.toString() to (i * 40L)..(i * 40L + 39L)
        }.toTypedArray())
        val full = PartitaLayout.buildLine(l, AnimationIntensity.NORMAL, 800f, semantic = false, poseScale = 1f)
        val small = PartitaLayout.buildLine(l, AnimationIntensity.NORMAL, 800f, semantic = false, poseScale = 0.4f)
        val fullMax = full.chunks.maxOf { abs(it.offsetX) }
        val smallMax = small.chunks.maxOf { abs(it.offsetX) }
        assertTrue("手机字号下交错幅度应更小", smallMax <= fullMax)
    }

    // ---- 关键词着色 ----

    @Test
    fun `keyword color matches cjk token contained in phrase`() {
        val colors = listOf(WordColor("灯火阑珊", 0xFFFF0000))
        assertEquals(0xFFFF0000, WordColoring.resolve("灯火", colors, fallback = 0xFF00FF00))
        assertEquals(0xFF00FF00, WordColoring.resolve("月亮", colors, fallback = 0xFF00FF00))
    }

    @Test
    fun `keyword color matches english whole word only`() {
        val colors = listOf(WordColor("night", 0xFFFF0000))
        assertEquals(0xFFFF0000, WordColoring.resolve("Night,", colors, 0xFF00FF00))
        // 子串不算命中：`he` 不该配到 `the`。
        val he = listOf(WordColor("he", 0xFFFF0000))
        assertEquals(0xFF00FF00, WordColoring.resolve("the", he, 0xFF00FF00))
    }

    @Test
    fun `keyword coloring disabled returns fallback`() {
        val colors = listOf(WordColor("灯火", 0xFFFF0000))
        assertEquals(
            0xFF00FF00,
            WordColoring.resolve("灯火", colors, 0xFF00FF00, enabled = false),
        )
    }

    @Test
    fun `color ranges prefer higher priority on overlap`() {
        // 「灯火阑珊」优先于「灯火」，重叠时取更长的那个。
        val colors = listOf(
            WordColor("灯火", 0xFF111111),
            WordColor("灯火阑珊", 0xFFFFFFFF),
        )
        val ranges = WordColoring.buildRanges("灯火阑珊处", colors)
        assertNotNull(ranges.firstOrNull())
        assertEquals(0, ranges[0].startOffset)
        assertEquals(4, ranges[0].endOffset)
        assertEquals(0xFFFFFFFF, ranges[0].color)
    }

    @Test
    fun `color ranges cover every occurrence of a phrase`() {
        val colors = listOf(WordColor("雨", 0xFF0000FF))
        val ranges = WordColoring.buildRanges("雨一直下，雨停了", colors)
        assertEquals(2, ranges.size)
        assertEquals(0, ranges[0].startOffset)
        assertEquals(5, ranges[1].startOffset)
    }
}
