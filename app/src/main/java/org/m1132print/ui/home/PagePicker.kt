package org.m1132print

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
internal fun PagePicker(c: MainController, close: () -> Unit) {
    val sheets = c.perSheet > 1
    val current = c.previewPage
    var input by remember { mutableStateOf("") }
    val index = PreviewNavigation.page(input, c.pageCount)
    val invalid = input.isNotEmpty() && index < 0
    fun choose(page: Int) {
        if (page !in 0 until c.pageCount) return
        close()
        if (page != current || c.preview == null) c.renderPage(page)
    }
    val field: @Composable (Modifier) -> Unit = { modifier ->
        OutlinedTextField(input, { if (it.length <= 6 && it.all(Char::isDigit)) input = it },
            modifier = modifier, singleLine = true,
            label = { Text(if (sheets) AppText.fmt("Номер листа (1–%d)", "Sheet number (1–%d)", c.pageCount)
                else AppText.fmt("Номер страницы (1–%d)", "Page number (1–%d)", c.pageCount)) },
            isError = invalid,
            supportingText = if (invalid) { { Text(
                if (sheets) AppText.t("Такого листа нет", "No such sheet")
                else AppText.t("Такой страницы нет", "No such page")
            ) } } else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { choose(index) }))
    }
    val go: @Composable (Modifier) -> Unit = { modifier ->
        Button({ choose(index) }, modifier = modifier, enabled = index >= 0) { Text(AppText.t("Перейти", "Go")) }
    }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (sheets) AppText.t("Листы", "Sheets") else AppText.t("Страницы", "Pages"),
                        Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton(close) { Glyph(R.drawable.ic_close, AppText.t("Закрыть", "Close")) }
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    if (maxWidth / LocalDensity.current.fontScale < 320.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            field(Modifier.fillMaxWidth())
                            go(Modifier.fillMaxWidth())
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            field(Modifier.weight(1f))
                            go(Modifier)
                        }
                    }
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(104.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)),
                    modifier = Modifier.weight(1f),
                    state = rememberLazyGridState(initialFirstVisibleItemIndex = current),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    items(c.pageCount) { page -> Thumbnail(c, page, page == current) { choose(page) } }
                }
            }
        }
    }
}

@Composable
private fun Thumbnail(c: MainController, page: Int, selected: Boolean, choose: () -> Unit) {
    var image by remember(page) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(page) { mutableStateOf(false) }
    LaunchedEffect(page) {
        image = if (selected && c.preview != null) c.preview else c.supplementaryPreview(page, 384)
        failed = image == null
    }
    val colors = MaterialTheme.colorScheme
    val noun = if (c.perSheet > 1) AppText.t("Лист", "Sheet") else AppText.t("Страница", "Page")
    val label = "$noun ${page + 1}"
    Surface(shape = RoundedCornerShape(16.dp),
        modifier = Modifier.selectable(selected = selected, role = Role.Tab, onClick = choose)
            .clearAndSetSemantics {
                contentDescription = if (failed) AppText.fmt(
                    "%s, предпросмотр недоступен", "%s, preview unavailable", label) else label
                this.selected = selected
                role = Role.Tab
                stateDescription = if (selected) AppText.t("Выбрано", "Selected") else ""
                onClick(label = if (selected) null else AppText.t("Выбрать", "Select")) { choose(); true }
            },
        color = if (selected) colors.primaryContainer else colors.surfaceContainer) {
        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().aspectRatio(210f / 297f).border(1.dp, colors.outlineVariant),
                contentAlignment = Alignment.Center) {
                val bitmap = image
                when {
                    bitmap != null -> Image(bitmap, null, Modifier.fillMaxSize())
                    failed -> Caption(AppText.t("Нет предпросмотра", "No preview"))
                    else -> CircularProgressIndicator(Modifier.size(22.dp))
                }
            }
            Text(label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium)
        }
    }
}
