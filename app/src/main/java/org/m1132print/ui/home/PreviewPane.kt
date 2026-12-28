package org.m1132print

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.FilterQuality

@Composable
internal fun EmptyDocument(pick: () -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
        Image(painterResource(R.drawable.open_files), null)
        Text(AppText.t("Что напечатаем?", "What shall we print?"), style = MaterialTheme.typography.titleLarge)
        Text(AppText.t(
            "Выберите PDF, изображения, текст или таблицу. Можно сразу несколько файлов.",
            "Choose a PDF, images, text or a table. You can pick several files at once.",
        ), Modifier.widthIn(max = 284.dp), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(pick, Modifier.heightIn(min = 52.dp)) {
            ActionLabel(R.drawable.ic_folder, AppText.t("Выбрать файлы", "Choose files"))
        }
    }
}

@Composable
internal fun PreviewPane(c: MainController, height: Dp) {
    val image = c.preview
    var zoom by remember(c.metadata) { mutableStateOf(false) }
    var picker by remember(c.metadata) { mutableStateOf(false) }
    val loading = c.loadingLayout || c.loadingPreview
    val sheet = c.perSheet > 1
    val fullTitle = AppText.fmt(
        "%s %d из %d",
        "%s %d of %d",
        if (sheet) AppText.t("Лист", "Sheet") else AppText.t("Страница", "Page"),
        c.previewPage + 1,
        c.pageCount,
    )
    val title = fullTitle
    Column(Modifier.fillMaxWidth().height(height)
        .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(24.dp))
        .padding(start = 12.dp, end = 12.dp, top = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth().pointerInput(c.loadingLayout, c.pageCount) {
            if (c.loadingLayout || c.pageCount <= 1) return@pointerInput
            var delta = 0f
            detectHorizontalDragGestures(
                onDragStart = { delta = 0f },
                onDragEnd = { c.swipe(delta, 0f, 48.dp.toPx()) },
            ) { _, amount -> delta += amount }
        }, contentAlignment = Alignment.Center) {
            when {
                image != null -> Image(image, AppText.fmt("Предпросмотр. %s", "Preview. %s", fullTitle),
                    Modifier.aspectRatio(210f / 297f)
                    .shadow(4.dp).background(Color.White)
                    .clickable(onClickLabel = AppText.t("Увеличить", "Zoom in")) { zoom = true },
                    filterQuality = FilterQuality.Medium)
                loading -> CircularProgressIndicator()
                else -> Caption(AppText.t("Предпросмотр недоступен", "Preview unavailable"))
            }
            if (image != null && loading) CircularProgressIndicator(
                Modifier.align(Alignment.Center).size(28.dp), strokeWidth = 3.dp)
        }
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val maxTitle = (maxWidth - 48.dp * 2 - 12.dp * 2).coerceAtLeast(0.dp)
            val current = c.navigationPage
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconButton({ c.renderPage(current - 1) }, enabled = !c.loadingLayout && current > 0) {
                    Glyph(R.drawable.ic_left, if (sheet) AppText.t("Предыдущий лист", "Previous sheet")
                        else AppText.t("Предыдущая страница", "Previous page"))
                }
                if (c.pageCount > 1) TextButton({ picker = true }, enabled = !c.loadingLayout,
                    modifier = Modifier.widthIn(max = maxTitle).semantics {
                        contentDescription = "$fullTitle. " +
                            if (sheet) AppText.t("Открыть список листов", "Open sheet list")
                            else AppText.t("Открыть список страниц", "Open page list")
                    }) { Text(title, textAlign = TextAlign.Center) }
                else Text(title, Modifier.widthIn(max = maxTitle), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium)
                IconButton({ c.renderPage(current + 1) },
                    enabled = !c.loadingLayout && current + 1 < c.pageCount) {
                    Glyph(R.drawable.ic_right, if (sheet) AppText.t("Следующий лист", "Next sheet")
                        else AppText.t("Следующая страница", "Next page"))
                }
            }
        }
    }
    if (zoom && image != null) ZoomPreview(image, fullTitle, c, { picker = true }) { zoom = false }
    if (picker) PagePicker(c) { picker = false }
}

internal fun MainController.swipe(dx: Float, dy: Float, threshold: Float) {
    val current = navigationPage
    val next = PreviewNavigation.swipe(dx, dy, threshold, current, pageCount)
    if (next != current) renderPage(next)
}
