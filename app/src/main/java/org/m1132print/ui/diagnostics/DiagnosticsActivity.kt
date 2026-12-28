package org.m1132print

import android.content.Context
import android.content.pm.PackageInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.util.Locale

/** Diagnostics, history and the printer test page, now on Material 3 Compose. */
class DiagnosticsActivity : ComponentActivity() {
    private lateinit var controller: DiagnosticsController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        controller = DiagnosticsController(this)
        setContent {
            AppTheme { DiagnosticsScreen(controller) }
        }
    }

    override fun onStart() {
        super.onStart()
        controller.start()
    }

    override fun onStop() {
        controller.stop()
        super.onStop()
    }

    override fun onDestroy() {
        controller.destroy()
        super.onDestroy()
    }
}

internal class DiagnosticsController(context: Context) {
    private val app = context.applicationContext as PrintApp
    private val printers = app.printers()
    private val jobs = app.jobs()
    private val prefs = PrintPreferences(context.applicationContext)
    private val main = Handler(Looper.getMainLooper())

    var printerStatus by mutableStateOf(printers.status())
    var printerReady by mutableStateOf(printers.ready())
    var reportText by mutableStateOf("")
    var snapshot by mutableStateOf<UsbDiagnostics.Snapshot?>(null)
    var testPreview by mutableStateOf<ImageBitmap?>(null)
    var reading by mutableStateOf(false)
    var busy by mutableStateOf(jobs.isBusy())
    var status by mutableStateOf(AppText.t("Проверяем принтер…", "Checking printer…"))
    var message by mutableStateOf<String?>(null)

    private var destroyed = false
    private var started = false
    private var subscribed = false
    private var showJobResult = false
    private var lastJobResult = ""

    private val printerListener = object : PrinterManager.Listener {
        override fun onPrinterChanged() {
            printerStatus = printers.status()
            printerReady = printers.ready()
            if (!reading && !showJobResult) status = printers.status()
        }
    }

    private val jobListener = object : PrintJobManager.Listener {
        override fun onProgress(p: PrintProgress) {
            busy = !p.isTerminal() && p.state() != PrintJobState.CREATED
            status = p.message()
            lastJobResult = p.message()
            showJobResult = p.isTerminal()
            if (!subscribed) return
            if (p.isTerminal()) {
                main.removeCallbacks(refreshRunnable)
                main.postDelayed(refreshRunnable, 700)
            }
        }
    }

    private val refreshRunnable = Runnable { refreshReport(true) }

    fun start() {
        if (destroyed || started) return
        started = true
        printers.addListener(printerListener)
        subscribed = false
        jobs.addListener(jobListener)
        subscribed = true
        refreshReport()
    }

    fun stop() {
        if (!started) return
        started = false
        printers.removeListener(printerListener)
        jobs.removeListener(jobListener)
        main.removeCallbacks(refreshRunnable)
    }

    fun destroy() {
        destroyed = true
        stop()
        main.removeCallbacks(refreshRunnable)
    }

    fun refreshReport() {
        refreshReport(false)
    }

    private fun refreshReport(afterJob: Boolean) {
        if (reading || destroyed) return
        if (!jobs.beginExternalAccess()) {
            status = AppText.t("Идёт печать. Проверка принтера станет доступна после её завершения.",
                "Printing is in progress. Printer check will be available when it finishes.")
            return
        }
        if (!afterJob) {
            showJobResult = false
            status = AppText.t("Проверяем принтер…", "Checking printer…")
        }
        reading = true
        snapshot = null
        reportText = ""
        testPreview = null
        val context = app.applicationContext
        Thread({
            var text: String? = null
            var details: UsbDiagnostics.Snapshot? = null
            var preview: ImageBitmap? = null
            var failure: Throwable? = null
            try {
                val usb = UsbDiagnostics.collect(context, true)
                details = usb
                text = buildReport(usb)
                preview = buildTestPagePreview()
            } catch (t: RuntimeException) {
                failure = t
                Log.w("M1132Print", "чтение диагностики не удалось", t)
            } catch (t: OutOfMemoryError) {
                failure = t
                Log.w("M1132Print", "чтение диагностики не удалось", t)
            } finally {
                jobs.endExternalAccess()
            }
            val fText = text
            val fPreview = preview
            val fFailure = failure
            main.post {
                reading = false
                if (destroyed) return@post
                if (fFailure != null) {
                    status = if (showJobResult) lastJobResult
                    else AppText.t("Не удалось проверить принтер. Попробуйте ещё раз.", "Could not check the printer. Try again.")
                    return@post
                }
                reportText = fText ?: ""
                snapshot = details
                if (fPreview != null) testPreview = fPreview
                status = if (showJobResult) lastJobResult else printers.status()
            }
        }, "usb-diagnostics").start()
    }

    private fun buildReport(usb: UsbDiagnostics.Snapshot): String {
        val layout = prefs.layout()
        val tone = prefs.tone()
        val pageSetup = AppText.fmt("%s; способ: %s, граница чёрного: %d",
            "%s; mode: %s, black threshold: %d",
            layout, prefs.mode().displayName(), prefs.threshold())
        val toneText = AppText.fmt("яркость %+d, контраст %+d, полутона %.2f%s",
            "brightness %+d, contrast %+d, midtones %.2f%s",
            tone.brightness(), tone.contrast(), tone.gammaPercent() / 100.0,
            if (tone.invert()) AppText.t(", негатив", ", negative") else "")
        val profile = "${PrinterProfile.M1132.displayName} (" +
                String.format(Locale.ROOT, "%04x:%04x", PrinterProfile.M1132.vendorId,
                        PrinterProfile.M1132.productId) + ")"
        return DiagnosticsReport(
            version(),
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), " +
                    "${Build.MANUFACTURER} ${Build.MODEL}",
            profile,
            usb.attached, usb.permitted, usb.devicePath, usb.vendorId, usb.productId, usb.lines,
            usb.deviceId, usb.portStatus,
            "$pageSetup; $toneText",
            app.statuses().get(),
            app.history().records(),
            false,
        ).render()
    }

    fun version(): String {
        return try {
            val info: PackageInfo = app.packageManager.getPackageInfo(app.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
            "${info.versionName} ($code)"
        } catch (e: Exception) {
            "?"
        }
    }

    fun printTestPage() {
        if (reading) {
            status = AppText.t("Сейчас проверяем принтер. Повторите попытку через секунду.",
                "Checking the printer right now. Try again in a second.")
            return
        }
        if (jobs.isBusy()) {
            status = AppText.t("Печать уже идёт. Дождитесь её завершения.",
                "Printing is already in progress. Wait for it to finish.")
            return
        }
        if (!printers.ready()) {
            status = AppText.fmt("Принтер не готов к печати. %s", "The printer is not ready to print. %s", printers.status())
            printers.refresh()
            printers.requestPermission()
            return
        }
        val source = testPageSource()
        try {
            val settings = PrintSettings.fromText("", 1, 1, prefs.density(), prefs.econo(),
                prefs.mode(), prefs.threshold(), prefs.tone())
            showJobResult = false
            lastJobResult = ""
            jobs.start(PrintJobRequest(null, source, settings, PrinterProfile.M1132, DetectedFormat.TEST))
            busy = true
            status = AppText.t("Отправляем тестовый лист…", "Sending the test page…")
        } catch (e: Exception) {
            Log.w("M1132Print", "тестовая страница не запущена", e)
            status = e.message ?: AppText.t("Не удалось запустить печать тестовой страницы.", "Could not start printing the test page.")
        }
    }

    private fun testPageSource(): TestPageSource {
        val tone = prefs.tone()
        val lines = arrayOf(
            AppText.fmt("Версия: %s", "Version: %s", version()),
            AppText.fmt("Телефон: Android %s (API %d), %s %s", "Phone: Android %s (API %d), %s %s",
                Build.VERSION.RELEASE, Build.VERSION.SDK_INT, Build.MANUFACTURER, Build.MODEL),
            AppText.fmt("Принтер: %s", "Printer: %s", PrinterProfile.M1132.displayName),
            AppText.fmt("Оформление: %s", "Layout: %s", prefs.layout()),
            AppText.fmt("Способ печати: %s, граница чёрного %d",
                "Processing mode: %s, black threshold %d", prefs.mode().displayName(), prefs.threshold()),
            AppText.fmt("Время: %s", "Time: %s", DiagnosticsReport.describeTime(System.currentTimeMillis())),
        )
        val toneText = AppText.fmt("Коррекция: яркость %+d, контраст %+d, полутона %.2f%s",
            "Correction: brightness %+d, contrast %+d, midtones %.2f%s",
            tone.brightness(), tone.contrast(), tone.gammaPercent() / 100.0,
            if (tone.invert()) AppText.t(", негатив", ", negative") else "")
        return TestPageSource(PrinterProfile.M1132.geometry(), lines, toneText)
    }

    private fun buildTestPagePreview(): ImageBitmap? {
        return try {
            val page = testPageSource()
            val raw = page.preview(0, PreviewRenderer.TEST_SIDE)
            PreviewRenderer.binarize(raw, prefs.mode(), prefs.threshold(), prefs.tone(), page).asImageBitmap()
        } catch (e: RuntimeException) {
            Log.w("M1132Print", "не удалось нарисовать тестовую страницу", e)
            null
        }
    }
}
