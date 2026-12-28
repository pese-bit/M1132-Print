package org.m1132print

import androidx.activity.compose.LocalActivity
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private enum class PrinterPage { DEVICE, REPORT, TEST, HISTORY }

@Composable
internal fun DiagnosticsScreen(controller: DiagnosticsController) {
    val activity = LocalActivity.current
    var zoom by remember(controller.testPreview) { mutableStateOf(false) }
    var page by remember { mutableStateOf(PrinterPage.DEVICE) }
    fun back() {
        if (page == PrinterPage.DEVICE) activity?.finish() else page = PrinterPage.DEVICE
    }
    if (page == PrinterPage.HISTORY) {
        HistoryScreen(::back)
        return
    }
    val title = when (page) {
        PrinterPage.TEST -> AppText.t("Тестовая страница", "Test page")
        PrinterPage.REPORT -> AppText.t("Отчёт о принтере", "Printer report")
        else -> AppText.t("Принтер и диагностика", "Printer and diagnostics")
    }
    Screen(title, ::back) { padding ->
        key(page) {
            Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (page) {
                    PrinterPage.REPORT -> Report(controller.reportText)
                    PrinterPage.TEST -> {
                        val image = controller.testPreview
                        if (image != null) {
                            Image(image, AppText.t("Предпросмотр тестовой страницы", "Test page preview"),
                                Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(210f / 297f)
                                    .background(Color.White).clickable(onClickLabel = AppText.t("Увеличить", "Zoom in")) { zoom = true })
                            if (zoom) ZoomPreview(image, AppText.t("Тестовая страница", "Test page")) { zoom = false }
                        }
                        else Caption(if (controller.reading) AppText.t("Готовим предпросмотр…", "Preparing preview…") else AppText.t("Нет предпросмотра", "No preview"))
                        Text(controller.status)
                        Button({
                            page = PrinterPage.DEVICE
                            controller.printTestPage()
                        }, enabled = controller.printerReady && !controller.reading && !controller.busy) {
                            ActionLabel(R.drawable.ic_print, AppText.t("Напечатать тестовый лист", "Print test page"))
                        }
                    }
                    else -> Device(controller) { page = it }
                }
            }
        }
    }
}

@Composable
private fun Device(c: DiagnosticsController, open: (PrinterPage) -> Unit) {
    Panel {
        Mark(R.drawable.ic_print, c.printerReady, large = true)
        Text("HP LaserJet M1132", style = MaterialTheme.typography.titleLarge)
        Text(c.status)
        FilledTonalButton(c::refreshReport, enabled = !c.reading && !c.busy) {
            ActionLabel(R.drawable.ic_refresh, AppText.t("Проверить снова", "Check again"))
        }
    }
    Panel {
        SectionHeader(AppText.t("Подключение по USB", "USB connection"))
        val usb = c.snapshot
        if (usb != null && usb.attached) {
            Text(AppText.fmt("Доступ к принтеру: %s", "Printer access: %s",
                if (usb.permitted) AppText.t("разрешён", "allowed") else AppText.t("не предоставлен", "not granted")))
            HorizontalDivider()
            Text(AppText.fmt("Код USB-устройства: %04X:%04X", "USB device ID: %04X:%04X", usb.vendorId, usb.productId))
            HorizontalDivider()
            Text(AppText.fmt("Состояние лотка: %s", "Tray status: %s", DiagnosticsReport.describePortStatus(usb.portStatus)))
        } else Caption(if (c.reading) AppText.t("Проверяем принтер…", "Checking printer…") else AppText.t("Принтер не найден", "Printer not found"))
        TextButton({ open(PrinterPage.REPORT) }, enabled = c.reportText.isNotEmpty()) {
            ActionLabel(R.drawable.ic_file, AppText.t("Открыть отчёт о принтере", "Open printer report"))
        }
    }
    FilledTonalButton({ open(PrinterPage.TEST) }, enabled = !c.busy && !c.reading) {
        ActionLabel(R.drawable.ic_print, AppText.t("Тестовая страница", "Test page"))
    }
    TextButton({ open(PrinterPage.HISTORY) }) { ActionLabel(R.drawable.ic_history, AppText.t("История печати", "Print history")) }
}

@Composable
private fun Report(report: String) {
    val context = LocalContext.current
    Panel {
        SelectionContainer { Text(report, fontFamily = FontFamily.Monospace, fontSize = 13.sp) }
    }
    Caption(AppText.t("В отчёте есть модель телефона, данные о принтере, настройки и история печати. Имён и содержимого документов там нет.",
        "The report includes the phone model, printer data, settings and print history. It does not contain document names or contents."))
    Button({
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, AppText.t("M1132 OTG Print: отчёт о принтере", "M1132 OTG Print: printer report"))
            .putExtra(Intent.EXTRA_TEXT, report)
        context.startActivity(Intent.createChooser(send, AppText.t("Отправить отчёт", "Send report")))
    }, enabled = report.isNotEmpty()) { ActionLabel(R.drawable.ic_share, AppText.t("Отправить отчёт", "Send report")) }
}
