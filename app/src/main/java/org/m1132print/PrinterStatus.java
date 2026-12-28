package org.m1132print;

/**
 * Immutable snapshot of the last PJL status the printer reported on its bulk IN endpoint.
 *
 * Kept separate from {@link PrintProgress}: a job can end long before the user opens the diagnostics screen,
 * and the snapshot carries the wall-clock time the data arrived so the screen can show "when" instead of
 * presenting stale text as current.
 *
 * Pure Java on purpose: covered by host tests.
 */
final class PrinterStatus {
    static final PrinterStatus NONE = new PrinterStatus(null, null, 0, false);

    private final String display;
    private final String code;
    private final long atMillis;
    private final boolean jobEnded;

    PrinterStatus(String display, String code, long atMillis, boolean jobEnded) {
        if (atMillis < 0) throw new IllegalArgumentException("Отрицательное время статуса");
        this.display = display == null || display.isEmpty() ? null : display;
        this.code = code == null || code.isEmpty() ? null : code;
        this.atMillis = atMillis;
        this.jobEnded = jobEnded;
    }

    /** Front-panel text from DISPLAY="...", or null. */
    String display() {
        return display;
    }

    /** Raw CODE=nnnnn value, or null. Known observed codes are explained by {@link PrinterCodes}. */
    String code() {
        return code;
    }

    /** Wall-clock time the last PJL data arrived; 0 when nothing was received. */
    long atMillis() {
        return atMillis;
    }

    boolean jobEnded() {
        return jobEnded;
    }

    boolean hasData() {
        return atMillis > 0;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PrinterStatus)) return false;
        PrinterStatus other = (PrinterStatus) o;
        return atMillis == other.atMillis && jobEnded == other.jobEnded
                && java.util.Objects.equals(display, other.display)
                && java.util.Objects.equals(code, other.code);
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hash(display, code, atMillis, jobEnded);
    }
}
