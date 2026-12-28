package org.m1132print

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

internal fun LazyListScope.setting(key: String, content: @Composable () -> Unit) {
    item(key = key) { Panel { content() } }
}

/** Block heading inside the settings sheet and on the diagnostics screen. */
@Composable
internal fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.titleMedium)
}

/** Secondary explanation line; the only place a caption is rendered, so wording stays consistent. */
@Composable
internal fun Caption(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * Equal-width single-choice row. Unlike [androidx.compose.material3.FilterChip] the check icon is removed,
 * so selecting an option does not change its width and the row never reflows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> SegmentedChoice(
    options: List<Pair<T, String>>,
    selected: T,
    enabled: Boolean,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    @Composable fun choice(option: Pair<T, String>, slot: Modifier) {
        val active = option.first == selected
        val ink = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant
        Surface(
            modifier = slot.heightIn(min = 48.dp).selectable(active, enabled, Role.RadioButton) {
                onSelect(option.first)
            },
            shape = RoundedCornerShape(24.dp),
            color = if (active) colors.primaryContainer else colors.surfaceContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(option.second, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge,
                    color = if (enabled) ink else ink.copy(alpha = 0.48f))
            }
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val group = Modifier.fillMaxWidth().selectableGroup().background(colors.surfaceContainer, RoundedCornerShape(24.dp))
        val stack = options.any { it.second.length > 3 } && maxWidth / LocalDensity.current.fontScale < 280.dp
        if (stack) Column(group) { options.forEach { choice(it, Modifier.fillMaxWidth()) } }
        else Row(group) {
            options.forEach { choice(it, Modifier.weight(1f)) }
        }
    }
}

/**
 * Label, current value and a continuous slider. The caller rounds the value; there are no hundred-step
 * discrete sliders, which kept fighting the sheet's own vertical scroll.
 */
@Composable
internal fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                valueText,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
        }
        Slider(
            value = value,
            modifier = Modifier.semantics {
                contentDescription = label
                stateDescription = valueText
            },
            onValueChange = onValueChange,
            valueRange = range,
            enabled = enabled,
            onValueChangeFinished = onFinished,
        )
    }
}

/** Russian count agreement: "1 страница", "2 страницы", "5 страниц". */
internal fun formatCount(count: Int, one: String, few: String, many: String): String {
    val word = when {
        count % 100 in 11..14 -> many
        count % 10 == 1 -> one
        count % 10 in 2..4 -> few
        else -> many
    }
    return "$count $word"
}

/** Compact − / value / + control for copies, density and other small integers. */
@Composable
internal fun Stepper(
    value: Int,
    decreaseLabel: String,
    increaseLabel: String,
    min: Int,
    max: Int,
    enabled: Boolean,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(24.dp)),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick = { onChange(value - 1) },
            enabled = enabled && value > min,
            modifier = Modifier.size(48.dp).semantics { contentDescription = decreaseLabel },
        ) { Text("−", style = MaterialTheme.typography.titleMedium) }
        Text(
            value.toString(),
            modifier = Modifier.widthIn(min = 24.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium,
        )
        IconButton(
            onClick = { onChange(value + 1) },
            enabled = enabled && value < max,
            modifier = Modifier.size(48.dp).semantics { contentDescription = increaseLabel },
        ) { Text("+", style = MaterialTheme.typography.titleMedium) }
    }
}
