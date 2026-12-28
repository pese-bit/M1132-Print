package org.m1132print;

/**
 * Lifecycle phase of a print job. The reason a job ended is {@link JobOutcome}, not a state: keeping them
 * separate avoids duplicating FAILED/CANCELLED/confirmed states in two enums.
 *
 * Pure Java on purpose: the transition rules are covered by host tests.
 */
enum PrintJobState {
    CREATED,
    VALIDATING,
    PREPARING,
    CONNECTING,
    SENDING,
    AWAITING_DEVICE,
    DONE;

    boolean isTerminal() {
        return this == DONE;
    }

    /**
     * Whether this phase may go directly to {@code next}. Phases advance one step at a time, any active
     * phase may jump to {@link #DONE} (failure, cancellation or completion), and DONE is final.
     */
    boolean canTransitionTo(PrintJobState next) {
        if (next == null) return false;
        if (this == DONE) return false;
        if (next == DONE) return true;
        return next.ordinal() == ordinal() + 1;
    }
}