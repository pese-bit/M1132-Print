package org.m1132print;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Regression tests for the USB/document release contract of the real PrintJob:
 * USB is closed and the page is ended only after every helper thread (pump, status reader,
 * stderr drainer) has terminated; a failed first pass leaves the connection and page open
 * for a later pass; retries are bounded.
 */
public final class PrintJobReleaseTest {
    // Shared with the UsbPrinter/Foo2xqx fakes.
    static volatile CountDownLatch entered;
    static volatile CountDownLatch unblock;
    static volatile Process converter;
    static final AtomicInteger trailerWrites = new AtomicInteger();
    static volatile boolean failTrailer;

    // Shared with the fake pumps created here.
    static volatile Thread pumpThread;

    static boolean pumpIsAlive() {
        Thread t = pumpThread;
        return t != null && t.isAlive();
    }

    static void enterUsbWrite(BulkTransferWriter.Progress ignored) throws IOException {
        CountDownLatch e = entered;
        CountDownLatch u = unblock;
        if (e == null || u == null) throw new AssertionError("USB write not configured");
        e.countDown();
        try {
            if (!u.await(8, TimeUnit.SECONDS)) throw new AssertionError("pump latch timed out");
        } catch (InterruptedException x) {
            Thread.currentThread().interrupt();
            throw new IOException("pump interrupted", x);
        }
    }

    /** A converter double: fixed exit code, stdout data, empty stderr. */
    static class FakeProcess extends Process {
        private final byte[] out;
        private final int exit;
        private final CountDownLatch done = new CountDownLatch(1);
        private final ByteArrayOutputStream sink = new ByteArrayOutputStream();

        FakeProcess(byte[] out, int exit, boolean finishImmediately) {
            this.out = out;
            this.exit = exit;
            if (finishImmediately) done.countDown();
        }

        @Override public OutputStream getOutputStream() {
            return new OutputStream() {
                @Override public void write(int b) { sink.write(b); }
                @Override public void write(byte[] b, int o, int l) { sink.write(b, o, l); }
                @Override public void close() { done.countDown(); }
            };
        }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(out); }
        @Override public InputStream getErrorStream() { return new ByteArrayInputStream(new byte[0]); }
        @Override public int waitFor() {
            try { done.await(8, TimeUnit.SECONDS); } catch (InterruptedException x) { Thread.currentThread().interrupt(); }
            return exit;
        }
        @Override public int exitValue() {
            if (done.getCount() > 0) throw new IllegalThreadStateException();
            return exit;
        }
        @Override public void destroy() { done.countDown(); }
    }

    private static Method releaseMethod() throws Exception {
        Method m = PrintJob.class.getDeclaredMethod("release", Process.class, Thread.class, Thread.class,
                Thread.class, UsbPrinter.class, boolean.class);
        m.setAccessible(true);
        return m;
    }

    private static Method ensureReleasedMethod() throws Exception {
        Method m = PrintJob.class.getDeclaredMethod("ensureReleased", Process.class, Thread.class, Thread.class,
                Thread.class, UsbPrinter.class, boolean.class);
        m.setAccessible(true);
        return m;
    }

    private static void check(boolean ok, String msg) throws AssertionError {
        if (!ok) throw new AssertionError(msg);
    }

    static void scenarioBlockedPumpRefusesClose() throws Exception {
        entered = new CountDownLatch(1);
        unblock = new CountDownLatch(1);
        UsbPrinter usb = new UsbPrinter();
        Thread pump = new Thread(() -> {
            try {
                usb.write(new byte[] { 1 }, 0, 1, 1000, null);
            } catch (Throwable ignored) { }
        }, "blocked-usb-pump");
        pumpThread = pump;
        pump.start();
        boolean pass;
        try {
            check(entered.await(2, TimeUnit.SECONDS), "pump did not enter USB write");
            PrintJob job = new PrintJob(new android.content.Context(), new android.hardware.usb.UsbManager(),
                    new android.hardware.usb.UsbDevice(), new PrintJobRequest(), null);
            pass = (Boolean) releaseMethod().invoke(job, null, pump, null, null, usb, false);
            check(!pass, "release() returned true while the pump was still alive");
            check(!usb.closed, "USB was closed while the pump was alive");
            check(!usb.closedWhilePumpAlive, "USB close observed a live pump");
        } finally {
            unblock.countDown();
            pump.join(8000);
        }
        check(!pump.isAlive(), "blocked pump did not terminate after unblock");
    }

    static void scenarioBlockedPumpCloseRetriedAfterUnblock() throws Exception {
        entered = new CountDownLatch(1);
        unblock = new CountDownLatch(1);
        UsbPrinter usb = new UsbPrinter();
        Thread pump = new Thread(() -> {
            try { usb.write(new byte[] { 1 }, 0, 1, 1000, null); } catch (Throwable ignored) { }
        }, "retry-pump");
        pumpThread = pump;
        pump.start();
        try {
            check(entered.await(2, TimeUnit.SECONDS), "pump did not enter USB write");
            PrintJob job = new PrintJob(new android.content.Context(), new android.hardware.usb.UsbManager(),
                    new android.hardware.usb.UsbDevice(), new PrintJobRequest(), null);
            check(!(Boolean) releaseMethod().invoke(job, null, pump, null, null, usb, false),
                    "release() must refuse while pump alive");
            unblock.countDown();
            pump.join(8000);
            check(!pump.isAlive(), "pump did not terminate");
            check((Boolean) releaseMethod().invoke(job, null, pump, null, null, usb, false),
                    "release() must succeed once the pump is dead");
            check(usb.closed && usb.closedCount == 1, "USB must be closed exactly once");
            check(!usb.closedWhilePumpAlive, "USB close observed a live pump");
        } finally {
            unblock.countDown();
            pumpThread = null;
        }
    }

    static void scenarioDeadPumpClosesAndEndsPageInOrder() throws Exception {
        PrintJobRequest request = new PrintJobRequest();
        PageSource source = request.source();
        UsbPrinter usb = new UsbPrinter();
        Thread pump = new Thread(() -> { }, "dead-pump");
        pumpThread = pump;
        pump.start();
        pump.join(2000);
        PrintJob job = new PrintJob(new android.content.Context(), new android.hardware.usb.UsbManager(),
                new android.hardware.usb.UsbDevice(), request, null);
        check((Boolean) releaseMethod().invoke(job, null, pump, null, null, usb, true),
                "release() must succeed when the pump is dead");
        check(usb.closed && !usb.closedWhilePumpAlive, "USB must close after pump termination");
        check(source.ended == 1, "page must be ended");
    }

    static void scenarioTrailerFailureStillClosesUsb() throws Exception {
        failTrailer = true;
        trailerWrites.set(0);
        try {
            UsbPrinter usb = new UsbPrinter();
            Thread pump = new Thread(() -> { }, "dead-pump");
            pumpThread = pump;
            pump.start();
            pump.join(2000);
            PrintJob job = new PrintJob(new android.content.Context(), new android.hardware.usb.UsbManager(),
                    new android.hardware.usb.UsbDevice(), new PrintJobRequest(), null);
            java.lang.reflect.Field sent = PrintJob.class.getDeclaredField("sent");
            sent.setAccessible(true);
            ((java.util.concurrent.atomic.AtomicLong) sent.get(job)).set(10);
            check((Boolean) releaseMethod().invoke(job, null, pump, null, null, usb, false),
                    "release() must succeed despite trailer failure");
            check(trailerWrites.get() == 1, "trailer must be attempted once");
            check(usb.closed && !usb.closedWhilePumpAlive, "USB must close after trailer failure");
        } finally {
            failTrailer = false;
            trailerWrites.set(0);
        }
    }

    static void scenarioTrailerAttemptedOnceAcrossPasses() throws Exception {
        failTrailer = true;
        trailerWrites.set(0);
        try {
            UsbPrinter usb = new UsbPrinter();
            Thread pump = new Thread(() -> { }, "dead-pump");
            pumpThread = pump;
            pump.start();
            pump.join(2000);
            PrintJob job = new PrintJob(new android.content.Context(), new android.hardware.usb.UsbManager(),
                    new android.hardware.usb.UsbDevice(), new PrintJobRequest(), null);
            java.lang.reflect.Field sent = PrintJob.class.getDeclaredField("sent");
            sent.setAccessible(true);
            ((java.util.concurrent.atomic.AtomicLong) sent.get(job)).set(10);
            CountDownLatch stop = new CountDownLatch(1);
            Thread reader = new Thread(() -> {
                try { stop.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }, "blocked-reader");
            reader.start();
            try {
                check(!(Boolean) releaseMethod().invoke(job, null, pump, reader, null, usb, false),
                        "reader is still using USB");
                check(!usb.closed, "USB closed while reader alive");
            } finally {
                stop.countDown();
                reader.join(2000);
            }
            check((Boolean) releaseMethod().invoke(job, null, pump, reader, null, usb, false),
                    "release after reader exit");
            check(usb.closedCount == 1, "USB must close exactly once after reader exit");
            check(trailerWrites.get() == 1, "trailer must not be repeated on later passes");
        } finally {
            failTrailer = false;
            trailerWrites.set(0);
        }
    }

    static void scenarioEnsureReleasedWaitsForPump() throws Exception {
        entered = new CountDownLatch(1);
        unblock = new CountDownLatch(1);
        UsbPrinter usb = new UsbPrinter();
        final Thread pump = new Thread(() -> {
            try { usb.write(new byte[] { 1 }, 0, 1, 1000, null); } catch (Throwable ignored) { }
        }, "ensure-pump");
        pumpThread = pump;
        pump.start();
        try {
            check(entered.await(2, TimeUnit.SECONDS), "pump did not enter USB write");
            PrintJob job = new PrintJob(new android.content.Context(), new android.hardware.usb.UsbManager(),
                    new android.hardware.usb.UsbDevice(), new PrintJobRequest(), null);
            AtomicReference<Throwable> fail = new AtomicReference<>();
            Thread releaser = new Thread(() -> {
                try {
                    ensureReleasedMethod().invoke(job, null, pump, null, null, usb, false);
                } catch (Throwable t) { fail.set(t); }
            }, "releaser");
            releaser.start();
            // Give ensureReleased a chance to enter its wait; it must not close USB yet.
            Thread.sleep(300);
            check(releaser.isAlive(), "ensureReleased returned while the pump was blocked");
            check(!usb.closed, "USB closed while pump blocked");
            unblock.countDown();
            releaser.join(8000);
            pump.join(8000);
            check(fail.get() == null, "releaser failed: " + fail.get());
            check(!releaser.isAlive(), "ensureReleased did not finish");
            check(usb.closed && usb.closedCount == 1, "USB must be closed exactly once after pump exit");
            check(!usb.closedWhilePumpAlive, "USB close observed a live pump");
        } finally {
            unblock.countDown();
            pumpThread = null;
        }
    }

    private static void cleanupFailure() throws Exception {
        CountDownLatch destroying = new CountDownLatch(1);
        CountDownLatch gate = new CountDownLatch(1);
        Process broken = new FakeProcess(new byte[0], 0, true) {
            @Override public void destroy() {
                destroying.countDown();
                throw new AssertionError("injected converter failure");
            }
        };
        UsbPrinter usb = new UsbPrinter();
        PrintJobRequest request = new PrintJobRequest();
        PrintJob job = new PrintJob(new android.content.Context(), new android.hardware.usb.UsbManager(),
                new android.hardware.usb.UsbDevice(), request, null);
        Runnable waitForGate = () -> {
            try { gate.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        };
        Thread pump = new Thread(waitForGate), reader = new Thread(waitForGate);
        pumpThread = pump;
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread cleanup = new Thread(() -> {
            try {
                ensureReleasedMethod().invoke(job, broken, pump, reader, null, usb, false);
            } catch (Throwable t) { failure.set(t.getCause()); }
        });
        pump.start();
        reader.start();
        cleanup.start();
        try {
            check(destroying.await(2, TimeUnit.SECONDS), "destroy not reached");
            cleanup.join(250);
            check(cleanup.isAlive() && !usb.closed, "cleanup escaped while USB workers were alive");
        } finally {
            gate.countDown();
            cleanup.join(3000);
        }
        check(!cleanup.isAlive() && failure.get() instanceof AssertionError, "cleanup error lost");
        check(usb.closedCount == 1 && !usb.closedWhilePumpAlive, "unsafe USB cleanup");
        check(request.source.ended == 1, "page not ended");
    }

    private static void closeFailure() throws Exception {
        UsbPrinter usb = new UsbPrinter() {
            @Override void close() {
                super.close();
                throw new IllegalStateException("injected close failure");
            }
        };
        PrintJobRequest request = new PrintJobRequest();
        PrintJob job = new PrintJob(new android.content.Context(), new android.hardware.usb.UsbManager(),
                new android.hardware.usb.UsbDevice(), request, null);
        try {
            ensureReleasedMethod().invoke(job, null, null, null, null, usb, true);
            throw new AssertionError("close failure lost");
        } catch (java.lang.reflect.InvocationTargetException failure) {
            check(failure.getCause() instanceof IllegalStateException, "unexpected failure");
        }
        check(usb.closedCount == 1 && request.source.ended == 1, "close retried or page not ended");
    }

    private static void cancellation(boolean before) throws Exception {
        entered = new CountDownLatch(1);
        unblock = new CountDownLatch(before ? 0 : 1);
        converter = new FakeProcess(new byte[BulkTransferWriter.CHUNK * 2], 0, true);
        AtomicReference<PrintProgress> terminal = new AtomicReference<>();
        PrintJob job = new PrintJob(new android.content.Context(), new android.hardware.usb.UsbManager(),
                new android.hardware.usb.UsbDevice(), new PrintJobRequest(), new PrintJob.Listener() {
                    public void onProgress(PrintProgress p) {
                        if (p.outcome != null) check(terminal.compareAndSet(null, p), "duplicate terminal");
                    }
                    public void onPjlStatus(String d, String c, boolean end, long at) {}
                });
        if (before) job.cancel();
        Thread worker = new Thread(job);
        worker.start();
        try {
            if (!before) {
                check(entered.await(2, TimeUnit.SECONDS), "no bulk transfer");
                job.cancel();
            }
        } finally {
            unblock.countDown();
            worker.join(5000);
        }
        check(!worker.isAlive() && terminal.get() != null, "missing terminal");
        check(UsbPrinter.transfers == (before ? 0 : 1), "data written after cancellation");
        check(terminal.get().bytes == (before ? 0 : BulkTransferWriter.CHUNK), "wrong accepted bytes");
        check(terminal.get().outcome == (before ? JobOutcome.CANCELLED_BEFORE_TRANSFER
                : JobOutcome.CANCELLED_WITH_DEVICE_STATE_UNKNOWN), "wrong outcome " + terminal.get().outcome);
    }

    private static void paperStatus(int status, boolean blocked) {
        UsbPrinter.status = status;
        converter = new FakeProcess(new byte[64], 0, true);
        entered = new CountDownLatch(1);
        unblock = new CountDownLatch(0);
        AtomicReference<PrintProgress> terminal = new AtomicReference<>();
        PrintJob job = new PrintJob(new android.content.Context(), new android.hardware.usb.UsbManager(),
                new android.hardware.usb.UsbDevice(), new PrintJobRequest(), new PrintJob.Listener() {
                    public void onProgress(PrintProgress p) {
                        if (p.outcome != null) check(terminal.compareAndSet(null, p), "duplicate terminal");
                    }
                    public void onPjlStatus(String d, String c, boolean end, long at) {}
                });
        job.run();
        PrintProgress p = terminal.get();
        check(p != null && UsbPrinter.active.closedCount == 1, "missing terminal or USB close");
        check(trailerWrites.get() == 0, "unexpected trailer");
        if (blocked) {
            check(Foo2xqx.starts == 0 && UsbPrinter.transfers == 0, "started despite empty tray");
            check(p.outcome == JobOutcome.FAILED && p.bytes == 0 && p.message.contains("нет бумаги"),
                    "missing paper error");
        } else {
            check(p.outcome == JobOutcome.TRANSFERRED_STATUS_UNKNOWN && p.bytes == 64,
                    "unexpected transfer result: " + p.message);
        }
    }

    private static void cancelAfterConfirmedEnd() {
        UsbPrinter.status = 0x18;
        UsbPrinter.withIn = true;
        PjlStatus.ended = true;
        PjlStatus.rejected = false;
        converter = new FakeProcess(new byte[64], 0, true);
        entered = new CountDownLatch(1);
        unblock = new CountDownLatch(0);
        AtomicReference<PrintProgress> terminal = new AtomicReference<>();
        PrintJob job = new PrintJob(new android.content.Context(), new android.hardware.usb.UsbManager(),
                new android.hardware.usb.UsbDevice(), new PrintJobRequest(), new PrintJob.Listener() {
                    public void onProgress(PrintProgress p) {
                        if (p.outcome != null) terminal.set(p);
                    }
                    public void onPjlStatus(String d, String c, boolean end, long at) {}
                });
        UsbPrinter.onClose = job::cancel;
        try {
            job.run();
        } finally {
            UsbPrinter.onClose = null;
            UsbPrinter.withIn = false;
            PjlStatus.ended = false;
        }
        check(terminal.get() != null && terminal.get().outcome == JobOutcome.DEVICE_REPORTED_JOB_END,
                "late cancel erased confirmed JOB END: "
                        + (terminal.get() == null ? "missing" : terminal.get().outcome));
    }

    private static void copies(int selected, int count, boolean fail) {
        PrintJobRequest request = new PrintJobRequest();
        request.settings.selected = selected;
        request.settings.count = count;
        converter = new FakeProcess(new byte[64], fail ? 1 : 0, true);
        entered = new CountDownLatch(1);
        unblock = new CountDownLatch(0);
        AtomicReference<PrintProgress> terminal = new AtomicReference<>();
        AtomicReference<PrintProgress> waiting = new AtomicReference<>();
        PrintJob job = new PrintJob(new android.content.Context(), new android.hardware.usb.UsbManager(),
                new android.hardware.usb.UsbDevice(), request, new PrintJob.Listener() {
                    public void onProgress(PrintProgress p) {
                        if (p.outcome != null) terminal.set(p);
                        else if (p.message.startsWith("Задание отправлено")) waiting.set(p);
                    }
                    public void onPjlStatus(String d, String c, boolean end, long at) {}
                });
        job.run();
        PrintProgress result = terminal.get();
        check(Foo2xqx.copies == (selected == 1 ? count : 1), "wrong encoder copies");
        check(result.total == selected * count, "wrong planned sheets");
        if (fail) {
            check(result.outcome == JobOutcome.FAILED && result.done < result.total
                    && waiting.get() == null, "failed encoder credited all copies");
        } else {
            check(result.outcome == JobOutcome.TRANSFERRED_STATUS_UNKNOWN, "false confirmation");
            check(waiting.get().done == result.total && result.done == result.total,
                    "wrong progress: " + result.done + "/" + result.total);
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 1) {
            switch (args[0]) {
                case "single-copies": copies(1, 2, false); return;
                case "max-copies": copies(1, 99, false); return;
                case "collated": copies(2, 2, false); return;
                case "copies-failed": copies(1, 2, true); return;
                case "paper-empty": paperStatus(0x28, true); return;
                case "paper-selected-empty": paperStatus(0x38, true); return;
                case "paper-clear": paperStatus(0x18, false); return;
                case "paper-unknown": paperStatus(-1, false); return;
                case "cleanup-failure": cleanupFailure(); return;
                case "close-failure": closeFailure(); return;
                case "cancel-before": cancellation(true); return;
                case "cancel-chunk": cancellation(false); return;
                case "cancel-after-end": cancelAfterConfirmedEnd(); return;
                case "blocked-pump": scenarioBlockedPumpRefusesClose(); return;
                case "blocked-close": scenarioBlockedPumpCloseRetriedAfterUnblock(); return;
                case "dead-pump": scenarioDeadPumpClosesAndEndsPageInOrder(); return;
                case "trailer-failure": scenarioTrailerFailureStillClosesUsb(); return;
                case "trailer-once": scenarioTrailerAttemptedOnceAcrossPasses(); return;
                case "ensure-released": scenarioEnsureReleasedWaitsForPump(); return;
                default: throw new AssertionError("unknown scenario: " + args[0]);
            }
        }
        scenarioBlockedPumpRefusesClose();
        System.out.println("PASS blocked pump prevents USB close");
        scenarioBlockedPumpCloseRetriedAfterUnblock();
        System.out.println("PASS close succeeds after pump unblocks");
        scenarioDeadPumpClosesAndEndsPageInOrder();
        System.out.println("PASS dead pump closes USB and ends page");
        scenarioTrailerFailureStillClosesUsb();
        System.out.println("PASS trailer failure does not leak USB");
        scenarioTrailerAttemptedOnceAcrossPasses();
        System.out.println("PASS trailer attempted at most once");
        scenarioEnsureReleasedWaitsForPump();
        System.out.println("PASS ensureReleased waits for the pump before closing USB");
        System.out.println("PrintJob release regression tests passed.");
    }
}
