package org.m1132print

import android.Manifest
import androidx.activity.compose.LocalActivity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

private enum class Destination { HOME, HISTORY, ABOUT }

@Composable
internal fun MainScreen(controller: MainController) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val window = activity?.window
    var languageDialog by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        controller.loadDocuments(it)
    }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val busy = controller.busy
    DisposableEffect(busy, window) {
        if (busy) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    var destination by remember(controller.loading, busy) { mutableStateOf(Destination.HOME) }
    fun back() { destination = Destination.HOME }
    fun diagnostics() { context.startActivity(Intent(context, DiagnosticsActivity::class.java)) }
    fun print() {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        controller.startPrint()
    }
    when {
        busy || controller.loading -> JobScreen(controller)
        destination == Destination.HISTORY -> HistoryScreen(::back)
        destination == Destination.ABOUT -> AboutScreen(::back)
        controller.outcome != null -> JobScreen(controller, onHistory = { destination = Destination.HISTORY })
        else -> Home(
            controller, ::diagnostics, { destination = Destination.HISTORY },
            { destination = Destination.ABOUT }, { languageDialog = true },
            { picker.launch(PageSources.safMimeTypes()) }, ::print,
        )
    }
    if (languageDialog) {
        LanguageDialog(
            current = controller.languageMode,
            onDismiss = { languageDialog = false },
            onSelect = { mode ->
                languageDialog = false
                controller.setLanguage(mode)
                activity?.recreate()
            },
        )
    }
}

@Composable
private fun LanguageDialog(
    current: PrintPreferences.LanguageMode,
    onDismiss: () -> Unit,
    onSelect: (PrintPreferences.LanguageMode) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(AppText.t("Язык интерфейса", "App language")) },
        text = {
            Column {
                listOf(
                    PrintPreferences.LanguageMode.SYSTEM to AppText.t("Как в системе", "System default"),
                    PrintPreferences.LanguageMode.RU to "Русский",
                    PrintPreferences.LanguageMode.EN to "English",
                ).forEach { (mode, label) ->
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(selected = current == mode, role = Role.RadioButton) { onSelect(mode) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = current == mode, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onDismiss) { Text(AppText.t("Закрыть", "Close")) }
        },
    )
}

@Composable
private fun Home(
    c: MainController, diagnostics: () -> Unit, history: () -> Unit,
    about: () -> Unit, language: () -> Unit, pick: () -> Unit, print: () -> Unit,
) {
    var settings by remember(c.metadata) { mutableStateOf(false) }
    val meta = c.metadata
    val locked = c.loadingLayout || c.busy
    Scaffold(
        topBar = { HomeBar(history, about, diagnostics, language) },
        bottomBar = {
            if (meta != null) PrintBar(c, locked, { settings = true }, print)
        },
    ) { padding ->
        BoxWithConstraints(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val height = maxHeight
            Column(
                Modifier.widthIn(max = 600.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .heightIn(min = height).padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PrinterRow(c, diagnostics)
                c.message?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
                if (meta == null) {
                    EmptyDocument(pick, Modifier.heightIn(min = (height - 110.dp).coerceAtLeast(0.dp)))
                } else {
                    DocumentStrip(c, meta, locked, pick)
                    PreviewPane(c, (height - 154.dp).coerceIn(260.dp, 680.dp))
                }
            }
        }
    }
    if (settings) PrintSettingsSheet(
        initial = c.setup, pageCount = c.pageCount, canNUp = c.canNUp,
        contentTransformEnabled = !reflowsContent(meta) && c.perSheet == 1,
        busy = c.loadingLayout, resetSetup = defaultPrintSetup(1, defaultMode(meta)),
        onCommit = c::commitSetup, onDismiss = { settings = false },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeBar(history: () -> Unit, about: () -> Unit, diagnostics: () -> Unit, language: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    TopAppBar(
        title = { Text("M1132 Print", style = MaterialTheme.typography.titleLarge) },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        actions = {
            IconButton(onClick = history) { Glyph(R.drawable.ic_history, AppText.t("История печати", "Print history")) }
            Box {
                IconButton(onClick = { menu = true }) { Glyph(R.drawable.ic_more, AppText.t("Меню", "Menu")) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text(AppText.t("Принтер и диагностика", "Printer and diagnostics")) },
                        { menu = false; diagnostics() })
                    DropdownMenuItem({ Text(AppText.t("Язык", "Language")) }, { menu = false; language() })
                    DropdownMenuItem({ Text(AppText.t("О приложении", "About")) }, { menu = false; about() })
                }
            }
        },
    )
}

@Composable
private fun PrinterRow(c: MainController, diagnostics: () -> Unit) {
    Surface(onClick = diagnostics, shape = RoundedCornerShape(21.dp),
        color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Mark(R.drawable.ic_print, c.printerReady)
            Column(Modifier.weight(1f)) {
                Text("HP LaserJet M1132", style = MaterialTheme.typography.bodyLarge)
                if (c.printerReady) Text(AppText.t("Готов к печати", "Ready to print"), color = successColor(),
                    style = MaterialTheme.typography.bodySmall)
                else Caption(when {
                    c.printerStatus.isBlank() -> AppText.t("Проверяем подключение…", "Checking connection…")
                    else -> c.printerStatus
                })
            }
            if (c.printerReady) Glyph(R.drawable.ic_right, AppText.t("Открыть диагностику", "Open diagnostics"))
            else IconButton(onClick = c::rescan) {
                Glyph(R.drawable.ic_refresh, AppText.t("Найти принтер", "Find printer"))
            }
        }
    }
}
