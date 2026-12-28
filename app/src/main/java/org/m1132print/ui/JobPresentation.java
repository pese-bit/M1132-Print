package org.m1132print;

/** Filters and safety hints shared by the live result and the history. */
enum JobPresentation {
    ALL, CONFIRMED, OTHER;

    boolean includes(JobOutcome outcome) {
        return this == ALL || (this == CONFIRMED) == outcome.confirmed();
    }

    static boolean partial(JobOutcome outcome, long bytesSent) {
        return outcome == JobOutcome.CANCELLED_WITH_DEVICE_STATE_UNKNOWN
                || (outcome == JobOutcome.FAILED && bytesSent > 0);
    }
}
