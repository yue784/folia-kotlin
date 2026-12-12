package dev.folia.domain.model

/**
 * 播放页歌词样式。id 与上游 `src/types/visualizerModes.ts` 的 mode 字符串一致，
 * 设置里存 id，跨端配置可以对得上。
 *
 * 本轮收录**纯 2D 文本**的五种：`monet`（已有）、`classic`、`still`、`tilt`、`partita`。
 * 上游剩下的 cappella（聊天气泡）/ claddagh（环形排字）/ cadenza、fume（Canvas 绘制）/
 * diorama、hanabi、lumiere、machi、metaphor、nebbia、pendolo、sonnet、tempera（WebGL / Pixi）
 * 都不是「纯 Compose 文本」，不在本批。
 */
enum class LyricVisualStyle(val key: String, val label: String, val hint: String) {
    /** 莫奈：左侧歌词列 + 左上曲目块，逐字点亮 + 脉冲（本仓库既有实现）。 */
    MONET("monet", "莫奈", "左侧歌词列，逐字点亮"),

    /** 流光：单行居中，词各自从随机方向飞入、弹簧落位（上游 `classic`）。 */
    CLASSIC("classic", "流光", "单行居中，逐词飞入"),

    /** 静止：三行静态歌词，当前行放大（上游 `still`）。 */
    STILL("still", "静止", "三行静态，低占用"),

    /** 倾诉：一行拆 1~4 段，主行水平、副行斜体错落（上游 `tilt`）。 */
    TILT("tilt", "倾诉", "主行水平，副行倾斜"),

    /** 云阶：一行切成若干块，竖向码成一列、左右交错（上游 `partita`）。 */
    PARTITA("partita", "云阶", "分块竖排，左右错落"),

    ;

    companion object {
        fun fromKey(key: String?): LyricVisualStyle =
            entries.firstOrNull { it.key == key } ?: MONET
    }
}

/** 歌词样式的持久化键与各样式自有的调参键（与上游 localStorage 键同风格）。 */
object LyricStyleKeys {
    /** 当前样式 id，取值见 [LyricVisualStyle.key]。 */
    const val STYLE = "lyric_visual_style"

    // ---- classic（上游 `classic_tuning`）----
    const val CLASSIC_WORD_ROTATION = "classic_word_rotation"
    const val CLASSIC_BREATHING_FLOAT = "classic_breathing_float"
    const val CLASSIC_WORD_SPACING = "classic_word_spacing"
    const val CLASSIC_AVOID_OVERLAP = "classic_avoid_overlap"
    const val CLASSIC_LEGACY_LAYOUT = "classic_legacy_layout"

    // ---- tilt（上游 `tilt_tuning`）----
    const val TILT_SPLIT_PROBABILITY = "tilt_split_probability"
    const val TILT_STYLE_PROBABILITY = "tilt_style_probability"
    const val TILT_COLOR_SCHEME = "tilt_color_scheme"

    // ---- partita（上游 `partita_tuning`）----
    const val PARTITA_GUIDE_LINES = "partita_guide_lines"
    const val PARTITA_SEMANTIC_LAYOUT = "partita_semantic_layout"
    const val PARTITA_STAGGER_MIN = "partita_stagger_min"
    const val PARTITA_STAGGER_MAX = "partita_stagger_max"
    const val PARTITA_AVOID_OVERLAP = "partita_avoid_overlap"
}

/** tilt 的四种配色（上游 `TiltColorScheme`），取值与上游一致。 */
enum class TiltColorScheme(val key: String, val label: String) {
    DEFAULT("default", "主色 / 强调"),
    SWAP("swap", "强调 / 主色"),
    ACCENT_ALL("accentAll", "全强调色"),
    PRIMARY_ALL("primaryAll", "全主色"),
    ;

    companion object {
        fun fromKey(key: String?): TiltColorScheme =
            entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/**
 * 非莫奈样式的调参快照。
 *
 * 默认值逐项取自上游 `src/types.ts`：
 *  - `DEFAULT_CLASSIC_TUNING`：rotation=true / breathingFloat=1 / legacy=false / spacing=0.7 / avoidOverlap=false
 *  - `DEFAULT_TILT_TUNING`：splitProbability=0.75 / tiltStyleProbability=0.35 / colorScheme='default'
 *  - `DEFAULT_PARTITA_TUNING`：showGuideLines=true / useSemanticLayout=true / staggerMin=20 /
 *    staggerMax=100 / avoidOverlap=false
 */
data class LyricStyleSettings(
    val classicWordRotation: Boolean = true,
    val classicBreathingFloat: Float = 1f,
    val classicWordSpacing: Float = 0.7f,
    val classicAvoidOverlap: Boolean = false,
    val classicLegacyLayout: Boolean = false,
    val tiltSplitProbability: Float = 0.75f,
    val tiltStyleProbability: Float = 0.35f,
    val tiltColorScheme: TiltColorScheme = TiltColorScheme.DEFAULT,

    // ---- partita ----
    /** 块左侧/右侧的引导线（上游 `showGuideLines`，默认开）。 */
    val partitaGuideLines: Boolean = true,
    /** 先按语义合词再切块（上游 `useSemanticLayout`，默认开）。 */
    val partitaSemanticLayout: Boolean = true,
    /** 左右交错的最小/最大幅度（上游 20 / 100，单位 CSS px）。 */
    val partitaStaggerMin: Float = 20f,
    val partitaStaggerMax: Float = 100f,
    /** 打开后块与块之间按词的旋转包围盒补间距（上游 `avoidOverlap`，默认关）。 */
    val partitaAvoidOverlap: Boolean = false,
) {
    companion object {
        val DEFAULT = LyricStyleSettings()

        fun fromSettings(settings: Map<String, String>): LyricStyleSettings {
            val base = DEFAULT
            fun flag(key: String, fallback: Boolean) = settings[key]?.let { it == "true" } ?: fallback
            fun range(key: String, fallback: Float) =
                settings[key]?.toFloatOrNull()?.coerceIn(0f, 2f) ?: fallback
            return LyricStyleSettings(
                classicWordRotation = flag(LyricStyleKeys.CLASSIC_WORD_ROTATION, base.classicWordRotation),
                classicBreathingFloat = range(
                    LyricStyleKeys.CLASSIC_BREATHING_FLOAT,
                    base.classicBreathingFloat,
                ),
                classicWordSpacing = range(LyricStyleKeys.CLASSIC_WORD_SPACING, base.classicWordSpacing),
                classicAvoidOverlap = flag(
                    LyricStyleKeys.CLASSIC_AVOID_OVERLAP,
                    base.classicAvoidOverlap,
                ),
                classicLegacyLayout = flag(
                    LyricStyleKeys.CLASSIC_LEGACY_LAYOUT,
                    base.classicLegacyLayout,
                ),
                tiltSplitProbability = settings[LyricStyleKeys.TILT_SPLIT_PROBABILITY]
                    ?.toFloatOrNull()?.coerceIn(0f, 1f) ?: base.tiltSplitProbability,
                tiltStyleProbability = settings[LyricStyleKeys.TILT_STYLE_PROBABILITY]
                    ?.toFloatOrNull()?.coerceIn(0f, 1f) ?: base.tiltStyleProbability,
                tiltColorScheme = TiltColorScheme.fromKey(settings[LyricStyleKeys.TILT_COLOR_SCHEME]),
                partitaGuideLines = flag(LyricStyleKeys.PARTITA_GUIDE_LINES, base.partitaGuideLines),
                partitaSemanticLayout = flag(
                    LyricStyleKeys.PARTITA_SEMANTIC_LAYOUT,
                    base.partitaSemanticLayout,
                ),
                // 上游把两个交错值夹在 0..180，且小的在前（`resolvePartitaTuning`）。
                partitaStaggerMin = settings[LyricStyleKeys.PARTITA_STAGGER_MIN]
                    ?.toFloatOrNull()?.coerceIn(0f, 180f) ?: base.partitaStaggerMin,
                partitaStaggerMax = settings[LyricStyleKeys.PARTITA_STAGGER_MAX]
                    ?.toFloatOrNull()?.coerceIn(0f, 180f) ?: base.partitaStaggerMax,
                partitaAvoidOverlap = flag(
                    LyricStyleKeys.PARTITA_AVOID_OVERLAP,
                    base.partitaAvoidOverlap,
                ),
            )
        }
    }
}
