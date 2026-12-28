package org.m1132print

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt

/** "Качество" tab: binarization mode, threshold and tonal correction. */
internal fun LazyListScope.qualitySection(
    draft: PrintSetup,
    busy: Boolean,
    onDraft: (PrintSetup) -> Unit,
    onCommit: (PrintSetup) -> Unit,
) {
    setting(key = "mode") {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SectionHeader(AppText.t("Способ обработки", "Processing mode"))
            Rasterizer.Mode.values().forEach { mode ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = draft.mode == mode,
                            enabled = !busy,
                            role = Role.RadioButton,
                            onClick = { onCommit(draft.copy(mode = mode)) },
                        )
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = draft.mode == mode, onClick = null, enabled = !busy)
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(mode.displayName(), style = MaterialTheme.typography.bodyMedium)
                        Caption(mode.description())
                    }
                }
            }
            Caption(AppText.t("Эти настройки одинаково видны в предпросмотре и на бумаге. Для фотографий лучше всего подходит «Флойд–Стейнберг».",
                "These settings look the same in the preview and on paper. Floyd–Steinberg works best for photos."))
        }
    }

    setting(key = "threshold") {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LabeledSlider(
                label = AppText.t("Граница чёрного", "Black threshold"),
                valueText = draft.threshold.toString(),
                value = draft.threshold.toFloat(),
                range = 64f..224f,
                enabled = !busy,
                onValueChange = { onDraft(draft.copy(threshold = it.roundToInt())) },
                onFinished = { onCommit(draft) },
            )
            Caption(AppText.t("Всё темнее выбранного уровня станет чёрным, светлее — белым.",
                "Anything darker than the selected level becomes black, lighter becomes white."))
        }
    }

    setting(key = "tone") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader(AppText.t("Настройка оттенков", "Tone adjustment"))
            LabeledSlider(
                label = AppText.t("Яркость", "Brightness"),
                valueText = String.format(Locale.ROOT, "%+d", draft.tone.brightness()),
                value = draft.tone.brightness().toFloat(),
                range = Tone.MIN_BRIGHTNESS.toFloat()..Tone.MAX_BRIGHTNESS.toFloat(),
                enabled = !busy,
                onValueChange = {
                    onDraft(draft.copy(tone = Tone(it.roundToInt(), draft.tone.contrast(),
                        draft.tone.gammaPercent(), draft.tone.invert())))
                },
                onFinished = { onCommit(draft) },
            )
            LabeledSlider(
                label = AppText.t("Контраст", "Contrast"),
                valueText = String.format(Locale.ROOT, "%+d", draft.tone.contrast()),
                value = draft.tone.contrast().toFloat(),
                range = Tone.MIN_CONTRAST.toFloat()..Tone.MAX_CONTRAST.toFloat(),
                enabled = !busy,
                onValueChange = {
                    onDraft(draft.copy(tone = Tone(draft.tone.brightness(), it.roundToInt(),
                        draft.tone.gammaPercent(), draft.tone.invert())))
                },
                onFinished = { onCommit(draft) },
            )
            LabeledSlider(
                label = AppText.t("Полутона (гамма)", "Midtones (gamma)"),
                valueText = String.format(Locale.ROOT, "%.2f", draft.tone.gammaPercent() / 100.0),
                value = draft.tone.gammaPercent().toFloat(),
                range = Tone.MIN_GAMMA_PERCENT.toFloat()..Tone.MAX_GAMMA_PERCENT.toFloat(),
                enabled = !busy,
                onValueChange = {
                    onDraft(draft.copy(tone = Tone(draft.tone.brightness(), draft.tone.contrast(),
                        it.roundToInt(), draft.tone.invert())))
                },
                onFinished = { onCommit(draft) },
            )
            InversionRow(draft, busy, onCommit)
        }
    }
}

@Composable
private fun InversionRow(
    draft: PrintSetup,
    busy: Boolean,
    onCommit: (PrintSetup) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().toggleable(
            value = draft.tone.invert(),
            enabled = !busy,
            role = Role.Switch,
            onValueChange = {
                onCommit(draft.copy(tone = Tone(draft.tone.brightness(), draft.tone.contrast(),
                    draft.tone.gammaPercent(), it)))
            },
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            AppText.t("Негатив (инверсия цветов)", "Negative (invert colors)"),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
        )
        Switch(
            checked = draft.tone.invert(),
            onCheckedChange = null,
            enabled = !busy,
        )
    }
}
