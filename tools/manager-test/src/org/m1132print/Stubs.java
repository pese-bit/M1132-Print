package org.m1132print;

import android.content.Context;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

class DocumentHolder {
    volatile boolean busy;
    Object current;
    boolean reserve(Object source, long revision) {
        if (busy || source != current || revision != 7) return false;
        busy = true;
        return true;
    }
    void setBusy(boolean busy) { this.busy = busy; }
}

class PrintJobService {
    static volatile boolean failStart;
    static volatile boolean rejectForeground;
    static volatile boolean autoConfirm = true;
    static volatile PrintJobManager manager;
    static volatile int starts;
    static volatile int stops;
    static volatile long lastSessionId = -1;

    static void start(Context context, long sessionId) {
        starts++;
        lastSessionId = sessionId;
        if (failStart) throw new IllegalStateException("injected service start failure");
        PrintJobManager m = manager;
        if (m == null) return;
        if (rejectForeground) {
            m.serviceFailed(sessionId);
        } else if (autoConfirm) {
            m.serviceReady(sessionId);
        }
    }

    /** Context.stopService(). Only legal once the service has called startForeground. */
    static void stop(Context context) { stops++; }
}

class PrinterStatus {
    PrinterStatus(String display, String code, long time, boolean ended) {}
}

class PrinterStatusStore { void set(PrinterStatus status) {} }

class JobHistory {
    static final AtomicInteger records = new AtomicInteger();
    static volatile boolean writable = true;
    static final AtomicInteger starts = new AtomicInteger();
    static Runnable onBegin;
    boolean begin(JobRecord record) {
        starts.incrementAndGet();
        if (onBegin != null) onBegin.run();
        return writable;
    }
    void finish(JobRecord record) { records.incrementAndGet(); }
    boolean flush() { return writable; }
}

class JobRecord {
    JobRecord(long started, long duration, int pages, int copies, String format, String profile,
            JobOutcome outcome, long bytes) {}
}

class PrintSettings { int copies() { return 1; } }
class PrinterProfile { String displayName = "test"; }
enum DetectedFormat { TEST, PDF }

class PrintJobRequest {
    Object source() { return this; }
    private final String id;
    private final DetectedFormat format;
    PrintJobRequest(String id) { this(id, DetectedFormat.TEST); }
    PrintJobRequest(String id, DetectedFormat format) { this.id = id; this.format = format; }
    String id() { return id; }
    int totalPages() { return 1; }
    PrintSettings settings() { return new PrintSettings(); }
    PrinterProfile profile() { return new PrinterProfile(); }
    DetectedFormat format() { return format; }
}
