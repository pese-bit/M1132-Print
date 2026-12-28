package org.m1132print;

import android.content.Context;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

final class PrintJob implements Runnable {
    interface Listener {
        void onProgress(PrintProgress progress);
        void onPjlStatus(String display, String code, boolean jobEnded, long atMillis);
    }
    static final CountDownLatch CONSTRUCTED = new CountDownLatch(1);
    static final CountDownLatch ALLOW_CONSTRUCTION = new CountDownLatch(1);
    static final CountDownLatch ALLOW_RUN = new CountDownLatch(1);
    static final AtomicInteger CONSTRUCTOR_COUNT = new AtomicInteger();
    static final CountDownLatch RUN_STARTED = new CountDownLatch(2);
    static final CountDownLatch FIRST_RUN_STARTED = new CountDownLatch(1);
    static final List<Thread> ENGINE_THREADS = new CopyOnWriteArrayList<>();
    static final List<Throwable> ENGINE_ERRORS = new CopyOnWriteArrayList<>();
    static final Map<String, Listener> LISTENERS = new ConcurrentHashMap<>();
    static volatile Listener firstListener;
    static volatile boolean separateFirstRun;
    static final CountDownLatch ALLOW_FIRST_RUN = new CountDownLatch(1);
    private final String id;
    private final Listener listener;

    PrintJob(Context context, UsbManager usb, UsbDevice device, PrintJobRequest request, Listener listener) {
        id = request.id();
        this.listener = listener;
        if (firstListener == null) firstListener = listener;
        LISTENERS.put(id, listener);
        if (CONSTRUCTOR_COUNT.incrementAndGet() == 1) {
            CONSTRUCTED.countDown();
            try {
                if (!ALLOW_CONSTRUCTION.await(10, java.util.concurrent.TimeUnit.SECONDS)) {
                    throw new AssertionError("constructor latch timed out");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
        }
    }

    static final AtomicInteger cancellations = new AtomicInteger();
    void cancel() { cancellations.incrementAndGet(); }

    @Override public void run() {
        ENGINE_THREADS.add(Thread.currentThread());
        RUN_STARTED.countDown();
        FIRST_RUN_STARTED.countDown();
        try {
            CountDownLatch gate = separateFirstRun && id.equals("first") ? ALLOW_FIRST_RUN : ALLOW_RUN;
            if (!gate.await(10, java.util.concurrent.TimeUnit.SECONDS)) {
                throw new AssertionError("engine latch timed out");
            }
        } catch (InterruptedException e) {
            ENGINE_ERRORS.add(e);
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        } catch (RuntimeException | Error e) {
            ENGINE_ERRORS.add(e);
            throw e;
        }
    }
}
