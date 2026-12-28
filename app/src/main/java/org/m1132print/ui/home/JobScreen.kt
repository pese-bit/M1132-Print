package org.m1132print

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
internal fun ResultLabel(outcome: JobOutcome, bytes: Long) {
    val color = when {
        outcome.confirmed() -> successColor()
        outcome == JobOutcome.FAILED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.tertiary
    }
    Text(outcome.displayName().replaceFirstChar { it.uppercase() }, color = color)
    if (JobPresentation.partial(outcome, bytes)) {
        Caption(AppText.t(
            "Печать могла прерваться на середине. Проверьте, какие листы уже вышли.",
            "Printing may have stopped halfway. Check which sheets have already come out.",
        ))
    } else if (outcome == JobOutcome.TRANSFERRED_STATUS_UNKNOWN) {
        Caption(AppText.t(
            "Принтер не подтвердил печать. Проверьте листы, прежде чем печатать снова.",
            "The printer did not confirm the print. Check the sheets before printing again.",
        ))
    }
}

@Composable
internal fun JobScreen(c: MainController, onHistory: () -> Unit = {}) {
    val done = c.outcome.takeUnless { c.busy || c.loading }
    var confirm by remember(c.busy) { mutableStateOf(false) }
    BackHandler(enabled = done != null) { c.outcome = null }
    Scaffold { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Spacer(Modifier.height(32.dp))
            val icon = when {
                c.loading -> R.drawable.ic_file
                done == null -> R.drawable.ic_print
                done.confirmed() -> R.drawable.ic_check
                done == JobOutcome.CANCELLED_BEFORE_TRANSFER -> R.drawable.ic_close
                done == JobOutcome.TRANSFERRED_STATUS_UNKNOWN -> R.drawable.ic_clock
                else -> R.drawable.ic_alert
            }
            Mark(icon, done?.confirmed() == true, large = true)
            Text(when {
                c.cancellingImport -> AppText.t("Отменяем открытие…", "Cancelling opening…")
                c.loading -> AppText.t("Открываем документ…", "Opening document…")
                done != null -> when {
                    done.confirmed() -> AppText.t("Печать завершена", "Printing complete")
                    done == JobOutcome.FAILED -> AppText.t("Печать не удалась", "Printing failed")
                    done == JobOutcome.CANCELLED_BEFORE_TRANSFER -> AppText.t("Печать отменена", "Printing cancelled")
                    else -> AppText.t("Проверьте листы", "Check the sheets")
                }
                c.progress.state() == PrintJobState.AWAITING_DEVICE ->
                    AppText.t("Ожидаем подтверждение принтера", "Waiting for printer confirmation")
                else -> AppText.t("Печатаем документ", "Printing document")
            }, style = MaterialTheme.typography.titleLarge)
            if (done == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!c.loading) {
                if (done != null) ResultLabel(done, c.progress.bytesSent())
                Text(c.status, textAlign = TextAlign.Center)
                c.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Panel {
                    SectionHeader("HP LaserJet M1132")
                    val p = c.progress
                    if (p.pagesTotal() > 0) Text(AppText.fmt(
                        "Подготовлено страниц: %d из %d",
                        "Pages prepared: %d of %d",
                        p.pagesDone(), p.pagesTotal(),
                    ))
                    Caption(AppText.fmt(
                        "Отправлено в принтер: %s",
                        "Sent to printer: %s",
                        PageSources.humanBytes(p.bytesSent()),
                    ))
                }
            }
            if (done != null) {
                Button({ c.outcome = null }, Modifier.fillMaxWidth()) {
                    Text(AppText.t("На главный экран", "Back to main screen"))
                }
                TextButton(onHistory) { Text(AppText.t("История заданий", "Job history")) }
            } else {
                FilledTonalButton({ if (c.loading) c.cancel() else confirm = true },
                    Modifier.fillMaxWidth(), enabled = !c.cancellingImport) {
                    Text(if (c.loading) AppText.t("Отменить открытие", "Cancel opening")
                        else AppText.t("Остановить печать", "Stop printing"))
                }
            }
        }
    }
    if (confirm && c.busy) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(AppText.t("Остановить печать?", "Stop printing?")) },
        text = { Text(AppText.t(
            "Уже отправленные страницы могут выйти из принтера. После отмены проверьте лоток и готовые листы.",
            "Pages already sent may still come out of the printer. After cancelling, check the tray and the output sheets.",
        )) },
        confirmButton = { TextButton({ confirm = false; c.cancel() }) {
            Text(AppText.t("Остановить печать", "Stop printing"))
        } },
        dismissButton = { TextButton({ confirm = false }) { Text(AppText.t("Продолжить", "Continue")) } },
    )
}
