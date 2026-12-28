package org.m1132print

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * The only main screen. All UI state lives in [MainController]; the Compose tree only renders it and
 * forwards actions. The print engine, USB, document import and job lifecycle remain the Java classes.
 */
class MainActivity : ComponentActivity() {
    private lateinit var controller: MainController
    private lateinit var prefs: PrintPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        prefs = PrintPreferences(this)
        controller = MainController(this, prefs)
        setContent {
            AppTheme {
                MainScreen(controller)
            }
        }
        handleIntent(intent)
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
        controller.rescan()
    }

    private fun handleIntent(i: Intent?) {
        if (i == null) return
        val uris = ArrayList<Uri>()
        when (i.action) {
            Intent.ACTION_SEND_MULTIPLE -> uris.addAll(multiStreamOf(i))
            Intent.ACTION_SEND -> streamOf(i)?.let { uris.add(it) }
            Intent.ACTION_VIEW -> i.data?.let { uris.add(it) }
        }
        if (uris.isNotEmpty()) {
            i.action = Intent.ACTION_MAIN        // don't reload the same document on the next onNewIntent
            controller.loadDocuments(uris)
        }
    }

    private fun multiStreamOf(i: Intent): List<Uri> {
        val out = ArrayList<Uri>()
        i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.forEach { if (it != null) out.add(it) }
        if (out.isEmpty()) {
            val clip = i.clipData
            if (clip != null) for (k in 0 until clip.itemCount) clip.getItemAt(k).uri?.let { out.add(it) }
        }
        return out
    }

    private fun streamOf(i: Intent): Uri? {
        i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let { return it }
        val clip = i.clipData
        return if (clip != null && clip.itemCount == 1) clip.getItemAt(0).uri else null
    }
}

internal fun defaultMode(metadata: DocumentMetadata?): Rasterizer.Mode =
    if (metadata != null && metadata.imagesOnly()) Rasterizer.Mode.FLOYD_STEINBERG
    else Rasterizer.Mode.THRESHOLD

internal fun reflowsContent(metadata: DocumentMetadata?): Boolean =
    metadata != null && (metadata.format() == DetectedFormat.TEXT || metadata.format() == DetectedFormat.CSV)

/**
 * Process-wide document/job state plus the UI-facing actions. It holds Compose state, but no View or
 * Activity: the activity may be recreated while a job runs and the controller is rebuilt around the same
 * PrintJobManager/DocumentHolder.
 *
 * Two status channels are kept apart on purpose:
 *  - [printerStatus] is the USB/printer state and is shown once, in the printer row;
 *  - [status] is the current job phase, shown only while a job is active;
 *  - [message] is a user-facing notice (import/print error, printer disconnected);
 *  - [outcome] is set once, when the current job reaches a terminal state.
 */
internal class MainController(context: Context, private val prefs: PrintPreferences) {
    private val app = context.applicationContext as PrintApp
    private val printers = app.printers()
    private val documents = app.documents()
    private val jobs = app.jobs()
    private val main = Handler(Looper.getMainLooper())
    private val previews = MainScope()
    private val requests = PreviewRequests()
    private var observedRevision = documents.revision()
    private var previewRevision = -1L
    private var previewJob: Job? = null
    val navigationPage: Int get() = requests.target(previewPage)
    private val memory = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

    val languageMode: PrintPreferences.LanguageMode get() = prefs.languageMode()

    fun setLanguage(mode: PrintPreferences.LanguageMode) {
        prefs.saveLanguageMode(mode)
        app.applyLanguagePreference()
        printers.refresh()
    }

    var printerStatus by mutableStateOf(printers.status())
    var attached by mutableStateOf(printers.device() != null)
    var printerReady by mutableStateOf(printers.ready())
    var metadata by mutableStateOf(documents.metadata())
    var preview by mutableStateOf<ImageBitmap?>(null)
    var previewPage by mutableIntStateOf(0)
    var pageCount by mutableIntStateOf(documents.printablePageCount())
    var documentPageCount by mutableIntStateOf(documents.pageCount())
    var perSheet by mutableIntStateOf(documents.perSheet())
    var canNUp by mutableStateOf(documents.canNUp())
    var editable by mutableStateOf(documents.source() is CompositeDocumentSource)
    var loading by mutableStateOf(false)
    var loadingPreview by mutableStateOf(false)
    var loadingLayout by mutableStateOf(false)
    var busy by mutableStateOf(jobs.isBusy())
    var progress by mutableStateOf(jobs.current())
    var status by mutableStateOf("")
    var outcome by mutableStateOf<JobOutcome?>(null)
    var message by mutableStateOf<String?>(null)

    var setup by mutableStateOf(
        PrintSetup(
            layout = documents.layout(),
            mode = prefs.mode(),
            threshold = prefs.threshold(),
            econo = prefs.econo(),
            tone = prefs.tone(),
            density = prefs.density(),
            pages = "",
            copies = 1,
            perSheet = documents.perSheet(),
        ),
    )

    @Volatile private var destroyed = false
    @Volatile private var importCancelled = false
    var cancellingImport by mutableStateOf(false)
        private set
    private var started = false
    private var subscribed = false
    private var pendingLayout: PageLayout? = null

    private val printerListener = object : PrinterManager.Listener {
        override fun onPrinterChanged() {
            printerStatus = printers.status()
            attached = printers.device() != null
            printerReady = printers.ready()
            if (!started) return
            if (!printerReady && busy) message = AppText.t(
                "Принтер отключён. Печать будет остановлена.",
                "Printer disconnected. Printing will be stopped.",
            )
        }
    }

    private val jobListener = object : PrintJobManager.Listener {
        override fun onProgress(p: PrintProgress) {
            progress = p
            busy = !p.isTerminal() && p.state() != PrintJobState.CREATED
            if (!subscribed) return
            if (p.message().isNotEmpty()) updateStatus(p.message())
            if (p.isTerminal()) {
                outcome = p.outcome()
                message = null
                if (!p.outcome().confirmed() && p.outcome() != JobOutcome.FAILED
                    && p.outcome() != JobOutcome.CANCELLED_BEFORE_TRANSFER) {
                    log("Задание не подтверждено принтером: физический результат неизвестен.")
                }
                if (preview == null) renderPage(previewPage)
            }
        }
    }

    fun start() {
        if (destroyed || started) return
        started = true
        printers.addListener(printerListener)
        subscribed = false
        jobs.addListener(jobListener)
        subscribed = true
        printers.refresh()
        printers.autoRequestPermission()
        restore()
    }

    fun stop() {
        if (!started) return
        started = false
        printers.removeListener(printerListener)
        jobs.removeListener(jobListener)
    }

    fun destroy() {
        destroyed = true
        requests.cancel()
        previews.cancel()
        stop()
    }

    fun rescan() {
        printers.refresh()
        printers.requestPermission()
    }

    private fun restore() {
        if (observedRevision != documents.revision()) {
            requests.cancel()
            previewJob?.cancel()
            loadingPreview = false
            preview = null
            previewRevision = -1L
            previewPage = 0
            pendingLayout = null
            outcome = null
            setup = setup.copy(layout = documents.layout(), pages = "", copies = 1,
                mode = prefs.mode(), threshold = prefs.threshold(), tone = prefs.tone(),
                density = prefs.density(), econo = prefs.econo())
        }
        refreshDocumentState()
        val source = documents.printable()
        if (source != null && preview == null && !busy && !loadingPreview) {
            previewPage = previewPage.coerceIn(0, maxOf(0, source.pageCount() - 1))
            renderPage(previewPage)
        }
    }

    private fun refreshDocumentState() {
        observedRevision = documents.revision()
        metadata = documents.metadata()
        pageCount = documents.printablePageCount()
        documentPageCount = documents.pageCount()
        perSheet = documents.perSheet()
        canNUp = documents.canNUp()
        editable = documents.source() is CompositeDocumentSource
        if (setup.perSheet != perSheet) setup = setup.copy(perSheet = perSheet)
    }

    private fun documentChanged(): Boolean {
        if (observedRevision == documents.revision()) return false
        restore()
        report(AppText.t(
            "Документ изменился. Посмотрите обновлённый предпросмотр.",
            "The document has changed. Check the updated preview.",
        ))
        return true
    }

    fun loadDocuments(uris: List<Uri>) {
        if (uris.isEmpty() || loading) return
        if (PreviewQueue.reading || loadingPreview || loadingLayout) {
            report(AppText.t(
                "Дождитесь окончания предпросмотра и откройте файл снова.",
                "Wait for the preview to finish, then open the file again.",
            ))
            return
        }
        if (busy) {
            report(AppText.t(
                "Нельзя открыть новый документ, пока идёт печать.",
                "Cannot open a new document while printing.",
            ))
            return
        }
        importCancelled = false
        val initialRevision = documents.revision()
        loading = true
        message = null
        log(if (uris.size == 1) "Открываем документ…" else "Открываем файлы: ${uris.size}…")
        val context = app.applicationContext
        Thread({
            val imported = try {
                PageSources.openMany(context, uris, ImportLimits.defaults(),
                    PageSources.Cancellation { destroyed || importCancelled })
            } catch (t: Throwable) {
                main.post {
                    loading = false
                    cancellingImport = false
                    if (!destroyed && !importCancelled) report(AppText.fmt(
                        "Не удалось открыть файл: %s",
                        "Could not open the file: %s",
                        t.message ?: t.toString(),
                    ))
                }
                return@Thread
            }
            main.post {
                loading = false
                cancellingImport = false
                if (destroyed || importCancelled) {
                    imported.close()
                    return@post
                }
                if (documents.revision() != initialRevision || PreviewQueue.reading) {
                    imported.close()
                    restore()
                    report(AppText.t(
                        "Документ изменился или сейчас занят. Откройте его снова.",
                        "The document has changed or is busy. Open it again.",
                    ))
                    return@post
                }
                try {
                    documents.replace(imported.source(), imported.metadata())
                } catch (e: RuntimeException) {
                    imported.close()
                    report(e.message ?: AppText.t(
                        "Документ используется во время печати.",
                        "The document is in use during printing.",
                    ))
                    return@post
                }
                previewPage = 0
                preview = null
                status = ""
                outcome = null
                metadata = imported.metadata()
                refreshDocumentState()
                setup = setup.copy(
                    mode = defaultMode(imported.metadata()),
                    perSheet = 1,
                    pages = "",
                )
                prefs.save(setup.layout, setup.mode, setup.threshold, setup.density,
                    setup.econo, setup.tone)
                logDocumentInfo(imported.metadata())
                if (reflowsContent(imported.metadata())) {
                    log("Текст переливается по печатной области: ориентация и масштаб к содержимому не применяются.")
                }
                renderPage(0)
            }
        }, "load-doc").start()
    }

    private fun logDocumentInfo(meta: DocumentMetadata) {
        val files = (documents.source() as? CompositeDocumentSource)?.sourceCount() ?: 1
        log("Документ загружен: ${meta.format().displayName()}, страниц ${meta.pageCount()}, " +
                "${PageSources.humanBytes(meta.sizeBytes())}" +
                if (files > 1) ", файлов: $files" else "")
        meta.warnings().forEach { log("Внимание: $it") }
    }

    suspend fun supplementaryPreview(index: Int, side: Int): ImageBitmap? {
        val size = PreviewNavigation.limit(side, memory.isLowRamDevice, memory.memoryClass)
        if (size == 0) return null
        val base = preview
        val options = setup
        return PreviewQueue.render(index, size, options) {
            if (destroyed || loading || busy || loadingPreview || loadingLayout || documents.isBusy() ||
                previewRevision != documents.revision() || preview !== base || options != setup ||
                index !in 0 until pageCount) null
            else documents.printable()
        }
    }

    fun renderPage(index: Int) {
        if (destroyed || loading || busy || index !in 0 until pageCount || loadingLayout) return
        if (documentChanged()) return
        val revision = observedRevision
        val token = requests.start(index)
        previewJob?.cancel()
        loadingPreview = true
        previewJob = previews.launch {
            try {
                val bitmap = PreviewQueue.render(index, PreviewRenderer.DOCUMENT_SIDE, setup) {
                    if (!requests.current(token) || busy || documents.isBusy() ||
                        revision != documents.revision()) null else documents.printable()
                }
                if (!requests.current(token)) return@launch
                if (revision != documents.revision()) {
                    if (!loadingLayout) restore()
                    return@launch
                }
                preview = bitmap
                previewRevision = if (bitmap == null) -1L else revision
                previewPage = index
                if (bitmap == null) report(AppText.fmt(
                    "Не удалось показать страницу %d.",
                    "Could not show page %d.",
                    index + 1,
                ))
            } finally {
                if (requests.current(token)) {
                    requests.finish(token)
                    loadingPreview = false
                }
            }
        }
    }

    fun commitSetup(newSetup: PrintSetup) {
        if (busy || loading || documentChanged()) return
        val old = setup
        if (newSetup.perSheet != old.perSheet) {
            if (!documents.setNUp(newSetup.perSheet)) {
                message = AppText.t(
                    "Несколько страниц на листе доступны только для изображений.",
                    "Multiple pages per sheet are available for images only.",
                )
                setup = setup.copy(perSheet = documents.perSheet())
                return
            }
            previewPage = 0
        }
        setup = newSetup
        prefs.save(newSetup.layout, newSetup.mode, newSetup.threshold, newSetup.density,
            newSetup.econo, newSetup.tone)
        refreshDocumentState()
        if (newSetup.layout != old.layout || (!documents.isEmpty() && documents.printable() == null)) {
            applyLayout(newSetup.layout)
        } else if (newSetup.perSheet != old.perSheet
            || newSetup.mode != old.mode
            || newSetup.threshold != old.threshold
            || newSetup.tone != old.tone
        ) {
            renderPage(previewPage)
        }
    }

    private fun applyLayout(newLayout: PageLayout) {
        if (loadingLayout) {
            pendingLayout = newLayout
            return
        }
        loadingLayout = true
        val revision = observedRevision
        Thread({
            val applied = try {
                documents.setLayout(newLayout, revision)
            } catch (t: Throwable) {
                false
            }
            main.post {
                if (destroyed) return@post
                loadingLayout = false
                if (!applied) {
                    pendingLayout = null
                    if (documentChanged()) {
                        if (!documents.isEmpty() && documents.printable() == null) {
                            report(AppText.t(
                                "Не удалось применить настройки листа. Попробуйте ещё раз или откройте документ заново.",
                                "Could not apply the page settings. Try again or open the document again.",
                            ))
                        }
                        return@post
                    }
                    setup = setup.copy(layout = documents.layout())
                    prefs.save(setup.layout, setup.mode, setup.threshold, setup.density,
                        setup.econo, setup.tone)
                    message = AppText.t(
                        "Настройки листа не применены: документ используется во время печати.",
                        "Page settings were not applied: the document is in use during printing.",
                    )
                    return@post
                }
                if (metadata !== documents.metadata() || documents.layout() != newLayout) {
                    restore()
                    return@post
                }
                observedRevision = documents.revision()
                val next = pendingLayout
                pendingLayout = null
                if (next != null && next != documents.layout()) {
                    applyLayout(next)
                    return@post
                }
                refreshDocumentState()
                previewPage = 0
                renderPage(0)
            }
        }, "page-layout").start()
    }

    fun movePage(delta: Int) {
        if (loadingLayout || documents.isBusy() || documentChanged()) return
        val composite = documents.source() as? CompositeDocumentSource ?: return
        if (busy || loading || perSheet > 1) return
        val target = previewPage + delta
        if (target < 0 || target >= composite.pageCount()) return
        composite.movePage(previewPage, target)
        documents.refreshSheets()
        refreshDocumentState()
        previewPage = target.coerceAtMost(maxOf(0, pageCount - 1))
        setup = setup.copy(pages = "")
        log("Страница ${target + 1} из ${composite.pageCount()}")
        renderPage(previewPage)
    }

    fun deletePage() {
        if (loadingLayout || documents.isBusy() || documentChanged()) return
        val composite = documents.source() as? CompositeDocumentSource ?: return
        if (busy || loading || perSheet > 1) return
        try {
            composite.removePage(previewPage)
        } catch (e: IllegalArgumentException) {
            report(e.message ?: AppText.t(
                "Эту страницу нельзя удалить.",
                "This page cannot be deleted.",
            ))
            return
        }
        documents.refreshSheets()
        refreshDocumentState()
        previewPage = previewPage.coerceAtMost(maxOf(0, pageCount - 1))
        setup = setup.copy(pages = "")
        log("Страница удалена, осталось: ${composite.pageCount()}")
        renderPage(previewPage)
    }

    fun startPrint() {
        if (PreviewQueue.reading || loadingPreview || loadingLayout) return
        if (documentChanged()) return
        if (preview == null || previewRevision != observedRevision) {
            report(AppText.t(
                "Дождитесь обновления предпросмотра перед печатью.",
                "Wait for the preview to update before printing.",
            ))
            renderPage(previewPage)
            return
        }
        val source = documents.printable() ?: return
        if (loading || busy) return
        if (!printerReady) {
            rescan()
            report(AppText.fmt(
                "Принтер не готов к печати. %s",
                "The printer is not ready. %s",
                printers.status(),
            ))
            return
        }
        val settings = try {
            PrintSettings.fromText(setup.pages, source.pageCount(), setup.copies, setup.density,
                setup.econo, setup.mode, setup.threshold, setup.tone)
        } catch (e: IllegalArgumentException) {
            report(e.message ?: AppText.t(
                "Проверьте настройки печати.",
                "Check the print settings.",
            ))
            return
        }
        val request = try {
            PrintJobRequest(null, source, settings, PrinterProfile.M1132,
                metadata?.format() ?: DetectedFormat.UNKNOWN)
        } catch (e: IllegalArgumentException) {
            report(e.message ?: AppText.t(
                "Не удалось подготовить задание к печати.",
                "Could not prepare the print job.",
            ))
            return
        }
        message = null
        outcome = null
        busy = true
        updateStatus(AppText.t("Готовим печать…", "Preparing to print…"))
        log("Лист: ${setup.layout}, способ: ${setup.mode.displayName()}, граница ${setup.threshold}, " +
                "плотность ${setup.density}/5")
        if (setup.mode == Rasterizer.Mode.THRESHOLD && metadata?.imagesOnly() == true) {
            log("Режим «Порог» печатает фото только чёрным и белым. Для фотографий включите «Флойд–Стейнберг».")
        }
        try {
            jobs.start(request, previewRevision)
        } catch (e: IllegalStateException) {
            busy = false
            report(e.message ?: AppText.t(
                "Не удалось запустить печать.",
                "Could not start printing.",
            ))
        }
    }

    fun cancel() {
        if (loading) {
            importCancelled = true
            cancellingImport = true
            return
        }
        jobs.cancel()
        log("Отмена…")
    }

    private fun updateStatus(text: String) {
        if (text == status) return
        status = text
        Log.i("M1132Print", text)
    }

    /** User-facing notice, shown once above the print bar; also written to logcat for support. */
    private fun report(text: String) {
        message = text
        Log.i("M1132Print", text)
    }

    fun log(line: String) {
        Log.i("M1132Print", line)
    }
}
