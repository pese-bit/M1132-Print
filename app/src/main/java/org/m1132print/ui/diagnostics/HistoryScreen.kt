package org.m1132print

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

@Composable
internal fun HistoryScreen(back: () -> Unit) {
    val app = LocalContext.current.applicationContext as PrintApp
    var filter by remember { mutableStateOf(JobPresentation.ALL) }
    var records by remember { mutableStateOf<List<JobRecord>?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(refresh) {
        records = withContext(Dispatchers.IO) { app.history().records() }
    }
    Screen(AppText.t("Задания", "Jobs"), back) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                SegmentedChoice(listOf(JobPresentation.ALL to AppText.t("Все", "All"),
                    JobPresentation.CONFIRMED to AppText.t("С подтверждением", "Confirmed"),
                    JobPresentation.OTHER to AppText.t("Без подтверждения", "Unconfirmed")),
                    filter, true, { filter = it })
            }
            item {
                Row {
                    Caption(AppText.t("Хранятся последние 50 заданий — без имён файлов",
                        "The last 50 jobs are kept — without file names"), Modifier.weight(1f))
                    IconButton({ refresh++ }) { Glyph(R.drawable.ic_refresh, AppText.t("Обновить историю", "Refresh history")) }
                }
            }
            val visible = records?.filter { filter.includes(it.outcome()) }
            if (visible.isNullOrEmpty()) item {
                Text(if (visible == null) AppText.t("Загружаем историю…", "Loading history…") else AppText.t("Пока нет заданий", "No jobs yet"))
            } else items(visible) { record ->
                var expanded by remember(record) { mutableStateOf(false) }
                Panel {
                    Column(Modifier.fillMaxWidth().clickable(onClickLabel = if (expanded) AppText.t("Свернуть", "Collapse") else AppText.t("Подробнее", "Details")) {
                        expanded = !expanded
                    }.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionHeader("${record.formatLabel().replaceFirstChar { it.uppercase() }} · ${record.pageSummary()}")
                        Caption(DiagnosticsReport.describeTime(record.startedAtMillis()))
                        ResultLabel(record.outcome(), record.bytesSent())
                        if (record.outcome() == JobOutcome.INTERRUPTED_UNKNOWN) {
                            Caption(AppText.t("Печать прервалась. Принтер мог получить задание — проверьте лоток и листы перед повтором.",
                                "Printing was interrupted. The printer may have received the job — check the tray and pages before retrying."))
                            if (expanded) Caption(AppText.fmt("Принтер: %s · объём отправки неизвестен", "Printer: %s · sent amount unknown", record.profile()))
                        } else if (expanded) Caption(AppText.fmt(
                            "Принтер: %s · длительность: %s · отправлено: %s",
                            "Printer: %s · duration: %s · sent: %s",
                            record.profile(), DiagnosticsReport.describeDuration(record.durationMillis()),
                            PageSources.humanBytes(record.bytesSent())))
                    }
                }
            }
        }
    }
}

private const val AUTHOR_URL = "https://github.com/pese-bit"

@Composable
private fun AuthorText(value: String) {
    val handler = LocalUriHandler.current
    val color = MaterialTheme.colorScheme.primary
    var failed by remember { mutableStateOf(false) }
    val link = LinkAnnotation.Url(AUTHOR_URL, TextLinkStyles(
        SpanStyle(color = color, textDecoration = TextDecoration.Underline)
    )) {
        failed = try {
            handler.openUri(AUTHOR_URL)
            false
        } catch (_: IllegalArgumentException) {
            true
        } catch (_: SecurityException) {
            true
        }
    }
    Text(buildAnnotatedString {
        append(value.substringBefore("pese-bit"))
        withLink(link) { append("pese-bit") }
        append(value.substringAfter("pese-bit"))
    }, style = MaterialTheme.typography.bodyMedium)
    if (failed) Caption(AppText.fmt("Не удалось открыть профиль: %s", "Could not open the profile: %s", AUTHOR_URL))
}

private fun licenseDocuments() = listOf(
    AppText.t("Лицензия приложения (GPLv3)", "App license (GPLv3)") to "GPL-3.0.txt",
    AppText.t("Исходный код проекта (GPLv2)", "Project source code (GPLv2)") to "LICENSE",
    AppText.t("Лицензия Apache 2.0", "Apache 2.0 license") to "Apache-2.0.txt",
    AppText.t("Сторонние компоненты", "Third-party components") to "THIRD_PARTY_NOTICES.md",
    AppText.t("Версии зависимостей", "Dependency versions") to "runtime.txt",
    AppText.t("Уведомления OpenPrinting", "OpenPrinting notices") to "COPYING",
    AppText.t("Источники foo2xqx и JBIG", "foo2xqx and JBIG sources") to "SOURCE.txt",
)

@Composable
private fun LicenseText(title: String, file: String, back: () -> Unit) {
    val assets = LocalContext.current.assets
    var paragraphs by remember(file) { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(file) {
        paragraphs = withContext(Dispatchers.IO) {
            try {
                assets.open("licenses/$file").bufferedReader().use { it.readText() }
                    .trim().split(Regex("""\n\s*\n"""))
            } catch (e: IOException) {
                android.util.Log.w("M1132Print", "Cannot read $file", e)
                listOf(AppText.t("Не удалось открыть документ. Проверьте установку приложения.",
                    "Could not open the document. Check the app installation."))
            }
        }
    }
    Screen(title, back) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(paragraphs ?: listOf(AppText.t("Загружаем документ…", "Loading document…"))) {
                if (file == "THIRD_PARTY_NOTICES.md" && "pese-bit" in it)
                    AuthorText(it.replace("[pese-bit]($AUTHOR_URL)", "pese-bit"))
                else Text(it, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
internal fun AboutScreen(back: () -> Unit) {
    val scroll = rememberLazyListState()
    var selected by remember { mutableStateOf<Pair<String, String>?>(null) }
    selected?.let { (title, file) ->
        LicenseText(title, file) { selected = null }
        return
    }
    val context = LocalContext.current
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
    Screen(AppText.t("О приложении", "About"), back) { padding ->
        LazyColumn(Modifier.padding(padding), state = scroll, contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Panel {
                    Mark(R.drawable.ic_print, large = true)
                    SectionHeader("M1132 OTG Print")
                    AuthorText(AppText.fmt("Версия %s · Copyright (C) 2026 pese-bit",
                        "Version %s · Copyright (C) 2026 pese-bit", version))
                    Caption(AppText.t("Лицензия приложения: GPLv3\nИсходный код проекта: GPL-2.0-or-later",
                        "App license: GPLv3\nProject source code: GPL-2.0-or-later"))
                }
            }
            item {
                Panel {
                    SectionHeader(AppText.t("Печать без интернета", "Printing without internet"))
                    Text(AppText.t("Документы обрабатываются только на этом устройстве — приложение не подключается к интернету. В истории печати не сохраняются имена и содержимое файлов.",
                        "Documents are processed only on this device — the app does not connect to the internet. Print history does not store file names or contents."))
                    HorizontalDivider()
                    SectionHeader(AppText.t("Лицензии и уведомления", "Licenses and notices"))
                    Caption(AppText.t("Тексты лицензий открываются без интернета. Приложение предоставляется без гарантий.",
                            "License texts open without internet. The app is provided without warranty."))
                    licenseDocuments().forEach { document ->
                        TextButton(onClick = { selected = document }, modifier = Modifier.fillMaxWidth()) {
                            Text(document.first)
                        }
                    }
                }
            }
        }
    }
}
