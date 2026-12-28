package org.m1132print;

enum JobOutcome {
    INTERRUPTED_UNKNOWN,
    DEVICE_REPORTED_JOB_END,
    TRANSFERRED_STATUS_UNKNOWN,
    FAILED,
    CANCELLED_BEFORE_TRANSFER,
    CANCELLED_WITH_DEVICE_STATE_UNKNOWN;

    static JobOutcome decide(boolean cancelled, boolean failed, long bytesSent, boolean jobEnded) {
        if (cancelled) return bytesSent > 0 ? CANCELLED_WITH_DEVICE_STATE_UNKNOWN
                : (failed ? FAILED : CANCELLED_BEFORE_TRANSFER);
        if (failed) return FAILED;
        return jobEnded ? DEVICE_REPORTED_JOB_END : TRANSFERRED_STATUS_UNKNOWN;
    }
}
