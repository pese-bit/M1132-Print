package org.m1132print;

/**
 * Process-wide holder of the last PJL status the printer sent, so it survives an activity recreation and can
 * be shown on the diagnostics screen after the job has finished. One writer (the job manager), many readers.
 */
final class PrinterStatusStore {
    private volatile PrinterStatus status = PrinterStatus.NONE;

    void set(PrinterStatus value) {
        status = value == null ? PrinterStatus.NONE : value;
    }

    PrinterStatus get() {
        return status;
    }
}
