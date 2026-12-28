package org.m1132print;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicLong;

/**
 * One print job, run on its own thread:
 *
 *   PageSource --bands--> Rasterizer --PBM--> [foo2xqx stdin ... stdout] --XQX--> USB bulk OUT
 *
 * Three helper threads run alongside: one pumps foo2xqx's output into the printer, one drains its stderr,
 * one reads the printer's status messages from the IN endpoint (CUPS does the same, so a chatty printer
 * never stalls). Back-pressure is automatic: when the printer is busy the pump blocks, the pipe fills,
 * foo2xqx blocks, and the renderer waits.
 *
 * The job reads only its immutable {@link PrintJobRequest} and reports {@link PrintProgress} snapshots.
 * Completion is decided once, in {@link JobOutcome}: a finished transfer is not a confirmed print, and a
 * cancellation after the first byte leaves the device state unknown. The terminal snapshot is delivered
 * exactly once.
 */
final class PrintJob implements Runnable {
    interface Listener {
        /** Called on the main thread; the terminal snapshot is the last one. */
        void onProgress(PrintProgress progress);

        /**
         * Called once per job from the job thread after the transfer, with the last PJL status the printer
         * sent (may be empty). Diagnostics uses it to show DISPLAY/CODE/USTATUS with a timestamp; it never
         * affects the job outcome.
         */
        void onPjlStatus(String display, String code, boolean jobEnded, long atMillis);
    }

    private static final class CancelledException extends Exception {
        private static final long serialVersionUID = 1L;
    }

    /** Ends a PJL job and returns the printer to idle; sent best-effort after a failed job. */
    private static final byte[] TRAILER =
            "\033%-12345X@PJL EOJ\n\033%-12345X".getBytes(StandardCharsets.US_ASCII);
    private static final int WRITE_TIMEOUT_MS = 30_000;
    private static final long WAIT_FOR_PRINT_MS = 90_000;
    /** A printer that has sent nothing for this long is treated as "does not report status". */
    private static final long STATUS_SILENCE_MS = 5_000;
    /** Upper bound on the converter finishing after its stdin is closed. */
    private static final long PROCESS_EXIT_TIMEOUT_MS = 120_000;
    private static final int TRAILER_TIMEOUT_MS = 3_000;
    private static final int STDERR_LIMIT = 4096;

    private final Context ctx;
    private final UsbManager usbManager;
    private final UsbDevice device;
    private final PrintJobRequest request;
    private final PageSource source;
    private final PrintSettings settings;
    private final Listener listener;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private volatile boolean cancelled;
    private volatile Throwable pumpError;
    private volatile boolean usbFailed;
    private volatile boolean readerRunning = true;
    private boolean trailerAttempted;
    private boolean closeStarted;
    private final AtomicLong sent = new AtomicLong();
    private final PjlStatus status = new PjlStatus();
    private final StringBuilder stderr = new StringBuilder();

    /** Facts collected while sending; the outcome is derived from them once, after cleanup. */
    private static final class Attempt {
        int pagesExpected;
        int pagesProcessed;
        boolean jobEnded;
        boolean failed;
        boolean cleanupFailed;
        String error;
    }

    PrintJob(Context ctx, UsbManager usbManager, UsbDevice device, PrintJobRequest request, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.usbManager = usbManager;
        this.device = device;
        this.request = request;
        this.source = request.source();
        this.settings = request.settings();
        this.listener = listener;
    }

    void cancel() {
        cancelled = true;
    }

    private void publish(final PrintJobState state, final int done, final int total, String message) {
        final PrintProgress snapshot =
                new PrintProgress(state, done, Math.max(total, done), sent.get(), message, null);
        ui.post(new Runnable() {
            @Override
            public void run() {
                listener.onProgress(snapshot);
            }
        });
    }

    @Override
    public void run() {
        Attempt attempt = new Attempt();
        attempt.pagesExpected = request.totalPages();
        try {
            execute(attempt);
        } catch (Throwable t) {
            // Stopping the pump can also break the encoder's stdin. Preserve genuine USB failures.
            attempt.failed = usbFailed || !(t instanceof CancelledException
                    || pumpError instanceof BulkTransferWriter.Cancelled);
            if (attempt.error == null) attempt.error = describe(t);
        }
        JobOutcome outcome = JobOutcome.decide(cancelled, attempt.failed, sent.get(), attempt.jobEnded);
        String message = describe(outcome, attempt);
        if (attempt.cleanupFailed) message += AppText.t(" Не удалось полностью освободить принтер после печати.",
                " Could not fully release the printer after printing.");
        try {
            listener.onPjlStatus(status.lastDisplay(), status.lastCode(), status.jobEnded(),
                    status.lastFeedAt());
        } catch (RuntimeException ignored) {
            // diagnostics must never change the outcome or suppress the terminal snapshot
        }
        final PrintProgress terminal = new PrintProgress(PrintJobState.DONE, attempt.pagesProcessed,
                attempt.pagesExpected, sent.get(), message, outcome);
        ui.post(new Runnable() {
            @Override
            public void run() {
                listener.onProgress(terminal);
            }
        });
    }

    /**
     * Sends the document and reports what the printer said. Cleanup failures are reported separately
     * so they cannot overwrite the transfer outcome.
     */
    private void execute(Attempt a) throws Exception {
        UsbPrinter usb = new UsbPrinter();
        Process proc = null;
        Thread pump = null;
        Thread reader = null;
        Thread errDrain = null;
        boolean transferred = false;
        try {
            if (cancelled) throw new CancelledException();
            publish(PrintJobState.CONNECTING, 0, a.pagesExpected, AppText.t("Подключаемся к принтеру…", "Connecting to printer…"));
            usb.open(usbManager, device, request.profile());
            String id = usb.deviceId();
            if (id != null && !id.isEmpty()) publish(PrintJobState.CONNECTING, 0, a.pagesExpected,
                    AppText.t("Проверяем модель принтера…", "Checking printer model…"));
            if (!request.profile().deviceIdAccepted(id)) {
                throw new IOException(AppText.t("Этот принтер не подходит: приложение настроено на ",
                        "This printer is not supported: the app is configured for ")
                        + request.profile().displayName + AppText.t(". Данные не отправлены.",
                        ". No data was sent."));
            }
            int st = usb.portStatus();
            if (cancelled) throw new CancelledException();
            if (st >= 0 && (st & 0x20) != 0) {
                throw new IOException(AppText.t("В лотке нет бумаги. Задание не отправлено. Положите бумагу и "
                        + "сбросьте ошибку E1 на принтере, если она горит. Перед повтором проверьте, "
                        + "не вышли ли листы предыдущего задания.",
                        "There is no paper in the tray. The job was not sent. Load paper and "
                        + "clear error E1 on the printer if it is lit. Before retrying, check that "
                        + "pages from the previous job are not still coming out."));
            } else if (st >= 0 && (st & 0x08) == 0) {
                publish(PrintJobState.CONNECTING, 0, a.pagesExpected,
                        AppText.t("Принтер сообщает об ошибке. Проверьте крышку, тонер и замятие бумаги.",
                        "The printer reports an error. Check the cover, toner and paper jam."));
            }
            drainStatus(usb);
            if (cancelled) throw new CancelledException();

            // One page: let the printer repeat it. Several pages: repeat the whole set, so copies are collated.
            boolean single = settings.pagesSelected() == 1;
            int nFlag = single ? settings.copies() : 1;
            int loops = single ? 1 : settings.copies();

            if (cancelled) throw new CancelledException();
            proc = Foo2xqx.start(ctx, nFlag, settings.density(), settings.econo());
            final Process p = proc;
            final UsbPrinter u = usb;

            errDrain = new Thread(new Runnable() {
                @Override
                public void run() {
                    byte[] b = new byte[1024];
                    try (InputStream in = p.getErrorStream()) {
                        int n;
                        while ((n = in.read(b)) > 0) {
                            synchronized (stderr) {
                                if (stderr.length() < STDERR_LIMIT) {
                                    stderr.append(new String(b, 0, n, StandardCharsets.UTF_8));
                                }
                            }
                        }
                    } catch (IOException ignored) {
                        // process is gone
                    }
                }
            }, "foo2xqx-stderr");
            errDrain.start();

            pump = new Thread(new Runnable() {
                @Override
                public void run() {
                    byte[] b = new byte[64 * 1024];
                    try (InputStream in = p.getInputStream()) {
                        int n;
                        while ((n = in.read(b)) > 0) {
                            try {
                                u.write(b, 0, n, WRITE_TIMEOUT_MS, () -> cancelled, new BulkTransferWriter.Progress() {
                                    @Override
                                    public void accepted(int chunkBytes, long totalBytes) {
                                        sent.addAndGet(chunkBytes);
                                    }
                                });
                            } catch (BulkTransferWriter.Cancelled stop) {
                                throw stop;
                            } catch (IOException | RuntimeException e) {
                                usbFailed = true;
                                throw e;
                            }
                        }
                    } catch (Throwable t) {
                        pumpError = t;
                        p.destroy();            // unblocks the renderer's write to foo2xqx
                    }
                }
            }, "usb-pump");
            pump.start();

            if (usb.hasIn()) {
                reader = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        byte[] b = new byte[512];
                        while (readerRunning) {
                            int n = u.readIn(b, 500);
                            if (n > 0) status.feed(b, n, System.currentTimeMillis());
                        }
                    }
                }, "usb-status");
                reader.start();
            } else {
                publish(PrintJobState.SENDING, 0, a.pagesExpected,
                        AppText.t("Принтер не сообщает статус печати. Проверить завершение задания не получится.",
                        "The printer does not report print status. Job completion cannot be verified."));
            }

            OutputStream os = new BufferedOutputStream(p.getOutputStream(), 1 << 16);
            renderAll(os, loops, a);
            os.close();                     // EOF: foo2xqx writes the end-of-job trailer and exits

            int rc = waitForProcess(p, PROCESS_EXIT_TIMEOUT_MS);
            pump.join(WRITE_TIMEOUT_MS + 5_000L);
            if (pump.isAlive()) {
                throw new IOException(AppText.t("Передача данных не остановилась после подготовки задания",
                        "Data transfer did not stop after job preparation") + errText());
            }
            if (pumpError != null) throw explain(pumpError);
            if (rc == PROCESS_TIMED_OUT) {
                throw new IOException(AppText.t("Подготовка задания заняла больше ", "Job preparation took more than ")
                        + PROCESS_EXIT_TIMEOUT_MS / 1000
                        + AppText.t(" с после отправки последнего байта", " s after the last byte was sent")
                        + errText());
            }
            if (rc != 0) throw new IOException(AppText.t("Не удалось подготовить задание к печати (код ",
                    "Could not prepare the job for printing (code ") + rc + ")" + errText());
            transferred = true;
            // A single raster represents all device-side copies only after a complete transfer.
            if (single) a.pagesProcessed = a.pagesExpected;

            publish(PrintJobState.AWAITING_DEVICE, a.pagesProcessed, a.pagesExpected,
                    AppText.t("Задание отправлено (", "Job sent (") + sent.get() / 1024
                            + AppText.t(" КБ). Ждём подтверждения принтера…", " KB). Waiting for printer confirmation…"));
            a.jobEnded = waitForPrinter(usb);
            if (!a.jobEnded && status.jobRejected()) {
                throw new IOException(AppText.t("Принтер отклонил задание.", "The printer rejected the job."));
            }
            if (a.jobEnded) {
                publish(PrintJobState.AWAITING_DEVICE, a.pagesProcessed, a.pagesExpected,
                        AppText.t("Принтер подтвердил печать.", "The printer confirmed printing."));
            } else if (!cancelled) {
                publish(PrintJobState.AWAITING_DEVICE, a.pagesProcessed, a.pagesExpected,
                        AppText.t("Принтер не подтвердил печать. Проверьте, вышел ли лист.",
                        "The printer did not confirm printing. Check whether the page came out."));
            }
        } finally {
            try {
                ensureReleased(proc, pump, reader, errDrain, usb, transferred);
            } catch (Throwable cleanupFailure) {
                // Preserve the transfer outcome, including a JOB END already received.
                a.cleanupFailed = true;
            }
        }
    }

    /**
     * Keeps waiting for the helper threads and only then destroys the connection and document lease.
     * The terminal snapshot is posted after this returns, so ownership is never released while a helper
     * thread may still be inside a USB call.
     */
    private void ensureReleased(Process proc, Thread pump, Thread reader, Thread errDrain, UsbPrinter usb,
            boolean transferred) {
        try {
            while (!release(proc, pump, reader, errDrain, usb, transferred)) {
                joinUntilDone(pump);
                joinUntilDone(reader);
            }
        } finally {
            // Even a failure during process teardown or trailer preparation must not release
            // the manager's reservation with a worker still using the connection.
            readerRunning = false;
            joinUntilDone(pump);
            joinUntilDone(reader);
            if (!closeStarted) closeResources(usb);
        }
    }

    private static void joinUntilDone(Thread thread) {
        if (thread == null) return;
        boolean interrupted = false;
        while (thread.isAlive()) {
            try {
                thread.join();
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }

    /**
     * Attempts one cleanup pass.
     *
     * @return true only after both USB workers are dead, the USB connection is closed and the
     *         document page is ended; false leaves USB and document ownership intact for a later pass
     */
    private boolean release(Process proc, Thread pump, Thread reader, Thread errDrain, UsbPrinter usb,
            boolean transferred) {
        readerRunning = false;
        if (!transferred && proc != null) {
            try {
                proc.destroy();
            } catch (RuntimeException failure) {
                // Still wait for USB workers before relinquishing ownership.
                synchronized (stderr) {
                    if (stderr.length() < STDERR_LIMIT) stderr.append(AppText.t(" Не удалось остановить кодировщик.", " Could not stop the encoder."));
                }
            }
        }
        if (pump != null) {
            // Never close the USB connection while the pump may still be inside bulkTransfer().
            try {
                pump.join(TRAILER_TIMEOUT_MS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        if (pump != null && pump.isAlive()) return false;
        if (!transferred && !trailerAttempted && pump != null && sent.get() > 0 && !usbFailed) {
            trailerAttempted = true;
            try {
                // Terminate the PJL job so the printer leaves the interrupted job and returns to idle.
                usb.write(TRAILER, 0, TRAILER.length, TRAILER_TIMEOUT_MS);
            } catch (Exception ignored) {
                // best effort only
            }
        }
        if (errDrain != null) {
            try {
                errDrain.join(1000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        if (reader != null) {
            try {
                reader.join(1500);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        if (reader != null && reader.isAlive()) return false;
        closeResources(usb);
        return true;
    }

    private void closeResources(UsbPrinter usb) {
        closeStarted = true;
        try {
            usb.close();
        } finally {
            source.endPage();
        }
    }

    private void renderAll(OutputStream os, int loops, Attempt a) throws IOException, CancelledException {
        Bitmap band = Bitmap.createBitmap(Rasterizer.PAGE_W, Rasterizer.BAND_H, Bitmap.Config.ARGB_8888);
        int[] px = new int[Rasterizer.PAGE_W * Rasterizer.BAND_H];
        byte[] packed = new byte[Rasterizer.BPL * Rasterizer.BAND_H];
        Rasterizer rast = new Rasterizer(settings.mode(), settings.threshold(), Rasterizer.PAGE_W,
                settings.tone());
        byte[] header = Rasterizer.pbmHeader();
        try {
            for (int loop = 0; loop < loops; loop++) {
                for (int index = 0; index < settings.pagesSelected(); index++) {
                    if (cancelled) throw new CancelledException();
                    String message = settings.pagesSelected() == 1 && settings.copies() > 1
                            ? AppText.t("Готовим страницу для печати нескольких копий…",
                                    "Preparing the page for multiple copies…")
                            : AppText.fmt("Готовим и отправляем страницу %d из %d…",
                                    "Preparing and sending page %d of %d…",
                                    a.pagesProcessed + 1, a.pagesExpected);
                    publish(PrintJobState.SENDING, a.pagesProcessed, a.pagesExpected, message);
                    source.beginPage(settings.pageAt(index));
                    try {
                        os.write(header);
                        rast.startPage();
                        for (int y0 = 0; y0 < Rasterizer.PAGE_H; y0 += Rasterizer.BAND_H) {
                            if (cancelled) throw new CancelledException();
                            band.eraseColor(Color.WHITE);
                            source.drawBand(band, y0);
                            int rows = Math.min(Rasterizer.BAND_H, Rasterizer.PAGE_H - y0);
                            band.getPixels(px, 0, Rasterizer.PAGE_W, 0, 0, Rasterizer.PAGE_W, rows);
                            rast.packRows(px, rows, packed);
                            source.overlayReference(packed, Rasterizer.PAGE_W, Rasterizer.PAGE_H, y0, rows);
                            os.write(packed, 0, rows * Rasterizer.BPL);
                        }
                    } finally {
                        source.endPage();
                    }
                    a.pagesProcessed++;
                }
            }
        } finally {
            // an IOException (broken pipe) here usually means foo2xqx or the USB pump died;
            // execute() reports the real cause
            band.recycle();
        }
    }

    /** Discards status bytes left by previous jobs before this job enables its own USTATUS requests. */
    private void drainStatus(UsbPrinter usb) {
        if (!usb.hasIn()) return;
        byte[] buffer = new byte[512];
        for (int i = 0; i < 8; i++) {
            if (usb.readIn(buffer, 100) <= 0) return;
        }
    }

    /**
     * After the last byte is out the printer still prints; wait for its "job end" message, but never forever.
     *
     * @return true only if the printer itself reported USTATUS JOB END
     */
    private boolean waitForPrinter(UsbPrinter usb) throws InterruptedException {
        if (!usb.hasIn()) return false;
        long start = SystemClock.elapsedRealtime();
        while (!cancelled && !status.jobEnded()) {
            long waited = SystemClock.elapsedRealtime() - start;
            if (waited > WAIT_FOR_PRINT_MS) break;
            if (!status.hasData() && waited > STATUS_SILENCE_MS) break;   // this printer does not report
            Thread.sleep(300);
        }
        return status.jobEnded();
    }

    /** Marker for a converter that ignored its end of input; never a real process exit code. */
    private static final int PROCESS_TIMED_OUT = Integer.MIN_VALUE;

    /** Waits for the converter without giving a hung process the rest of the job. */
    private int waitForProcess(Process p, long timeoutMs) throws InterruptedException, CancelledException {
        long start = SystemClock.elapsedRealtime();
        while (true) {
            try {
                return p.exitValue();
            } catch (IllegalThreadStateException stillRunning) {
                if (cancelled) {
                    p.destroy();
                    throw new CancelledException();
                }
                if (SystemClock.elapsedRealtime() - start > timeoutMs) {
                    p.destroy();
                    return PROCESS_TIMED_OUT;
                }
                Thread.sleep(100);
            }
        }
    }

    private String describe(JobOutcome outcome, Attempt a) {
        StringBuilder sb = new StringBuilder();
        switch (outcome) {
            case DEVICE_REPORTED_JOB_END:
                sb.append(AppText.fmt("Принтер подтвердил печать. Страниц: %d.",
                        "The printer confirmed printing. Pages: %d.", a.pagesExpected));
                break;
            case TRANSFERRED_STATUS_UNKNOWN:
                sb.append(AppText.fmt("Задание отправлено (%d КБ), но принтер не подтвердил печать. "
                                + "Проверьте, вышел ли лист.",
                        "Job sent (%d KB), but the printer did not confirm printing. "
                                + "Check whether the page came out.",
                        sent.get() / 1024));
                break;
            case FAILED:
                sb.append(AppText.t("Не удалось выполнить печать: ", "Printing failed: "))
                        .append(a.error == null ? AppText.t("неизвестная ошибка", "unknown error") : a.error);
                String codeOnFailure = status.lastCode();
                if (codeOnFailure != null) sb.append(AppText.t(" Код состояния: ", " Status code: "))
                        .append(PrinterCodes.codeWithMeaning(codeOnFailure));
                return sb.toString();
            case CANCELLED_BEFORE_TRANSFER:
                sb.append(AppText.t("Отменено до отправки на принтер.", "Cancelled before sending to the printer."));
                break;
            case CANCELLED_WITH_DEVICE_STATE_UNKNOWN:
                sb.append(AppText.fmt("Печать отменена после отправки %d КБ. Принтер мог напечатать часть задания — "
                                + "проверьте лоток и вышедшие листы.",
                        "Printing was cancelled after sending %d KB. The printer may have printed part of the job — "
                                + "check the tray and any pages that came out.", sent.get() / 1024));
                break;
        }
        String disp = status.lastDisplay();
        if (disp != null && !disp.isEmpty()) sb.append(AppText.t(" Принтер сообщает: ", " Printer says: "))
                .append(PrinterCodes.displayWithMeaning(disp));
        String code = status.lastCode();
        if (code != null) sb.append(AppText.t(" Код состояния: ", " Status code: "))
                .append(PrinterCodes.codeWithMeaning(code));
        return sb.toString();
    }

    private IOException explain(Throwable t) {
        if (t instanceof IOException) return (IOException) t;
        return new IOException(t.getMessage() != null ? t.getMessage() : t.toString(), t);
    }

    private String describe(Throwable t) {
        Throwable c = pumpError != null ? pumpError : t;
        String m = c.getMessage() != null ? c.getMessage() : c.toString();
        if (c == t) m += errText();
        return m;
    }

    private String errText() {
        synchronized (stderr) {
            String s = stderr.toString().trim();
            return s.isEmpty() ? "" : " (" + s + ")";
        }
    }
}
