package dev.folia.player.ui.feature.playerpanel

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.folia.domain.model.LyricStyleKeys
import dev.folia.domain.model.LyricStyleSettings
import dev.folia.domain.model.LyricVisualStyle
import dev.folia.domain.model.MonetBackgroundLayout
import dev.folia.domain.model.MonetKeys
import dev.folia.domain.model.TiltColorScheme
import dev.folia.domain.model.MonetLyricFontStyle
import dev.folia.domain.model.MonetVisuals
import dev.folia.player.ui.kit.FoliaSegmented
import dev.folia.player.ui.kit.FoliaSlider
import dev.folia.player.ui.kit.FoliaTextButton
import dev.folia.player.ui.kit.FoliaToggle
import dev.folia.player.ui.theme.FoliaSpacing
import dev.folia.player.ui.theme.FoliaTheme
import dev.folia.player.ui.theme.FoliaType

/**
 * 歌词页签：**莫奈歌词动效 + 排版参数 + 智能动感 + 背景**。
 *
 * 面板写通用设置表（[dev.folia.domain.repository.SettingsRepository]），播放页用
 * `MonetVisuals.fromSettings` 读同一份键，改完即时生效、退出重进也保留。
 */
@Composable
fun PanelLyricsTab(
    visuals: MonetVisuals,
    style: LyricVisualStyle,
    styleSettings: LyricStyleSettings,
    onSetting: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FoliaTheme.colors
    Column(modifier = modifier.fillMaxWidth()) {
        // ---- 歌词样式 ----
        PanelSectionLabel("歌词样式")
        FoliaSegmented(
            options = LyricVisualStyle.entries,
            selected = style,
            onSelect = { visual -> onSetting(LyricStyleKeys.STYLE, visual.key) },
            label = { visual -> visual.label },
        )
        Text(
            text = style.hint,
            color = colors.textSecondary,
            fontSize = FoliaType.tag,
            modifier = Modifier.padding(top = 2.dp),
        )

        when (style) {
            LyricVisualStyle.CLASSIC -> {
                Spacer(Modifier.height(FoliaSpacing.sm))
                ToggleRow(
                    label = "逐词旋转",
                    checked = styleSettings.classicWordRotation,
                    onCheckedChange = { onSetting(LyricStyleKeys.CLASSIC_WORD_ROTATION, it.toString()) },
                )
                SliderRow(
                    label = "词间距",
                    valueText = String.format("%.2f", styleSettings.classicWordSpacing),
                    value = styleSettings.classicWordSpacing,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.CLASSIC_WORD_SPACING, it.toString()) },
                )
                SliderRow(
                    label = "呼吸浮动",
                    valueText = "${(styleSettings.classicBreathingFloat * 100).toInt()}%",
                    value = styleSettings.classicBreathingFloat,
                    range = 0f..2f,
                    onCommit = { onSetting(LyricStyleKeys.CLASSIC_BREATHING_FLOAT, it.toString()) },
                )
                ToggleRow(
                    label = "避免词重叠",
                    checked = styleSettings.classicAvoidOverlap,
                    onCheckedChange = { onSetting(LyricStyleKeys.CLASSIC_AVOID_OVERLAP, it.toString()) },
                )
            }

            LyricVisualStyle.TILT -> {
                Spacer(Modifier.height(FoliaSpacing.sm))
                SliderRow(
                    label = "断行概率",
                    valueText = "${(styleSettings.tiltSplitProbability * 100).toInt()}%",
                    value = styleSettings.tiltSplitProbability,
                    range = 0f..1f,
                    onCommit = { onSetting(LyricStyleKeys.TILT_SPLIT_PROBABILITY, it.toString()) },
                )
                SliderRow(
                    label = "斜体行概率",
                    valueText = "${(styleSettings.tiltStyleProbability * 100).toInt()}%",
                    value = styleSettings.tiltStyleProbability,
                    range = 0f..1f,
                    onCommit = { onSetting(LyricStyleKeys.TILT_STYLE_PROBABILITY, it.toString()) },
                )
                Spacer(Modifier.height(FoliaSpacing.sm))
                FoliaSegmented(
                    options = TiltColorScheme.entries,
                    selected = styleSettings.tiltColorScheme,
                    onSelect = { scheme -> onSetting(LyricStyleKeys.TILT_COLOR_SCHEME, scheme.key) },
                    label = { scheme -> scheme.label },
                )
            }

            LyricVisualStyle.PARTITA -> {
                Spacer(Modifier.height(FoliaSpacing.sm))
                ToggleRow(
                    label = "引导线",
                    checked = styleSettings.partitaGuideLines,
                    onCheckedChange = { onSetting(LyricStyleKeys.PARTITA_GUIDE_LINES, it.toString()) },
                )
                ToggleRow(
                    label = "语义合词",
                    checked = styleSettings.partitaSemanticLayout,
                    onCheckedChange = { onSetting(LyricStyleKeys.PARTITA_SEMANTIC_LAYOUT, it.toString()) },
                )
                SliderRow(
                    label = "交错幅度 · 下限",
                    valueText = "${styleSettings.partitaStaggerMin.toInt()}",
                    value = styleSettings.partitaStaggerMin,
                    range = 0f..180f,
                    onCommit = { onSetting(LyricStyleKeys.PARTITA_STAGGER_MIN, it.toString()) },
                )
                SliderRow(
                    label = "交错幅度 · 上限",
                    valueText = "${styleSettings.partitaStaggerMax.toInt()}",
                    value = styleSettings.partitaStaggerMax,
                    range = 0f..180f,
                    onCommit = { onSetting(LyricStyleKeys.PARTITA_STAGGER_MAX, it.toString()) },
                )
                ToggleRow(
                    label = "避免块重叠",
                    checked = styleSettings.partitaAvoidOverlap,
                    onCheckedChange = { onSetting(LyricStyleKeys.PARTITA_AVOID_OVERLAP, it.toString()) },
                )
            }

            else -> Unit
        }

        // ---- 歌词动效 ----
        PanelSectionLabel("歌词动效")
        ToggleRow(
            label = "逐字弹跳",
            checked = visuals.wordBounceEnabled,
            onCheckedChange = { onSetting(MonetKeys.WORD_BOUNCE, it.toString()) },
        )

        // ---- 共用排版 ----
        Spacer(Modifier.height(FoliaSpacing.md))
        PanelSectionLabel("歌词字体")
        FoliaSegmented(
            options = MonetLyricFontStyle.entries,
            selected = visuals.lyricFontStyle,
            onSelect = { style -> onSetting(MonetKeys.LYRIC_FONT_STYLE, style.key) },
            label = { style ->
                when (style) {
                    MonetLyricFontStyle.SERIF -> "四季春"
                    MonetLyricFontStyle.SANS -> "黑体"
                    MonetLyricFontStyle.MONO -> "等宽"
                }
            },
        )

        Spacer(Modifier.height(FoliaSpacing.md))
        SliderRow(
            label = "字号",
            valueText = "${(visuals.fontScale * 100).toInt()}%",
            value = visuals.fontScale,
            range = 0.7f..1.9f,
            onCommit = { onSetting(MonetKeys.LYRIC_FONT_SCALE, it.toString()) },
        )

        Spacer(Modifier.height(FoliaSpacing.sm))
        ToggleRow(
            label = "显示罗马音",
            checked = visuals.showRomanization,
            onCheckedChange = { onSetting(MonetKeys.SHOW_ROMANIZATION, it.toString()) },
        )
        ToggleRow(
            label = "显示翻译",
            checked = visuals.showTranslation,
            onCheckedChange = { onSetting(MonetKeys.SHOW_TRANSLATION, it.toString()) },
        )

        // ---- 智能动感 ----
        Spacer(Modifier.height(FoliaSpacing.md))
        PanelSectionLabel("智能动感")
        ToggleRow(
            label = "随拍律动",
            checked = visuals.beatReactive,
            onCheckedChange = { on ->
                onSetting(MonetKeys.BEAT_REACTIVE, on.toString())
                // 第一次打开时给一个能看出来的默认强度，否则开关打开却毫无变化。
                if (on && visuals.beatIntensity <= 0f) {
                    onSetting(MonetKeys.BEAT_INTENSITY, "0.6")
                }
            },
        )
        if (visuals.beatReactive) {
            SliderRow(
                label = "律动强度",
                valueText = "${(visuals.beatIntensity * 100).toInt()}%",
                value = visuals.beatIntensity,
                range = 0f..1f,
                onCommit = { onSetting(MonetKeys.BEAT_INTENSITY, it.toString()) },
            )
        }
        Text(
            text = "背景、封面卡与歌词跟着低频上浮、放大。",
            color = colors.textSecondary,
            fontSize = FoliaType.tag,
            modifier = Modifier.padding(top = 2.dp),
        )

        // ---- 背景 ----
        Spacer(Modifier.height(FoliaSpacing.md))
        PanelSectionLabel("背景类型")
        FoliaSegmented(
            options = listOf(MonetBackgroundLayout.HALF_PANE_GRADIENT, MonetBackgroundLayout.FULL_OVERLAY),
            selected = visuals.backgroundLayout,
            onSelect = { layout ->
                onSetting(
                    MonetKeys.BACKGROUND_LAYOUT,
                    if (layout == MonetBackgroundLayout.FULL_OVERLAY) "full" else "half",
                )
            },
            label = { layout ->
                when (layout) {
                    MonetBackgroundLayout.HALF_PANE_GRADIENT -> "莫奈"
                    MonetBackgroundLayout.FULL_OVERLAY -> "整幅"
                }
            },
        )

        Spacer(Modifier.height(FoliaSpacing.sm))
        ToggleRow(
            label = "缓慢漂移",
            checked = visuals.backgroundDriftEnabled,
            onCheckedChange = { onSetting(MonetKeys.BACKGROUND_DRIFT, it.toString()) },
        )
        if (visuals.backgroundDriftEnabled) {
            SliderRow(
                label = "漂移强度",
                valueText = "${(visuals.backgroundDriftStrength * 100).toInt()}%",
                value = visuals.backgroundDriftStrength,
                range = 0f..1f,
                onCommit = { onSetting(MonetKeys.BACKGROUND_DRIFT_STRENGTH, it.toString()) },
            )
        }
        ToggleRow(
            label = "斜纹质感",
            checked = visuals.backgroundStreaksEnabled,
            onCheckedChange = { onSetting(MonetKeys.BACKGROUND_STREAKS, it.toString()) },
        )

        // 自定义背景图：不选就用当前曲目封面。选过的图会被持久授权，重启后仍能读。
        Spacer(Modifier.height(FoliaSpacing.sm))
        val context = LocalContext.current
        val pickImage = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
                onSetting(MonetKeys.BACKGROUND_IMAGE, uri.toString())
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "背景图片",
                color = colors.primary,
                fontSize = FoliaType.row,
                modifier = Modifier.weight(1f),
            )
            FoliaTextButton(
                text = if (visuals.customBackgroundUri == null) "选择图片" else "更换图片",
                onClick = { pickImage.launch(arrayOf("image/*")) },
                color = colors.accent,
            )
            if (visuals.customBackgroundUri != null) {
                Spacer(Modifier.width(FoliaSpacing.xs))
                FoliaTextButton(
                    text = "用封面",
                    onClick = { onSetting(MonetKeys.BACKGROUND_IMAGE, "") },
                    color = colors.textSecondary,
                )
            }
        }

        // ---- 音频可视化 ----
        Spacer(Modifier.height(FoliaSpacing.md))
        PanelSectionLabel("音频可视化")
        ToggleRow(
            label = "底部频谱条",
            checked = visuals.showAudioVisualization,
            onCheckedChange = { onSetting(MonetKeys.SHOW_AUDIO_VISUALIZATION, it.toString()) },
        )

        Spacer(Modifier.height(FoliaSpacing.md))
        Row(horizontalArrangement = Arrangement.spacedBy(FoliaSpacing.sm)) {
            FoliaTextButton(
                text = "恢复默认",
                onClick = {
                    onSetting(LyricStyleKeys.STYLE, LyricVisualStyle.MONET.key)
                    onSetting(LyricStyleKeys.CLASSIC_WORD_ROTATION, "true")
                    onSetting(LyricStyleKeys.CLASSIC_WORD_SPACING, "0.7")
                    onSetting(LyricStyleKeys.CLASSIC_BREATHING_FLOAT, "1")
                    onSetting(LyricStyleKeys.CLASSIC_AVOID_OVERLAP, "false")
                    onSetting(LyricStyleKeys.TILT_SPLIT_PROBABILITY, "0.75")
                    onSetting(LyricStyleKeys.TILT_STYLE_PROBABILITY, "0.35")
                    onSetting(LyricStyleKeys.TILT_COLOR_SCHEME, TiltColorScheme.DEFAULT.key)
                    onSetting(LyricStyleKeys.PARTITA_GUIDE_LINES, "true")
                    onSetting(LyricStyleKeys.PARTITA_SEMANTIC_LAYOUT, "true")
                    onSetting(LyricStyleKeys.PARTITA_STAGGER_MIN, "20")
                    onSetting(LyricStyleKeys.PARTITA_STAGGER_MAX, "100")
                    onSetting(LyricStyleKeys.PARTITA_AVOID_OVERLAP, "false")
                    onSetting(MonetKeys.LYRIC_FONT_STYLE, MonetLyricFontStyle.SERIF.key)
                    onSetting(MonetKeys.LYRIC_FONT_SCALE, MonetVisuals.DEFAULT.fontScale.toString())
                    onSetting(MonetKeys.SHOW_ROMANIZATION, "true")
                    onSetting(MonetKeys.SHOW_TRANSLATION, "true")
                    onSetting(MonetKeys.WORD_BOUNCE, "true")
                    onSetting(MonetKeys.BEAT_REACTIVE, "false")
                    onSetting(MonetKeys.BEAT_INTENSITY, "0")
                    onSetting(MonetKeys.BACKGROUND_LAYOUT, "half")
                    onSetting(MonetKeys.BACKGROUND_IMAGE, "")
                    onSetting(MonetKeys.BACKGROUND_DRIFT, "true")
                    onSetting(MonetKeys.BACKGROUND_DRIFT_STRENGTH, MonetVisuals.DEFAULT.backgroundDriftStrength.toString())
                    onSetting(MonetKeys.BACKGROUND_STREAKS, "true")
                    onSetting(MonetKeys.SHOW_AUDIO_VISUALIZATION, "true")
                },
                color = colors.textSecondary,
            )
        }
    }
}

/**
 * 带标签与数值的滑条行。拖动时只改本地草稿，抬手才落库——避免把 DataStore 写入
 * 拉到每一帧（拖动一次会写上百次）。
 */
@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onCommit: (Float) -> Unit,
) {
    val colors = FoliaTheme.colors
    var draft by remember(value) { mutableStateOf(value) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                color = colors.primary,
                fontSize = FoliaType.row,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueText,
                color = colors.textSecondary,
                fontSize = FoliaType.tag,
            )
        }
        FoliaSlider(
            value = draft,
            onValueChange = { draft = it },
            onValueChangeFinished = { onCommit(draft) },
            valueRange = range,
            modifier = Modifier.height(32.dp),
        )
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            color = FoliaTheme.colors.primary,
            fontSize = FoliaType.row,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(FoliaSpacing.sm))
        FoliaToggle(checked = checked, onCheckedChange = onCheckedChange)
    }
}
