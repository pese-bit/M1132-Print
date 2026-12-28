package org.m1132print

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** "Вывод" tab: toner economy, density and one line about what the profile actually guarantees. */
internal fun LazyListScope.outputSection(
    draft: PrintSetup,
    busy: Boolean,
    onCommit: (PrintSetup) -> Unit,
) {
    setting(key = "econo") {
        Row(
            modifier = Modifier.fillMaxWidth().toggleable(
                value = draft.econo,
                enabled = !busy,
                role = Role.Switch,
                onValueChange = { onCommit(draft.copy(econo = it)) },
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(AppText.t("Экономия тонера", "Toner saving"), style = MaterialTheme.typography.bodyMedium)
                Caption(AppText.t("Печать светлее и расход тонера меньше. Подходит для черновиков.",
                    "Prints lighter and uses less toner. Good for drafts."))
            }
            Switch(
                checked = draft.econo,
                onCheckedChange = null,
                enabled = !busy,
            )
        }
    }

    setting(key = "density") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader(AppText.t("Плотность печати", "Print density"))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    AppText.t("Уровень", "Level"),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Stepper(
                    value = draft.density,
                    decreaseLabel = AppText.t("Уменьшить плотность печати", "Decrease print density"),
                    increaseLabel = AppText.t("Увеличить плотность печати", "Increase print density"),
                    min = PrintSettings.MIN_DENSITY,
                    max = PrintSettings.MAX_DENSITY,
                    enabled = !busy,
                    onChange = { onCommit(draft.copy(density = it)) },
                )
            }
            Caption(AppText.t("Экономия и плотность влияют только на бумагу — в предпросмотре этого не видно.",
                "Toner saving and density only affect paper output — they are not shown in the preview."))
        }
    }

    setting(key = "output") {
        Caption(AppText.t("Чёрно-белая печать A4 с разрешением 600 dpi. Двусторонняя печать не поддерживается.",
                "Black-and-white A4 printing at 600 dpi. Duplex printing is not supported."))
    }
}
