package org.m1132print

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Composable
internal fun ZoomPreview(
    image: ImageBitmap, title: String, controller: MainController? = null,
    pick: () -> Unit = {}, close: () -> Unit,
) {
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            key(image) { ZoomContent(image, title, controller, pick, close) }
        }
    }
}

@Composable
private fun ZoomContent(
    image: ImageBitmap, title: String, controller: MainController?, pick: () -> Unit, close: () -> Unit,
) {
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember(viewport) { mutableFloatStateOf(1f) }
    var offset by remember(viewport) { mutableStateOf(Offset.Zero) }
    val fit = minOf(viewport.width.toFloat() / image.width, viewport.height.toFloat() / image.height)
    var detail by remember { mutableStateOf<ImageBitmap?>(null) }
    var touching by remember { mutableStateOf(false) }
    val loading = controller?.loadingPreview == true
    val requested = PreviewNavigation.detail(scale, image.width * fit, image.height)
    LaunchedEffect(requested, touching, loading) {
        if (controller == null || loading || touching) return@LaunchedEffect
        if (requested == 0) {
            detail = null
        } else if (detail == null) {
            delay(180)
            detail = controller.supplementaryPreview(controller.previewPage, requested)
        }
    }
    fun transform(factor: Float, pan: Offset, focus: Offset = Offset.Zero) {
        val next = (scale * factor).coerceIn(1f, 5f)
        offset = Offset(
            PreviewNavigation.offset(offset.x, next / scale, focus.x, pan.x, image.width * fit * next, viewport.width),
            PreviewNavigation.offset(offset.y, next / scale, focus.y, pan.y, image.height * fit * next, viewport.height),
        )
        scale = next
    }
    Column(Modifier.safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (controller != null && controller.pageCount > 1) {
                    TextButton(pick, enabled = !loading, modifier = Modifier.semantics {
                        contentDescription = "$title. " +
                            if (title.startsWith(AppText.t("Лист", "Sheet")))
                                AppText.t("Открыть список листов", "Open sheet list")
                            else AppText.t("Открыть список страниц", "Open page list")
                    }) { Text(title, textAlign = TextAlign.Center) }
                } else Text(title)
            }
            if (loading) CircularProgressIndicator(Modifier.size(24.dp))
            IconButton(close) { Glyph(R.drawable.ic_close, AppText.t("Закрыть", "Close")) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()
            .onSizeChanged { viewport = it }
            .pointerInput(viewport) {
                try {
                    awaitEachGesture {
                        awaitFirstDown()
                        touching = true
                        var swipe = scale == 1f
                        var travel = Offset.Zero
                        do {
                            val event = awaitPointerEvent()
                            val pan = event.calculatePan()
                            if (event.changes.size > 1) swipe = false
                            if (swipe) travel += pan
                            else if (event.changes.any { it.pressed && it.previousPressed }) {
                                val focus = event.calculateCentroid(useCurrent = false) -
                                    Offset(size.width / 2f, size.height / 2f)
                                transform(event.calculateZoom(), pan, focus)
                            }
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                        touching = false
                        if (swipe) controller?.swipe(travel.x, travel.y, 48.dp.toPx())
                    }
                } finally {
                    touching = false
                }
            }) {
            Image(detail ?: image, AppText.fmt("Увеличенный предпросмотр. %s", "Zoomed preview. %s", title),
                Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            })
        }
        val zoomControls: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Stepper((scale * 100).roundToInt(),
                    AppText.t("Уменьшить масштаб", "Zoom out"),
                    AppText.t("Увеличить масштаб", "Zoom in"), 100, 500, true,
                    { transform(if (it > (scale * 100).roundToInt()) 1.5f else 1f / 1.5f, Offset.Zero) })
                Text("%")
            }
        }
        val fitButton: @Composable () -> Unit = {
            TextButton({ transform(0f, Offset.Zero) }) { Text(AppText.t("Вписать", "Fit")) }
        }
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (maxWidth / LocalDensity.current.fontScale < 300.dp) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    zoomControls()
                    fitButton()
                }
            } else Row(verticalAlignment = Alignment.CenterVertically) {
                zoomControls()
                fitButton()
            }
        }
    }
}
