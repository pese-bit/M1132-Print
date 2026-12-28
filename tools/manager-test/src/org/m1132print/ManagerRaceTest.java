package org.m1132print;

import android.content.Context;
import android.os.Handler;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public final class ManagerRaceTest {
    private static final long TEST_TIMEOUT_SECONDS = 4;

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void join(Thread thread) throws InterruptedException {
        thread.join(TimeUnit.SECONDS.toMillis(TEST_TIMEOUT_SECONDS));
        check(!thread.isAlive(), "timeout waiting for " + thread.getName());
    }

    private static PrintJobManager newManager(DocumentHolder documents,
            CopyOnWriteArrayList<PrintProgress> seen) {
        PrintJobManager manager = new PrintJobManager(new Context(), new PrinterManager(),
                documents, new JobHistory(), new PrinterStatusStore());
        PrintJobService.manager = manager;
        if (seen != null) manager.addListener(p -> seen.add(p));
        return manager;
    }

    private static Throwable joinForCleanup(Thread thread) {
        try {
            join(thread);
            return null;
        } catch (Throwable t) {
            return t;
        }
    }

    private static void cleanup(Thread first, Thread second) {
        PrintJob.ALLOW_CONSTRUCTION.countDown();
        PrintJob.ALLOW_FIRST_RUN.countDown();
        PrintJob.ALLOW_RUN.countDown();
        Throwable error = joinForCleanup(first);
        if (second != null) {
            Throwable secondError = joinForCleanup(second);
            if (error == null) error = secondError;
        }
        for (Thread engine : Thread.getAllStackTraces().keySet()) {
            if (!engine.getName().equals("print-job")) continue;
            Throwable engineError = joinForCleanup(engine);
            if (error == null) error = engineError;
        }
        if (error != null) throw new AssertionError("cleanup failed", error);
        check(PrintJob.ENGINE_ERRORS.isEmpty(), "fake engine errors: " + PrintJob.ENGINE_ERRORS);
    }

    private static Thread start(PrintJobManager manager, String id, AtomicReference<Throwable> error) {
        Thread thread = new Thread(() -> {
            try { manager.start(new PrintJobRequest(id)); }
            catch (Throwable t) { error.set(t); }
        }, "start-" + id);
        thread.start();
        return thread;
    }

    private static PrintProgress lastTerminal(CopyOnWriteArrayList<PrintProgress> seen) {
        PrintProgress last = null;
        for (PrintProgress p : seen) if (p.isTerminal()) last = p;
        return last;
    }

    /** Diagnostics must be refused while a started job reserves its session before the constructor runs. */
    private static void diagnostics() throws Exception {
        DocumentHolder documents = new DocumentHolder();
        PrintJobManager manager = newManager(documents, null);
        AtomicReference<Throwable> firstError = new AtomicReference<>();
        AtomicReference<Throwable> secondError = new AtomicReference<>();
        Thread first = start(manager, "first", firstError);
        Thread second = null;
        try {
            check(PrintJob.CONSTRUCTED.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "first constructor not entered");
            check(!manager.beginExternalAccess(), "diagnostics was granted while job start was in progress");
            check(manager.isBusy() && documents.busy, "job session was not reserved before construction");
            second = start(manager, "second", secondError);
            join(second);
            check(secondError.get() instanceof IllegalStateException,
                    "second start was not rejected: " + secondError.get());
            PrintJob.ALLOW_CONSTRUCTION.countDown();
            join(first);
            check(firstError.get() == null, "first start failed: " + firstError.get());
            check(PrintJob.CONSTRUCTOR_COUNT.get() == 1, "second engine was constructed");
            check(PrintJob.FIRST_RUN_STARTED.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "first engine did not start after service confirmation");
            check(PrintJobService.starts == 1, "service started more than once");
            PrintJob.LISTENERS.get("first").onProgress(new PrintProgress(true));
            check(!manager.isBusy() && !documents.busy, "terminal did not release ownership");
            check(manager.beginExternalAccess(), "diagnostics not granted after terminal cleanup");
            manager.endExternalAccess();
        } finally {
            cleanup(first, second);
        }
        System.out.println("PASS diagnostics reservation is exclusive around start");
    }

    /** Only one of two concurrent starts may be accepted, even while the first is paused in construction. */
    private static void twoStarts() throws Exception {
        DocumentHolder documents = new DocumentHolder();
        PrintJobManager manager = newManager(documents, null);
        AtomicReference<Throwable> firstError = new AtomicReference<>();
        AtomicReference<Throwable> secondError = new AtomicReference<>();
        Thread first = start(manager, "first", firstError);
        Thread second = null;
        try {
            check(PrintJob.CONSTRUCTED.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "first constructor not entered");
            second = start(manager, "second", secondError);
            join(second);
            check(secondError.get() instanceof IllegalStateException,
                    "second start was not rejected: " + secondError.get());
            check(PrintJob.CONSTRUCTOR_COUNT.get() == 1, "two engines were constructed");
            check(PrintJobService.starts == 1, "second start reached the service");
            PrintJob.ALLOW_CONSTRUCTION.countDown();
            join(first);
            check(firstError.get() == null, "first start failed: " + firstError.get());
            check(PrintJob.FIRST_RUN_STARTED.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "accepted engine did not start");
            check(PrintJobService.starts == 1, "service started more than once");
            PrintJob.LISTENERS.get("first").onProgress(new PrintProgress(true));
        } finally {
            cleanup(first, second);
        }
        System.out.println("PASS concurrent starts accept exactly one session");
    }

    /**
     * A terminal snapshot must clean up its own session before notifying listeners: a listener can start
     * the next job synchronously, and late events from the old engine must not touch it.
     */
    private static void terminalReentrant() throws Exception {
        DocumentHolder documents = new DocumentHolder();
        PrintJobManager manager = newManager(documents, null);
        PrintJob.ALLOW_CONSTRUCTION.countDown();
        PrintJob.separateFirstRun = true;
        AtomicReference<Throwable> error = new AtomicReference<>();
        CopyOnWriteArrayList<PrintProgress> terminals = new CopyOnWriteArrayList<>();
        manager.addListener(progress -> {
            if (!progress.isTerminal()) return;
            terminals.add(progress);
            if (terminals.size() == 1) {
                try { manager.start(new PrintJobRequest("second")); }
                catch (Throwable t) { error.set(t); }
            }
        });
        Thread first = null;
        try {
            first = start(manager, "first", error);
            join(first);
            check(error.get() == null, "first start failed: " + error.get());
            check(PrintJob.FIRST_RUN_STARTED.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "first engine did not start");
            PrintJob.ALLOW_FIRST_RUN.countDown();
            join(PrintJob.ENGINE_THREADS.get(0));

            PrintJob.Listener firstEngine = PrintJob.LISTENERS.get("first");
            firstEngine.onProgress(new PrintProgress(true));
            check(error.get() == null, "reentrant start failed: " + error.get());
            check(PrintJob.RUN_STARTED.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "second engine did not start");
            check(manager.isBusy() && documents.busy, "second job was not active after first terminal");
            check(PrintJobService.starts == 2, "expected two service starts, got " + PrintJobService.starts);
            check(PrintJobService.stops == 1, "first terminal cleanup did not stop its service once");

            // Late/duplicate terminal from the old engine must be ignored.
            firstEngine.onProgress(new PrintProgress(true));
            check(manager.isBusy() && documents.busy, "stale terminal released the new job");
            check(PrintJobService.stops == 1, "stale terminal stopped the service for the new job");
            check(terminals.size() == 1, "stale terminal was delivered to listeners");

            PrintJob.LISTENERS.get("second").onProgress(new PrintProgress(true));
            check(!manager.isBusy() && !documents.busy, "second terminal did not release ownership");
            check(PrintJobService.stops == 2, "second terminal did not stop its service");
            check(terminals.size() == 2, "listeners missed the second terminal snapshot");
        } finally {
            cleanup(first, null);
        }
        System.out.println("PASS terminal cleanup is bound to its session before listener notification");
    }

    /** Synchronous failure to request the foreground service rolls back and never starts the engine. */
    private static void serviceStartFailure() throws Exception {
        DocumentHolder documents = new DocumentHolder();
        CopyOnWriteArrayList<PrintProgress> seen = new CopyOnWriteArrayList<>();
        PrintJobManager manager = newManager(documents, seen);
        PrintJobService.failStart = true;
        boolean threw = false;
        try {
            manager.start(new PrintJobRequest("first"));
        } catch (IllegalStateException expected) {
            threw = true;
        }
        check(threw, "synchronous service failure was not reported");
        check(!manager.isBusy() && !documents.busy, "failed start left ownership reserved");
        check(PrintJob.CONSTRUCTOR_COUNT.get() == 0, "engine was constructed after service failure");
        check(PrintJobService.starts == 1 && PrintJobService.stops == 0,
                "stopService called without a running confirmed service: starts=" + PrintJobService.starts
                        + " stops=" + PrintJobService.stops);
        PrintProgress terminal = lastTerminal(seen);
        check(terminal != null && terminal.outcome() == JobOutcome.FAILED,
                "failure terminal snapshot was not delivered");
        check(Handler.pendingDelayed() == 0, "timeout remained scheduled after rollback");

        // Rollback must leave the manager reusable.
        PrintJobService.failStart = false;
        PrintJob.ALLOW_CONSTRUCTION.countDown();
        Thread retry = start(manager, "retry", new AtomicReference<>());
        try {
            join(retry);
            check(manager.isBusy() && documents.busy, "retry start was not accepted after rollback");
            check(PrintJob.FIRST_RUN_STARTED.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "retry engine did not start");
            PrintJob.LISTENERS.get("retry").onProgress(new PrintProgress(true));
            check(!manager.isBusy() && !documents.busy, "retry terminal did not release ownership");
        } finally {
            cleanup(retry, null);
        }
        System.out.println("PASS synchronous service failure rolls back without starting the engine");
    }

    /** Foreground-service refusal from the service callback also rolls back before any engine exists. */
    private static void serviceRejected() throws Exception {
        DocumentHolder documents = new DocumentHolder();
        CopyOnWriteArrayList<PrintProgress> seen = new CopyOnWriteArrayList<>();
        PrintJobManager manager = newManager(documents, seen);
        PrintJobService.rejectForeground = true;
        manager.start(new PrintJobRequest("first"));
        check(!manager.isBusy() && !documents.busy, "rejected service start left ownership reserved");
        check(PrintJob.CONSTRUCTOR_COUNT.get() == 0, "engine was constructed after service rejection");
        check(PrintJobService.stops == 0,
                "stopService before startForeground confirmation would crash the process");
        check(PrintJobService.autoConfirm, "unexpected stub configuration");
        check(Handler.pendingDelayed() == 0, "timeout remained scheduled after rejection");
        PrintProgress terminal = lastTerminal(seen);
        check(terminal != null && terminal.outcome() == JobOutcome.FAILED,
                "rejection terminal snapshot was not delivered");
        PrintJobService.rejectForeground = false;
        PrintJob.ALLOW_CONSTRUCTION.countDown();
        AtomicReference<Throwable> retryError = new AtomicReference<>();
        Thread retry = start(manager, "retry", retryError);
        try {
            join(retry);
            check(retryError.get() == null, "retry after rejection failed: " + retryError.get());
            check(manager.isBusy() && PrintJob.FIRST_RUN_STARTED.await(
                    TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS), "retry after rejection did not start");
            PrintJob.LISTENERS.get("retry").onProgress(new PrintProgress(true));
            check(!manager.isBusy() && !documents.busy, "retry terminal did not release ownership");
        } finally {
            cleanup(retry, null);
        }
        System.out.println("PASS foreground-service rejection rolls back without starting the engine");
    }

    /** Missing startForeground confirmation times out and rolls back; late confirmation is ignored. */
    private static void serviceTimeout() throws Exception {
        DocumentHolder documents = new DocumentHolder();
        CopyOnWriteArrayList<PrintProgress> seen = new CopyOnWriteArrayList<>();
        PrintJobManager manager = newManager(documents, seen);
        PrintJobService.autoConfirm = false;
        manager.start(new PrintJobRequest("first"));
        long sessionId = PrintJobService.lastSessionId;
        check(sessionId > 0, "session id was not passed to the service");
        check(manager.isBusy() && documents.busy, "job was not reserved while waiting for the service");
        check(PrintJob.CONSTRUCTOR_COUNT.get() == 0, "engine ran before startForeground confirmation");
        check(Handler.pendingDelayed() == 1, "service confirmation timeout was not armed");
        Handler.runDelayed();
        check(!manager.isBusy() && !documents.busy, "timeout did not roll back ownership");
        check(PrintJob.CONSTRUCTOR_COUNT.get() == 0, "engine ran after timeout");
        check(PrintJobService.stops == 0,
                "timeout stopped an unconfirmed service externally: Android would crash");
        PrintProgress terminal = lastTerminal(seen);
        check(terminal != null && terminal.outcome() == JobOutcome.FAILED,
                "timeout terminal snapshot was not delivered");
        check(!manager.serviceReady(sessionId), "late service confirmation was accepted");
        check(PrintJob.CONSTRUCTOR_COUNT.get() == 0, "late confirmation started an engine");
        check(!manager.isBusy() && !documents.busy, "late confirmation changed ownership");
        System.out.println("PASS missing startForeground confirmation times out and rolls back");
    }

    /** Cancellation while waiting for startForeground cleans up without ever starting the engine. */
    private static void cancelBeforeService() throws Exception {
        DocumentHolder documents = new DocumentHolder();
        CopyOnWriteArrayList<PrintProgress> seen = new CopyOnWriteArrayList<>();
        PrintJobManager manager = newManager(documents, seen);
        PrintJobService.autoConfirm = false;
        manager.start(new PrintJobRequest("first"));
        long sessionId = PrintJobService.lastSessionId;
        check(manager.isBusy() && documents.busy, "job was not reserved while waiting for the service");
        check(Handler.pendingDelayed() == 1, "service confirmation timeout was not armed");
        manager.cancel();
        check(!manager.isBusy() && !documents.busy, "cancellation did not release ownership");
        check(PrintJob.CONSTRUCTOR_COUNT.get() == 0, "cancelled job constructed an engine");
        check(PrintJobService.stops == 0,
                "cancellation stopped an unconfirmed service externally: Android would crash");
        check(Handler.pendingDelayed() == 0, "timeout remained after cancellation");
        PrintProgress terminal = lastTerminal(seen);
        check(terminal != null && terminal.outcome() == JobOutcome.CANCELLED_BEFORE_TRANSFER,
                "cancellation terminal snapshot was not delivered");
        check(!manager.serviceReady(sessionId), "late service confirmation was accepted after cancellation");
        check(PrintJob.CONSTRUCTOR_COUNT.get() == 0, "late confirmation started cancelled engine");

        PrintJobService.autoConfirm = true;
        PrintJob.ALLOW_CONSTRUCTION.countDown();
        Thread retry = start(manager, "retry", new AtomicReference<>());
        try {
            join(retry);
            check(manager.isBusy() && PrintJob.FIRST_RUN_STARTED.await(
                    TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS), "retry after cancellation did not start");
            PrintJob.LISTENERS.get("retry").onProgress(new PrintProgress(true));
        } finally {
            cleanup(retry, null);
        }
        System.out.println("PASS cancellation before startForeground rolls back without starting the engine");
    }

    private static void documentReservation() {
        PrintJobService.autoConfirm = false;
        DocumentHolder documents = new DocumentHolder();
        PrintJobManager manager = newManager(documents, null);
        PrintJobRequest request = new PrintJobRequest("pdf", DetectedFormat.PDF);
        documents.current = request.source();
        try {
            manager.start(request, 6);
            throw new AssertionError("outdated preview accepted");
        } catch (IllegalStateException expected) {
            check(!manager.isBusy() && !documents.busy && PrintJobService.starts == 0,
                    "rejected preview started service or leaked ownership");
        }
        manager.start(request, 7);
        check(manager.isBusy() && documents.busy, "document reservation missing");
        manager.cancel();
        check(!manager.isBusy() && !documents.busy, "document not released after cancellation");
        System.out.println("PASS stale preview rejected before service start; retry and cancellation");
    }

    private static void staleService() throws Exception {
        PrintJobService.autoConfirm = false;
        PrintJobManager old = newManager(new DocumentHolder(), null);
        old.start(new PrintJobRequest("old"));
        long stale = PrintJobService.lastSessionId;
        old.cancel();

        DocumentHolder documents = new DocumentHolder();
        PrintJobManager current = newManager(documents, null);
        current.start(new PrintJobRequest("current"));
        long id = PrintJobService.lastSessionId;
        current.cancel(stale);
        current.serviceFailed(stale);
        check(current.owns(id) && documents.busy, "old service cancelled a new process's job");
        check(!current.serviceReady(stale), "old service started the new engine");
        PrintJob.ALLOW_CONSTRUCTION.countDown();
        try {
            check(current.serviceReady(id), "current service confirmation lost");
            check(PrintJob.FIRST_RUN_STARTED.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    "engine did not start");
            current.cancel(stale);
            check(PrintJob.cancellations.get() == 0, "stale cancellation reached engine");
            current.cancel(id);
            check(PrintJob.cancellations.get() == 1, "service loss did not cancel its engine");
            check(documents.busy && !current.beginExternalAccess(), "early release after service loss");
            PrintJob.ALLOW_RUN.countDown();
            join(PrintJob.ENGINE_THREADS.get(0));
            PrintJob.LISTENERS.get("current").onProgress(new PrintProgress(true));
            check(!documents.busy && !current.isBusy(), "terminal did not release ownership");
        } finally {
            PrintJob.ALLOW_RUN.countDown();
            for (Thread engine : PrintJob.ENGINE_THREADS) join(engine);
        }
        System.out.println("PASS stale service events across manager recreation and active cancellation");
    }

    private static void historyFailure() throws Exception {
        DocumentHolder documents = new DocumentHolder();
        PrintJobManager manager = newManager(documents, null);
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        manager.addListener(p -> { if (p.isTerminal()) done.countDown(); });
        PrintJob.ALLOW_CONSTRUCTION.countDown();
        PrintJob.ALLOW_RUN.countDown();
        JobHistory.writable = false;
        manager.start(new PrintJobRequest("unwritable"));
        check(done.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS), "history failure hung");
        check(JobHistory.starts.get() == 1 && PrintJob.ENGINE_THREADS.isEmpty()
                && !manager.isBusy() && !documents.busy && manager.current().outcome() == JobOutcome.FAILED
                && manager.current().bytesSent() == 0, "history failure allowed transfer or leaked session");
        JobHistory.writable = true;
        manager.start(new PrintJobRequest("retry"));
        check(PrintJob.FIRST_RUN_STARTED.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                && JobHistory.starts.get() == 2, "retry missing marker");
        PrintJob.LISTENERS.get("retry").onProgress(new PrintProgress(true));
        check(JobHistory.records.get() == 2, "missing or duplicate terminal");
        System.out.println("PASS history failure blocks transfer, releases ownership and allows retry");
    }

    private static void cancelDuringHistory() throws Exception {
        DocumentHolder docs = new DocumentHolder();
        PrintJobManager manager = newManager(docs, null);
        PrintJob.ALLOW_CONSTRUCTION.countDown();
        PrintJob.ALLOW_RUN.countDown();
        JobHistory.onBegin = manager::cancel;
        manager.start(new PrintJobRequest("cancel-writing"));
        check(PrintJob.FIRST_RUN_STARTED.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                "engine did not observe pending cancellation");
        check(PrintJob.cancellations.get() == 1 && manager.isBusy() && docs.busy,
                "cancellation lost or printer released too soon");
        PrintJob.LISTENERS.get("cancel-writing").onProgress(new PrintProgress(PrintJobState.DONE,
                0, 1, 0, "cancel", JobOutcome.CANCELLED_BEFORE_TRANSFER));
        check(!manager.isBusy() && !docs.busy && JobHistory.records.get() == 1,
                "cancelled marker was not replaced once");
        System.out.println("PASS cancellation during history write reaches reserved engine");
    }

    public static void main(String[] args) throws Exception {
        check(args.length == 1, "specify a scenario");
        switch (args[0]) {
            case "history-failure": historyFailure(); return;
            case "history-cancel": cancelDuringHistory(); return;
            case "diagnostics": diagnostics(); return;
            case "two-starts": twoStarts(); return;
            case "stale-service": staleService(); return;
            case "document": documentReservation(); return;
            case "terminal-reentrant": terminalReentrant(); return;
            case "service-start-failure": serviceStartFailure(); return;
            case "service-rejected": serviceRejected(); return;
            case "service-timeout": serviceTimeout(); return;
            case "cancel-before-service": cancelBeforeService(); return;
            default: throw new AssertionError("unknown test: " + args[0]);
        }
    }
}
