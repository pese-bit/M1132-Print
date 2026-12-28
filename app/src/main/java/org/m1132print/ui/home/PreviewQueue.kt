package org.m1132print

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One source reader across activity recreation. Enter and leave the queue on the main thread. */
internal object PreviewQueue {
    private val reader = Mutex()
    var reading by mutableStateOf(false)
        private set

    suspend fun render(
        index: Int, side: Int, setup: PrintSetup, source: () -> PageSource?,
    ): ImageBitmap? = reader.withLock {
        val page = source() ?: return@withLock null
        reading = true
        var unpublished: android.graphics.Bitmap? = null
        try {
            val result = withContext(Dispatchers.Default) {
                ensureActive()
                val bitmap = try {
                    page.preview(index, side)
                } catch (oom: OutOfMemoryError) {
                    if (side != PreviewRenderer.DOCUMENT_SIDE) throw oom
                    ensureActive()
                    page.preview(index, 1280)
                }
                unpublished = bitmap
                ensureActive()
                PreviewRenderer.binarize(bitmap, setup.mode, setup.threshold, setup.tone).asImageBitmap()
            }
            // A cancelled dispatcher handoff also reaches finally with the private bitmap.
            unpublished = null
            result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (oom: OutOfMemoryError) {
            Log.w("M1132Print", "Insufficient memory for preview ($side)", oom)
            null
        } catch (failure: Exception) {
            Log.w("M1132Print", "Preview failed ($side)", failure)
            null
        } finally {
            reading = false
            unpublished?.recycle()
        }
    }
}
