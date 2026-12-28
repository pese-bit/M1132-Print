package org.m1132print

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

@Composable
internal fun Glyph(id: Int, label: String? = null) {
    Icon(painterResource(id), label)
}

@Composable
internal fun ActionLabel(icon: Int, text: String) {
    Glyph(icon)
    Spacer(Modifier.width(8.dp))
    Text(text)
}

@Composable
internal fun successColor() = if (isSystemInDarkTheme()) Color(0xFF88E7BF) else Color(0xFF006C51)

@Composable
internal fun Mark(icon: Int, success: Boolean = false, large: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val mint = if (isSystemInDarkTheme()) Color(0xFF0B4536) else Color(0xFFC5F5E1)
    Surface(
        shape = RoundedCornerShape(if (large) 32.dp else 16.dp),
        color = if (success) mint else colors.primaryContainer,
        contentColor = if (success) successColor() else colors.onPrimaryContainer,
    ) {
        Box(Modifier.size(if (large) 84.dp else 44.dp), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), null, Modifier.size(if (large) 40.dp else 24.dp))
        }
    }
}

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Screen(title: String, back: () -> Unit, content: @Composable (PaddingValues) -> Unit) {
    BackHandler(onBack = back)
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(title, style = MaterialTheme.typography.titleLarge) },
            navigationIcon = { IconButton(onClick = back) { Glyph(R.drawable.ic_back, "Назад") } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        )
    }, content = content)
}
