package org.m1132print;
import android.content.Context;
import android.graphics.Bitmap;
import android.hardware.usb.*;
import java.io.*;

// Fakes driven by PrintJobReleaseTest. Only behaviours the release contract uses are modelled.
class PageSource {
    volatile int ended;
    void endPage() { ended++; }
    void beginPage(int p) {}
    void drawBand(Bitmap b, int y) {}
    void overlayReference(byte[] packed, int width, int height, int y, int rows) {}
}

class PrintSettings {
    int selected = 1, count = 1;
    int pagesSelected() { return selected; }
    int copies() { return count; }
    int density() { return 1; }
    boolean econo() { return false; }
    int pageAt(int i) { return 0; }
    int mode() { return 0; }
    int threshold() { return 0; }
    int tone() { return 0; }
}

class PrinterProfile {
    String displayName = "fake";
    boolean deviceIdAccepted(String id) { return true; }
}

class PrintJobRequest {
    final PageSource source = new PageSource();
    final PrintSettings settings = new PrintSettings();
    PageSource source() { return source; }
    PrintSettings settings() { return settings; }
    int totalPages() { return settings.pagesSelected() * settings.copies(); }
    PrinterProfile profile() { return new PrinterProfile(); }
}

class UsbPrinter {
    static int status = -1;
    static int transfers;
    static volatile UsbPrinter active;
    volatile boolean closed;
    volatile boolean closedWhilePumpAlive;
    volatile int closedCount;

    static volatile boolean withIn;
    static volatile Runnable onClose;

    UsbPrinter() { active = this; }

    void open(UsbManager m, UsbDevice d, PrinterProfile p) {}
    String deviceId() { return ""; }
    int portStatus() { return status; }
    boolean hasIn() { return withIn; }
    int readIn(byte[] b, int t) { return -1; }

    // Pump path: blocks inside USB the way a slow bulkTransfer does.
    void write(byte[] b, int o, int n, int t, BulkTransferWriter.Progress p) throws IOException {
        write(b, o, n, t, null, p);
    }

    void write(byte[] b, int o, int n, int t, BulkTransferWriter.Cancellation cancel,
            BulkTransferWriter.Progress p) throws IOException {
        BulkTransferWriter.write((buffer, offset, length, timeout) -> {
            transfers++;
            PrintJobReleaseTest.enterUsbWrite(p);
            return length;
        }, b, o, n, t, cancel, p);
    }

    // Trailer path: used by release() after the pump has terminated.
    void write(byte[] b, int o, int n, int t) throws IOException {
        PrintJobReleaseTest.trailerWrites.incrementAndGet();
        if (PrintJobReleaseTest.failTrailer) throw new IOException("injected trailer failure");
    }

    void close() {
        closed = true;
        closedCount++;
        closedWhilePumpAlive = PrintJobReleaseTest.pumpIsAlive();
        Runnable hook = onClose;
        if (hook != null) hook.run();
    }
}

class Foo2xqx {
    static int copies;
    static int starts;
    static Process start(Context c, int n, int d, boolean e) {
        starts++;
        copies = n;
        return PrintJobReleaseTest.converter;
    }
}

class Rasterizer {
    static final int PAGE_W = 1, BAND_H = 1, BPL = 1, PAGE_H = 1;
    Rasterizer(int m, int t, int w, int tone) {}
    static byte[] pbmHeader() { return new byte[0]; }
    void startPage() {}
    void packRows(int[] p, int rows, byte[] b) {}
}

class PjlStatus {
    static volatile boolean ended;
    static volatile boolean rejected;
    String lastDisplay() { return null; }
    String lastCode() { return null; }
    boolean jobEnded() { return ended && !rejected; }
    boolean jobRejected() { return rejected; }
    long lastFeedAt() { return 0; }
    boolean hasData() { return false; }
    void feed(byte[] b, int n, long t) {}
}

enum PrintJobState { CONNECTING, SENDING, AWAITING_DEVICE, DONE }

class PrintProgress {
    final int done, total;
    final String message;
    final JobOutcome outcome;
    final long bytes;
    PrintProgress(PrintJobState s, int d, int t, long n, String m, JobOutcome o) {
        outcome = o;
        message = m;
        done = d;
        total = t;
        bytes = n;
    }
}
