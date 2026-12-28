package org.m1132print;

final class PrintProgress {
    private final PrintJobState state;
    private final boolean terminal;
    private final int pagesDone;
    private final int pagesTotal;
    private final long bytesSent;
    private final String message;
    private final JobOutcome outcome;

    PrintProgress(boolean terminal) {
        this.state = terminal ? PrintJobState.DONE : PrintJobState.VALIDATING;
        this.terminal = terminal;
        this.pagesDone = 0;
        this.pagesTotal = 1;
        this.bytesSent = 0;
        this.message = "";
        this.outcome = terminal ? JobOutcome.TRANSFERRED_STATUS_UNKNOWN : null;
    }

    PrintProgress(PrintJobState state, int done, int total, long bytes, String message, JobOutcome outcome) {
        this.state = state;
        this.terminal = state.isTerminal();
        this.pagesDone = done;
        this.pagesTotal = total;
        this.bytesSent = bytes;
        this.message = message;
        this.outcome = outcome;
    }

    static PrintProgress created() {
        return new PrintProgress(PrintJobState.CREATED, 0, 0, 0, null, null);
    }

    boolean isTerminal() { return terminal; }
    PrintJobState state() { return state; }
    int pagesDone() { return pagesDone; }
    int pagesTotal() { return pagesTotal; }
    long bytesSent() { return bytesSent; }
    String message() { return message; }
    JobOutcome outcome() { return outcome; }
}
