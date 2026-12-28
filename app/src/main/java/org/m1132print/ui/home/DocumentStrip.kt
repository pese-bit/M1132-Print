package org.m1132print

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun DocumentStrip(c: MainController, meta: DocumentMetadata, locked: Boolean, pick: () -> Unit) {
    var menu by remember(meta) { mutableStateOf(false) }
    var confirm by remember(meta) { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Mark(R.drawable.ic_file)
        Column(Modifier.weight(1f)) {
            Text(meta.name().ifBlank { meta.format().displayName() }, maxLines = 1,
                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            val pages = AppText.count(
                c.documentPageCount, "страница", "страницы", "страниц", "page", "pages")
            Caption("${meta.format().displayName()} · $pages · ${PageSources.humanBytes(meta.sizeBytes())} · A4" +
                if (c.perSheet > 1) AppText.fmt(" · %d на листе", " · %d per sheet", c.perSheet) else "")
        }
        Box {
            IconButton({ menu = true }, enabled = !locked) {
                Glyph(R.drawable.ic_more, AppText.t("Действия с документом", "Document actions"))
            }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text(AppText.t("Заменить документ", "Replace document")) },
                    { menu = false; pick() })
                if (c.editable && c.perSheet == 1) {
                    DropdownMenuItem({ Text(AppText.t("Переместить выше", "Move up")) },
                        { menu = false; c.movePage(-1) },
                        enabled = c.previewPage > 0)
                    DropdownMenuItem({ Text(AppText.t("Переместить ниже", "Move down")) },
                        { menu = false; c.movePage(1) },
                        enabled = c.previewPage + 1 < c.pageCount)
                    DropdownMenuItem({ Text(AppText.t("Удалить страницу", "Delete page")) },
                        { menu = false; confirm = true },
                        enabled = c.pageCount > 1)
                }
            }
        }
    }
    if (meta.warnings().isNotEmpty()) Text(meta.warnings().joinToString("; "),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(AppText.fmt(
            "Удалить страницу %d из документа?",
            "Delete page %d from the document?",
            c.previewPage + 1,
        )) },
        text = { Text(AppText.t(
            "Исходный файл на устройстве не изменится.",
            "The original file on the device will not be changed.",
        )) },
        confirmButton = { TextButton({ confirm = false; c.deletePage() }) {
            Text(AppText.t("Удалить", "Delete"))
        } },
        dismissButton = { TextButton({ confirm = false }) { Text(AppText.t("Отмена", "Cancel")) } },
    )
}
