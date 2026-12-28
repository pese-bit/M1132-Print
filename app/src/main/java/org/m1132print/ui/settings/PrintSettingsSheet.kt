package org.m1132print

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp

/** Draft of everything the print settings screen controls; persisted through PrintPreferences. */
internal data class PrintSetup(
    val layout: PageLayout,
    val mode: Rasterizer.Mode,
    val threshold: Int,
    val econo: Boolean,
    val tone: Tone,
    val density: Int,
    val pages: String,
    val copies: Int,
    val perSheet: Int,
)

internal fun defaultPrintSetup(perSheet: Int, mode: Rasterizer.Mode): PrintSetup {
    return PrintSetup(
        layout = PageLayout.DEFAULT,
        mode = mode,
        threshold = 128,
        econo = false,
        tone = Tone.DEFAULT,
        density = 3,
        pages = "",
        copies = 1,
        perSheet = perSheet,
    )
}

/**
 * Material 3 bottom sheet with the full print settings set.
 *
 * The sheet owns a draft. Slider movement only updates that draft; [onCommit] is called on chip/switch
 * changes, on slider release and when the sheet is dismissed. The main screen therefore never re-renders
 * behind the sheet while a slider is being dragged.
 *
 * Sheet drag gestures are disabled on purpose: the lazy list inside owns the vertical gesture. Height comes
 * from the window, not from the animated sheet, so scrolling cannot make the sheet resize and bounce.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PrintSettingsSheet(
    initial: PrintSetup,
    pageCount: Int,
    canNUp: Boolean,
    contentTransformEnabled: Boolean,
    busy: Boolean,
    resetSetup: PrintSetup,
    onCommit: (PrintSetup) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember { mutableStateOf(initial) }
    var tab by rememberSaveable { mutableIntStateOf(0) }

    fun draftOnly(update: PrintSetup) {
        draft = update
    }

    fun commit(update: PrintSetup) {
        draft = update
        onCommit(update)
    }

    fun finish() {
        onCommit(draft)
        onDismiss()
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val pixels = LocalWindowInfo.current.containerSize.height
    val sheetHeight = with(LocalDensity.current) { pixels.toDp() * 0.9f }

    ModalBottomSheet(
        onDismissRequest = { finish() },
        sheetState = sheetState,
        sheetGesturesEnabled = false,
        containerColor = MaterialTheme.colorScheme.background,
        dragHandle = {},
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .height(sheetHeight)
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (sheetHeight > 400.dp) {
                Text(AppText.t("Настройки печати", "Print settings"), style = MaterialTheme.typography.headlineSmall)
                Text(
                    "A4 · " + if (draft.perSheet > 1) {
                        AppText.count(pageCount, "лист", "листа", "листов", "sheet", "sheets")
                    } else {
                        AppText.count(pageCount, "страница", "страницы", "страниц", "page", "pages")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TabRow(
                containerColor = MaterialTheme.colorScheme.background,
                selectedTabIndex = tab,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(AppText.t("Лист", "Page")) })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(AppText.t("Качество", "Quality")) })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text(AppText.t("Тонер", "Toner")) })
            }
            LazyColumn(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (tab) {
                    0 -> pageSection(draft, canNUp, contentTransformEnabled, busy, ::draftOnly, ::commit)
                    1 -> qualitySection(draft, busy, ::draftOnly, ::commit)
                    else -> outputSection(draft, busy, ::commit)
                }
            }
            HorizontalDivider()
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextButton(
                    onClick = { commit(resetSetup) },
                    enabled = !busy,
                    modifier = Modifier.weight(0.8f),
                ) { Text(AppText.t("Сбросить", "Reset")) }
                Button(onClick = { finish() }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text(AppText.t("Готово", "Done")) }
            }
        }
    }
}
