package org.m1132print

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * "Страница" tab. Each logical block is one lazy item, so the sheet can be scrolled by a lazy list that
 * never hands its vertical drag to the bottom sheet.
 */
internal fun LazyListScope.pageSection(
    draft: PrintSetup,
    canNUp: Boolean,
    contentTransformEnabled: Boolean,
    busy: Boolean,
    onDraft: (PrintSetup) -> Unit,
    onCommit: (PrintSetup) -> Unit,
) {
    setting(key = "paper") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionHeader(AppText.t("Бумага", "Paper"), Modifier.weight(1f))
            Text(AppText.t("A4 · 210 × 297 мм", "A4 · 210 × 297 mm"), style = MaterialTheme.typography.bodyMedium)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader(AppText.t("Ориентация", "Orientation"))
            SegmentedChoice(
                options = PageLayout.Orientation.values().map { it to it.displayName() },
                selected = draft.layout.orientation(),
                enabled = contentTransformEnabled && !busy,
                onSelect = {
                    onCommit(draft.copy(layout = PageLayout(
                        draft.layout.fit(), it, draft.layout.marginMm())))
                },
            )
            Caption(
                when {
                    draft.perSheet > 1 -> AppText.t("Несколько страниц на листе всегда уменьшаются по размеру ячейки.",
                        "Multiple pages per sheet are always scaled to fit the cell.")
                    contentTransformEnabled -> AppText.t("Поворачивается содержимое, лист остаётся вертикальным A4.",
                        "The content is rotated; the sheet stays portrait A4.")
                    else -> AppText.t("Текст и таблицы подстраиваются под ширину страницы, поэтому здесь ориентация не меняется.",
                        "Text and tables reflow to the page width, so orientation cannot be changed here.")
                },
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader(AppText.t("Масштаб", "Scale"))
            SegmentedChoice(
                options = PageLayout.Fit.values().map { it to it.displayName() },
                selected = draft.layout.fit(),
                enabled = contentTransformEnabled && !busy,
                onSelect = {
                    onCommit(draft.copy(layout = PageLayout(
                        it, draft.layout.orientation(), draft.layout.marginMm())))
                },
            )
        }
        LabeledSlider(
            label = AppText.t("Дополнительные поля", "Extra margins"),
            valueText = AppText.fmt("%d мм", "%d mm", draft.layout.marginMm()),
            value = draft.layout.marginMm().toFloat(),
            range = PageLayout.MIN_MARGIN_MM.toFloat()..PageLayout.MAX_MARGIN_MM.toFloat(),
            enabled = !busy,
            onValueChange = {
                onDraft(draft.copy(layout = PageLayout(
                    draft.layout.fit(), draft.layout.orientation(), it.roundToInt())))
            },
            onFinished = { onCommit(draft) },
        )
    }

    setting(key = "nup") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader(AppText.t("Страниц на листе", "Pages per sheet"))
            SegmentedChoice(
                options = listOf(1 to "1", 2 to "2", 4 to "4", 9 to "9"),
                selected = draft.perSheet,
                enabled = canNUp && !busy,
                onSelect = { onCommit(draft.copy(perSheet = it, pages = "")) },
            )
            if (!canNUp) {
                Caption(AppText.t("Несколько страниц на листе доступны только для изображений. PDF, текст и таблицы печатаются по одной странице.",
                    "Multiple pages per sheet are available for images only. PDF, text and tables print one page per sheet."))
            }
        }
        OutlinedTextField(
            value = draft.pages,
            onValueChange = { onDraft(draft.copy(pages = it)) },
            label = { Text(if (draft.perSheet > 1) AppText.t("Диапазон листов", "Sheet range") else AppText.t("Диапазон страниц", "Page range")) },
            placeholder = { Text(AppText.t("все или 1–3, 5", "all or 1–3, 5")) },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                AppText.t("Копии", "Copies"),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
            )
            Stepper(
                value = draft.copies,
                decreaseLabel = AppText.t("Уменьшить число копий", "Decrease copies"),
                increaseLabel = AppText.t("Увеличить число копий", "Increase copies"),
                min = PrintSettings.MIN_COPIES,
                max = PrintSettings.MAX_COPIES,
                enabled = !busy,
                onChange = { onCommit(draft.copy(copies = it)) },
            )
        }
    }
}
