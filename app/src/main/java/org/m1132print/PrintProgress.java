package org.m1132print;

/**
 * Immutable snapshot of a job's progress, safe to hand to the UI at any time.
 *
 * A terminal snapshot ({@link PrintJobState#DONE}) always carries {@link JobOutcome}; an active snapshot
 * never does. That invariant is what keeps "transfer finished" from being displayed as "printed".
 *
 * Pure Java on purpose: the invariants are covered by host tests.
 */
final class PrintProgress {
    private final PrintJobState state;
    private final int pagesDone;
    private final int pagesTotal;
    private final long bytesSent;
    private final String message;
    private final JobOutcome outcome;

    static PrintProgress created() {
        return new PrintProgress(PrintJobState.CREATED, 0, 0, 0, null, null);
    }

    PrintProgress(PrintJobState state, int pagesDone, int pagesTotal, long bytesSent, String message,
            JobOutcome outcome) {
        if (state == null) throw new IllegalArgumentException("Состояние задания не задано");
        if (pagesDone < 0 || pagesTotal < 0 || pagesDone > pagesTotal) {
            throw new IllegalArgumentException("Некорректный счётчик страниц: " + pagesDone + "/" + pagesTotal);
        }
        if (bytesSent < 0) throw new IllegalArgumentException("Отрицательный счётчик байт: " + bytesSent);
        if (state.isTerminal() && outcome == null) {
            throw new IllegalArgumentException("Завершённое задание должно иметь исход");
        }
        if (!state.isTerminal() && outcome != null) {
            throw new IllegalArgumentException("Активное задание не может иметь исход");
        }
        this.state = state;
        this.pagesDone = pagesDone;
        this.pagesTotal = pagesTotal;
        this.bytesSent = bytesSent;
        this.message = message == null ? "" : message;
        this.outcome = outcome;
    }

    PrintJobState state() {
        return state;
    }

    int pagesDone() {
        return pagesDone;
    }

    int pagesTotal() {
        return pagesTotal;
    }

    long bytesSent() {
        return bytesSent;
    }

    String message() {
        return message;
    }

    /** Null while the job is active. */
    JobOutcome outcome() {
        return outcome;
    }

    boolean isTerminal() {
        return state.isTerminal();
    }
}