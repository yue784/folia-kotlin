package dev.folia.domain.lyrics.style

import dev.folia.domain.model.AnimationIntensity
import dev.folia.domain.model.LyricStyleKeys
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 歌词样式纯逻辑测试：断句规则、确定性随机、经典样式词位。
 *
 * 期望值都来自上游源码的算法（`sentenceLayout.ts` / `Visualizer.tsx`），
 * 不是「看起来差不多」的近似。
 */
class LyricStyleMathTest {

    // ---- 断句 ----

    @Test
    fun `标点切分把标点留在前一段`() {
        val parts = SentenceSplitter.splitIntoSentences("夜行，灯火；雨停。", 3)
        assertEquals(listOf("夜行，", "灯火；", "雨停。"), parts)
    }

    @Test
    fun `目标段数大于可用标点时按词边界继续切`() {
        val text = "夜色落在窗台上"
        val parts = SentenceSplitter.splitIntoSentences(text, 3)
        assertTrue("应切出多于一段：$parts", parts.size > 1)
        assertEquals(text, parts.joinToString(""))
    }

    @Test
    fun `成对括号作为二级切分点`() {
        val parts = SentenceSplitter.splitIntoSentences("「夜行」灯火", -2)
        assertEquals(listOf("「夜行」", "灯火"), parts)
    }

    @Test
    fun `特殊符号作为五级切分点`() {
        val parts = SentenceSplitter.splitIntoSentences("夜行：灯火", -5)
        assertEquals(listOf("夜行：", "灯火"), parts)
    }

    @Test
    fun `目标段数为 1 时原样返回`() {
        assertEquals(listOf("一整句"), SentenceSplitter.splitIntoSentences("一整句", 1))
    }

    // ---- 确定性随机 ----

    @Test
    fun `同一行的随机序列每次都一样且落在 0 到 1`() {
        val a = (0..12).map { LyricStyleMath.classicRandom(12.345, 0, it) }
        val b = (0..12).map { LyricStyleMath.classicRandom(12.345, 0, it) }
        assertEquals(a, b)
        assertTrue(a.all { it in 0f..1f })
    }

    @Test
    fun `tilt 行数随字数与概率增长`() {
        val short = LyricStyleMath.determineTiltLineCount(4, 10.0, 0.1f)
        val long = LyricStyleMath.determineTiltLineCount(300, 10.0, 1f)
        assertEquals(1, short)
        assertTrue("长句应至少两段：$long", long >= 2)
    }

    // ---- 经典样式词位 ----

    @Test
    fun `宽度足够时所有词排在同一行`() {
        val layout = LyricStyleMath.buildClassicLine(
            texts = listOf("夜", "行"),
            widths = listOf(30f, 30f),
            seedSeconds = 8.0,
            intensity = AnimationIntensity.NORMAL,
            fontPx = 40f,
            containerWidthPx = 600f,
            rotationEnabled = true,
            wordSpacing = 0.7f,
            legacyLayout = false,
            avoidOverlap = false,
            rtl = false,
            isInterlude = false,
        )
        assertEquals(2, layout.words.size)
        assertEquals(layout.words[0].baseY, layout.words[1].baseY, 0.01f)
        assertEquals(layout.lineHeightPx, layout.contentHeightPx, 0.01f)
    }

    @Test
    fun `宽度不足时换行且行高按行数累加`() {
        val layout = LyricStyleMath.buildClassicLine(
            texts = listOf("夜", "行", "灯"),
            widths = listOf(80f, 80f, 80f),
            seedSeconds = 3.0,
            intensity = AnimationIntensity.NORMAL,
            fontPx = 40f,
            containerWidthPx = 150f,
            rotationEnabled = false,
            wordSpacing = 0.7f,
            legacyLayout = false,
            avoidOverlap = false,
            rtl = false,
            isInterlude = false,
        )
        assertEquals(3, layout.words.size)
        assertTrue(layout.words[1].baseY > layout.words[0].baseY)
        assertTrue(layout.contentHeightPx >= layout.lineHeightPx * 2)
    }

    @Test
    fun `避免重叠只会把词间距撑大`() {
        val base = LyricStyleMath.buildClassicLine(
            texts = listOf("夜", "行"),
            widths = listOf(60f, 60f),
            seedSeconds = 5.0,
            intensity = AnimationIntensity.CHAOTIC,
            fontPx = 40f,
            containerWidthPx = 2000f,
            rotationEnabled = true,
            wordSpacing = 0.7f,
            legacyLayout = false,
            avoidOverlap = false,
            rtl = false,
            isInterlude = false,
        )
        val overlap = LyricStyleMath.buildClassicLine(
            texts = listOf("夜", "行"),
            widths = listOf(60f, 60f),
            seedSeconds = 5.0,
            intensity = AnimationIntensity.CHAOTIC,
            fontPx = 40f,
            containerWidthPx = 2000f,
            rotationEnabled = true,
            wordSpacing = 0.7f,
            legacyLayout = false,
            avoidOverlap = true,
            rtl = false,
            isInterlude = false,
        )
        assertTrue(overlap.words[0].marginEndPx >= base.words[0].marginEndPx)
    }

    @Test
    fun `间奏省略号按上游给 3rem 间距`() {
        val layout = LyricStyleMath.buildClassicLine(
            texts = listOf("......"),
            widths = listOf(90f),
            seedSeconds = 1.0,
            intensity = AnimationIntensity.NORMAL,
            fontPx = 40f,
            containerWidthPx = 800f,
            rotationEnabled = true,
            wordSpacing = 0.7f,
            legacyLayout = false,
            avoidOverlap = false,
            rtl = false,
            isInterlude = true,
        )
        assertEquals(48f, layout.words[0].marginEndPx, 0.01f)
        assertEquals(1.5f, layout.words[0].pose.scale, 0.001f)
    }

    // ---- 经典样式三态 ----

    private val pose = LyricStyleMath.ClassicWordPose(
        offsetX = 12f,
        offsetY = -8f,
        rotate = 3f,
        scale = 1.2f,
        passedRotate = 20f,
    )

    @Test
    fun `未唱的词透明、缩小、甩到配置位之外并多转 20 度`() {
        val frame = LyricStyleMath.classicWordFrame(
            pose = pose,
            nowMs = 1_000L,
            startMs = 5_000L,
            endMs = 6_000L,
            rotationEnabled = true,
            passedAlpha = 0.82f,
        )
        assertEquals(0f, frame.alpha, 0.001f)
        assertEquals(0.5f, frame.scale, 0.001f)
        assertEquals(pose.rotate + 20f, frame.rotate, 0.001f)
        // 上游 waiting：x = config.x + sin(config.y)*100（config.y 被当作弧度直接用）
        assertEquals(pose.offsetX + Math.sin(-8.0).toFloat() * 100f, frame.translationX, 0.01f)
        assertEquals(pose.offsetY + Math.cos(12.0).toFloat() * 50f, frame.translationY, 0.01f)
        assertEquals(10f, frame.blurPx, 0.001f)
    }

    @Test
    fun `正在唱的词在 100ms 内完全不透明并放大 1_4 倍`() {
        val frame = LyricStyleMath.classicWordFrame(
            pose = pose,
            nowMs = 5_500L,
            startMs = 5_000L,
            endMs = 6_000L,
            rotationEnabled = true,
            passedAlpha = 0.82f,
        )
        assertEquals(1f, frame.alpha, 0.001f)
        // spring 在 650ms 时已基本落位，但允许轻微过冲，所以只验证「接近而不是精确等于」。
        assertEquals(pose.scale * LyricStyleMath.GLOW_WORD_ACTIVE_SCALE, frame.scale, 0.08f)
        assertEquals(pose.rotate, frame.rotate, 2f)
        assertEquals(pose.offsetX, frame.translationX, 3f)
        assertEquals(0f, frame.blurPx, 0.001f)
    }

    @Test
    fun `唱过的词在 5 秒里线性转到 passedRotate 且淡到 0_82`() {
        val atStart = LyricStyleMath.classicWordFrame(pose, 6_000L, 5_000L, 6_000L, true, 0.82f)
        val atEnd = LyricStyleMath.classicWordFrame(pose, 11_000L, 5_000L, 6_000L, true, 0.82f)
        assertEquals(0.82f, atEnd.alpha, 0.02f)
        assertEquals(pose.scale, atEnd.scale, 0.02f)
        assertEquals(pose.rotate + pose.passedRotate, atEnd.rotate, 0.02f)
        assertTrue("旋转应随时间单调增加", atEnd.rotate > atStart.rotate)
    }

    @Test
    fun `弹簧解析解从 0 起、单调逼近 1 且会轻微过冲`() {
        assertEquals(0f, LyricStyleMath.springProgress(0), 0.001f)
        val peak = (0..80).maxOf { LyricStyleMath.springProgress(it * 10L) }
        assertTrue("欠阻尼弹簧应过冲：$peak", peak > 1.0f)
        assertEquals(1f, LyricStyleMath.springProgress(1_500L), 0.01f)
    }

    // ---- 设置 ----

    @Test
    fun `样式缺省回落到莫奈`() {
        assertEquals(LyricVisualStyle.MONET, LyricVisualStyle.fromKey(null))
        assertEquals(LyricVisualStyle.TILT, LyricVisualStyle.fromKey("tilt"))
    }

    @Test
    fun `样式调参缺省值与上游默认一致`() {
        val settings = LyricStyleSettings.fromSettings(emptyMap())
        assertTrue(settings.classicWordRotation)
        assertEquals(0.7f, settings.classicWordSpacing, 0.001f)
        assertEquals(1f, settings.classicBreathingFloat, 0.001f)
        assertEquals(0.75f, settings.tiltSplitProbability, 0.001f)
        assertEquals(0.35f, settings.tiltStyleProbability, 0.001f)
        assertNotNull(settings.tiltColorScheme)
    }

    @Test
    fun `非法数值被夹到 0 到 2`() {
        val settings = LyricStyleSettings.fromSettings(
            mapOf(
                LyricStyleKeys.CLASSIC_WORD_SPACING to "9",
                LyricStyleKeys.TILT_SPLIT_PROBABILITY to "-1",
            ),
        )
        assertEquals(2f, settings.classicWordSpacing, 0.001f)
        assertEquals(0f, settings.tiltSplitProbability, 0.001f)
    }
}
