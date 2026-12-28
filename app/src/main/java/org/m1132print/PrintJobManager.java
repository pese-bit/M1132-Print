package org.m1132print;

import android.content.Context;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Process-wide owner of the print job lifecycle.
 *
 * The activity only starts, observes and cancels; it never owns the job. That is what lets a job survive
 * activity recreation, screen rotation and (together with {@link PrintJobService}) the app going to the
 * background. Exactly one job can run at a time: one USB device, one transport, one active job.
 *
 * Every accepted start creates a {@link JobSession}. All callbacks, the foreground-service handshake and
 * the terminal cleanup are bound to that session, so a late event from an old job can never clear or stop
 * the job that replaced it. The session also owns the USB/document reservation from the moment it is
 * accepted until its cleanup has finished, before listeners see the terminal snapshot.
 */
final class PrintJobManager {
    private static final String TAG = "M1132Print";
    /** Upper bound for the service to report that {@code startForeground()} succeeded. */
    static final long SERVICE_START_TIMEOUT_MS = 10_000;

    interface Listener {
        /** Called on the main thread for every snapshot, including the terminal one. */
        void onProgress(PrintProgress progress);
    }

    /** One accepted start attempt. Guarded by the manager monitor unless noted. */
    private static final class JobSession {
        final long id;
        final PrintJobRequest request;
        final long startedAtMillis;
        final UsbDevice device;
        PrintJob engine;
        boolean serviceRequested;
        boolean serviceConfirmed;
        boolean cancelled;
        boolean terminalStarted;
        Runnable serviceTimeout;

        JobSession(long id, PrintJobRequest request, long startedAtMillis, UsbDevice device) {
            this.id = id;
            this.request = request;
            this.startedAtMillis = startedAtMillis;
            this.device = device;
        }
    }

    private final Context context;
    private final PrinterManager printers;
    private final DocumentHolder documents;
    private final JobHistory history;
    private final PrinterStatusStore statuses;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    private JobSession session;
    // A notification action can outlive its process. Never restart the sequence at one.
    private long nextSessionId = java.util.UUID.randomUUID().getLeastSignificantBits() & Long.MAX_VALUE;
    private boolean externalAccess;
    private PrintProgress current = PrintProgress.created();

    PrintJobManager(Context appContext, PrinterManager printers, DocumentHolder documents, JobHistory history,
            PrinterStatusStore statuses) {
        this.context = appContext;
        this.printers = printers;
        this.documents = documents;
        this.history = history;
        this.statuses = statuses;
        printers.addListener(new PrinterManager.Listener() {
            @Override
            public void onPrinterChanged() {
                JobSession active;
                synchronized (PrintJobManager.this) {
                    active = session;
                }
                if (active != null && (!printers.ready() || !active.device.equals(printers.device()))) {
                    // Cable pulled or permission revoked: stop sending instead of writing into a dead device.
                    Log.i(TAG, "принтер отключён во время задания, отмена");
                    cancel(active.id);
                }
            }
        });
    }

    synchronized boolean isBusy() {
        return session != null;
    }

    synchronized boolean owns(long id) {
        return session != null && session.id == id && !session.terminalStarted;
    }

    /**
     * Reserves exclusive read-only access to the USB device for diagnostics.
     *
     * Opening and claiming the printer interface is only safe while no job owns the connection. A plain
     * {@code isBusy()} check in the caller would leave a race: the job could start between the check and
     * {@code claimInterface(force = true)}, which steals the interface from the running transfer. Every
     * other USB user must go through this reservation.
     *
     * @return false when a job is running or another diagnostic read already holds the device
     */
    synchronized boolean beginExternalAccess() {
        if (session != null || externalAccess) return false;
        externalAccess = true;
        return true;
    }

    /** Releases the reservation taken by {@link #beginExternalAccess()}; safe to call twice. */
    synchronized void endExternalAccess() {
        externalAccess = false;
    }

    synchronized PrintProgress current() {
        return current;
    }

    void addListener(Listener l) {
        if (l == null) return;
        listeners.add(l);
        l.onProgress(current());
    }

    void removeListener(Listener l) {
        listeners.remove(l);
    }

    /**
     * Reserves the single job slot, starts the foreground service and returns. The engine thread is not
     * started until the service confirms that {@code startForeground()} succeeded, or fails/rolls back on
     * refusal, timeout or cancellation.
     *
     * @throws IllegalStateException when a job is already running, diagnostics holds the USB device, the
     *                               printer is not ready, or the foreground service could not be requested
     */
    void start(PrintJobRequest r) {
        if (r == null || r.format() != DetectedFormat.TEST)
            throw new IllegalArgumentException(AppText.t("Для документа требуется версия предпросмотра",
                    "A preview version is required for a document"));
        start(r, -1L);
    }

    void start(PrintJobRequest r, long previewRevision) {
        if (r == null) throw new IllegalArgumentException(AppText.t("Задание не задано", "No job specified"));
        final long id;
        final JobSession s;
        synchronized (this) {
            if (session != null) throw new IllegalStateException(AppText.t("Печать уже идёт", "Printing is already in progress"));
            if (externalAccess) throw new IllegalStateException(AppText.t("Идёт чтение диагностики USB, повторите через секунду",
                    "USB diagnostics is reading the device, try again in a second"));
            if (!printers.ready()) throw new IllegalStateException(AppText.t("Принтер не готов", "The printer is not ready"));
            UsbDevice device = printers.device();
            if (device == null) throw new IllegalStateException(AppText.t("Принтер отключён", "The printer is disconnected"));
            id = ++nextSessionId;
            s = new JobSession(id, r, System.currentTimeMillis(), device);
            if (r.format() == DetectedFormat.TEST) {
                documents.setBusy(true);
            } else if (!documents.reserve(r.source(), previewRevision)) {
                throw new IllegalStateException(AppText.t("Документ изменился. Проверьте предпросмотр перед печатью.",
                        "The document changed. Check the preview before printing."));
            }
            session = s;
        }
        Log.i(TAG, "задание " + r.id() + ": " + r.totalPages() + " стр.");
        publish(s, new PrintProgress(PrintJobState.VALIDATING, 0, r.totalPages(), 0,
                AppText.t("Готовим задание…", "Preparing the job…"),
                null));
        synchronized (this) {
            if (session != s || s.terminalStarted || s.cancelled) return;
            s.serviceRequested = true;
        }
        try {
            PrintJobService.start(context, id);
        } catch (RuntimeException e) {
            Log.w(TAG, "не удалось запустить foreground service", e);
            finishSession(s, failureTerminal(s, AppText.t("Не удалось запустить печать в фоне.",
                    "Could not start printing in the background.")), true);
            throw new IllegalStateException(AppText.t("Не удалось запустить печать в фоне",
                    "Could not start printing in the background"), e);
        }
        final Runnable timeout = () -> onServiceTimeout(s);
        boolean schedule = false;
        synchronized (this) {
            if (session == s && !s.serviceConfirmed && !s.terminalStarted && !s.cancelled) {
                s.serviceTimeout = timeout;
                schedule = true;
            }
        }
        if (schedule && !main.postDelayed(timeout, SERVICE_START_TIMEOUT_MS)) onServiceTimeout(s);
    }

    /**
     * Called by {@link PrintJobService} only after {@code startForeground()} succeeded for the session.
     *
     * @return false when the session is unknown, already finished or belongs to another job
     */
    boolean serviceReady(long sessionId) {
        final JobSession s;
        final Runnable timeout;
        final boolean cancelled;
        synchronized (this) {
            s = session;
            if (s == null || s.id != sessionId || s.terminalStarted) return false;
            if (s.serviceConfirmed) return true;
            s.serviceConfirmed = true;
            cancelled = s.cancelled;
            timeout = s.serviceTimeout;
            s.serviceTimeout = null;
        }
        if (timeout != null) main.removeCallbacks(timeout);
        if (cancelled) {
            finishSession(s, cancellationTerminal(s), true);
        } else {
            startEngine(s);
        }
        return true;
    }

    /** Called by {@link PrintJobService} when {@code startForeground()} failed for the session. */
    void serviceFailed(long sessionId) {
        final JobSession s;
        final Runnable timeout;
        synchronized (this) {
            s = session;
            if (s == null || s.id != sessionId || s.terminalStarted || s.serviceConfirmed) return;
            timeout = s.serviceTimeout;
            s.serviceTimeout = null;
        }
        if (timeout != null) main.removeCallbacks(timeout);
        finishSession(s, failureTerminal(s, AppText.t("Не удалось оставить печать работать в фоне.",
                "Could not keep printing in the background.")), true);
    }

    private void onServiceTimeout(JobSession s) {
        synchronized (this) {
            if (session != s || s.terminalStarted || s.serviceConfirmed) return;
            s.serviceTimeout = null;
        }
        finishSession(s, failureTerminal(s, AppText.t("Фоновая печать не запустилась.",
                "Background printing did not start.")), true);
    }

    private UsbManager usbManager() {
        return (UsbManager) context.getSystemService(Context.USB_SERVICE);
    }

    private void startEngine(final JobSession s) {
        final PrintJob engine;
        final Thread thread;
        try {
            if (!printers.ready() || !s.device.equals(printers.device())) {
                finishSession(s, cancellationTerminal(s), true);
                return;
            }
            engine = new PrintJob(context, usbManager(), s.device, s.request, engineListener(s));
            thread = new Thread(() -> runRecorded(s, engine), "print-job");
        } catch (RuntimeException | Error e) {
            Log.w(TAG, "не удалось подготовить задание", e);
            finishSession(s, failureTerminal(s, AppText.t("Не удалось подготовить задание: ",
                    "Could not prepare the job: ") + describe(e)), true);
            return;
        }
        boolean started = false;
        Throwable startError = null;
        boolean cancelNow = false;
        boolean abandoned = false;
        synchronized (this) {
            if (session != s || s.terminalStarted) {
                abandoned = true;
            } else if (s.cancelled) {
                cancelNow = true;
            } else {
                s.engine = engine;
                try {
                    thread.start();
                    started = true;
                } catch (RuntimeException | Error e) {
                    s.engine = null;
                    startError = e;
                }
            }
        }
        if (abandoned) return;
        if (cancelNow) {
            finishSession(s, cancellationTerminal(s), true);
        } else if (!started) {
            Log.w(TAG, "не удалось запустить поток задания", startError);
            finishSession(s, failureTerminal(s, AppText.t("Не удалось запустить печать.",
                    "Could not start printing.")), true);
        }
    }

    private void runRecorded(JobSession s, PrintJob engine) {
        boolean recorded = false;
        try {
            PrintJobRequest r = s.request;
            recorded = history.begin(new JobRecord(s.startedAtMillis, 0, r.totalPages(),
                    r.settings().copies(), r.format().name(), r.profile().displayName,
                    JobOutcome.INTERRUPTED_UNKNOWN, 0));
        } catch (RuntimeException e) {
            Log.w(TAG, "Не удалось сохранить начало задания", e);
        }
        if (!recorded) {
            main.post(() -> finishSession(s, failureTerminal(s,
                    AppText.t("Не удалось сохранить запись о задании. Проверьте свободное место. "
                            + "Данные не отправлены.",
                            "Could not save the job record. Check free space. "
                            + "No data was sent.")), false));
            return;
        }
        // Cancellation while syncing the marker already reached this engine.
        engine.run();
    }

    void cancel() {
        final long id;
        synchronized (this) {
            if (session == null) return;
            id = session.id;
        }
        cancel(id);
    }

    void cancel(long id) {
        final JobSession s;
        final PrintJob engine;
        synchronized (this) {
            s = session;
            if (s == null || s.id != id || s.terminalStarted) return;
            s.cancelled = true;
            engine = s.engine;
        }
        if (engine != null) {
            engine.cancel();
            return;
        }
        finishSession(s, cancellationTerminal(s), true);
    }

    private PrintJob.Listener engineListener(final JobSession s) {
        return new PrintJob.Listener() {
            @Override
            public void onProgress(PrintProgress progress) {
                publish(s, progress);
            }

            @Override
            public void onPjlStatus(String display, String code, boolean jobEnded, long atMillis) {
                synchronized (PrintJobManager.this) {
                    if (session != s || s.terminalStarted) return;
                }
                // A silent job (no PJL data) must not erase the last useful status from an earlier job.
                if (atMillis > 0) statuses.set(new PrinterStatus(display, code, atMillis, jobEnded));
            }
        };
    }

    private void publish(final JobSession s, final PrintProgress progress) {
        if (progress.isTerminal()) {
            finishSession(s, progress, false);
            return;
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            acceptActive(s, progress);
        } else {
            main.post(new Runnable() {
                @Override
                public void run() {
                    acceptActive(s, progress);
                }
            });
        }
    }

    private void acceptActive(JobSession s, PrintProgress progress) {
        final boolean active;
        synchronized (this) {
            active = session == s && !s.terminalStarted;
            if (active) current = progress;
        }
        if (!active) return;
        notifyListeners(progress);
    }

    private void notifyListeners(PrintProgress progress) {
        for (Listener l : listeners) {
            // An earlier observer may already have started another job or cancelled this one.
            if (current() != progress) return;
            try {
                l.onProgress(progress);
            } catch (RuntimeException e) {
                Log.w(TAG, "Ошибка обновления состояния печати", e);
            }
        }
    }

    /**
     * Ends the session exactly once. Terminal cleanup (document lease, service stop, history capture) is
     * bound to {@code s} and completes before any listener sees the terminal snapshot, so a reentrant or
     * later start can never be torn down by the old job's completion.
     */
    private boolean finishSession(final JobSession s, final PrintProgress terminal, boolean startupOnly) {
        if (s == null || terminal == null || !terminal.isTerminal()) {
            throw new IllegalArgumentException(AppText.t("Некорректное завершение задания",
                    "Invalid job completion"));
        }
        final Runnable timeout;
        synchronized (this) {
            if (session != s || s.terminalStarted) return false;
            // A late service failure/timeout must never release a running engine.
            if (startupOnly && s.engine != null) return false;
            s.terminalStarted = true;
            timeout = s.serviceTimeout;
            s.serviceTimeout = null;
        }
        if (timeout != null) main.removeCallbacks(timeout);
        // Before startForeground is confirmed, stopService would make Android tear down a service
        // that still owes startForeground and crash the process. The service stops itself instead.
        if (s.serviceRequested && s.serviceConfirmed) {
            try {
                PrintJobService.stop(context);
            } catch (RuntimeException e) {
                Log.w(TAG, "не удалось остановить foreground service", e);
            }
        }
        try {
            recordHistory(s, terminal);
        } catch (RuntimeException e) {
            Log.w(TAG, "история задания не записана", e);
        }
        synchronized (this) {
            if (session == s) {
                session = null;
                documents.setBusy(false);
            }
            current = terminal;
        }
        notifyListeners(terminal);
        return true;
    }

    private PrintProgress failureTerminal(JobSession s, String message) {
        return new PrintProgress(PrintJobState.DONE, 0, s.request.totalPages(), 0, message,
                JobOutcome.FAILED);
    }

    private PrintProgress cancellationTerminal(JobSession s) {
        return new PrintProgress(PrintJobState.DONE, 0, s.request.totalPages(), 0,
                AppText.t("Отменено до отправки на принтер.", "Cancelled before sending to the printer."),
                JobOutcome.CANCELLED_BEFORE_TRANSFER);
    }

    private static String describe(Throwable t) {
        return t.getMessage() != null ? t.getMessage() : t.toString();
    }

    /**
     * Stores a metadata-only record of the finished job: no document name, path or content. The file write
     * happens off the main thread; a failure there never affects the outcome the user already saw.
     */
    private void recordHistory(final JobSession s, PrintProgress terminal) {
        if (s.request == null || s.startedAtMillis <= 0 || terminal.outcome() == null) return;
        final JobRecord record = new JobRecord(s.startedAtMillis,
                Math.max(0, System.currentTimeMillis() - s.startedAtMillis), terminal.pagesDone(),
                s.request.settings().copies(), s.request.format().name(),
                s.request.profile().displayName, terminal.outcome(), terminal.bytesSent());
        history.finish(record);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (!history.flush()) Log.w(TAG, "Итог задания не сохранён на диске", null);
                } catch (RuntimeException e) {
                    Log.w(TAG, "история задания не записана", e);
                }
            }
        }, "job-history").start();
    }
}
