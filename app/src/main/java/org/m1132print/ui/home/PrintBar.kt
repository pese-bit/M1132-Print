package org.m1132print

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun PrintBar(c: MainController, locked: Boolean, settings: () -> Unit, print: () -> Unit) {
    Surface(shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            FlowRow(Modifier.widthIn(max = 568.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(AppText.t("Копии", "Copies"), style = MaterialTheme.typography.bodyMedium)
                    Stepper(c.setup.copies,
                        AppText.t("Уменьшить число копий", "Decrease copies"),
                        AppText.t("Увеличить число копий", "Increase copies"),
                        PrintSettings.MIN_COPIES, PrintSettings.MAX_COPIES, !locked,
                        { c.commitSetup(c.setup.copy(copies = it)) })
                }
                TextButton(settings, enabled = !locked) {
                    ActionLabel(R.drawable.ic_tune, AppText.t("Настройки", "Settings"))
                }
            }
            Button(if (c.printerReady) print else c::rescan,
                Modifier.widthIn(max = 568.dp).fillMaxWidth().heightIn(min = 52.dp),
                enabled = !locked && c.pageCount > 0) {
                if (c.printerReady) ActionLabel(R.drawable.ic_print, AppText.t("Печать", "Print"))
                else ActionLabel(R.drawable.ic_refresh,
                    if (c.attached) AppText.t("Запросить доступ", "Request access")
                    else AppText.t("Найти принтер", "Find printer"))
            }
        }
    }
}
