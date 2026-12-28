package org.m1132print;

/**
 * How a print job ended. Kept free of Android types so the decision table is testable on a host JVM.
 *
 * Only {@link #DEVICE_REPORTED_JOB_END} means the printer confirmed the job. A finished USB transfer is
 * {@link #TRANSFERRED_STATUS_UNKNOWN} unless the device said otherwise: bulkTransfer returning success
 * only means Android accepted the bytes.
 */
enum JobOutcome {
    /** Process ended before a durable terminal record. No transfer or completion can be inferred. */
    INTERRUPTED_UNKNOWN(false),
    /** The printer reported USTATUS JOB END. */
    DEVICE_REPORTED_JOB_END(true),
    /** All bytes were handed to USB, but the printer never confirmed the job. */
    TRANSFERRED_STATUS_UNKNOWN(false),
    /** Converter, USB or document failure. */
    FAILED(false),
    /** Cancelled before the first byte reached the printer. */
    CANCELLED_BEFORE_TRANSFER(false),
    /** Cancelled after some bytes were sent: the printer may have received a partial job. */
    CANCELLED_WITH_DEVICE_STATE_UNKNOWN(false);

    private final boolean confirmed;

    JobOutcome(boolean confirmed) {
        this.confirmed = confirmed;
    }

    /** True only when the printer itself confirmed the job. */
    boolean confirmed() {
        return confirmed;
    }

    /** Human-readable label; the raw enum name stays available for support reports. */
    String displayName() {
        switch (this) {
            case INTERRUPTED_UNKNOWN:
                return AppText.t("печать прервана, результат неизвестен",
                        "printing was interrupted, result unknown");
            case DEVICE_REPORTED_JOB_END:
                return AppText.t("принтер подтвердил печать", "the printer confirmed the print");
            case TRANSFERRED_STATUS_UNKNOWN:
                return AppText.t("передано, но печать не подтверждена",
                        "sent, but printing was not confirmed");
            case FAILED:
                return AppText.t("ошибка печати", "print error");
            case CANCELLED_BEFORE_TRANSFER:
                return AppText.t("отменено до отправки", "cancelled before sending");
            default:
                return AppText.t("отменено, проверьте листы", "cancelled, check the pages");
        }
    }

    /**
     * @param cancelled user asked to stop at any point
     * @param failed    something threw before the stream was fully transferred
     * @param bytesSent bytes accepted by USB, 0 if nothing reached the printer
     * @param jobEnded  USTATUS JOB END was observed on the bulk IN endpoint
     */
    static JobOutcome decide(boolean cancelled, boolean failed, long bytesSent, boolean jobEnded) {
        // A late cancel while USB resources are cleaned up cannot erase a job the printer already finished.
        if (!failed && jobEnded && bytesSent > 0) return DEVICE_REPORTED_JOB_END;
        // A cancellation also breaks the USB write, so the byte count decides how far the job got.
        if (cancelled) {
            if (bytesSent > 0) return CANCELLED_WITH_DEVICE_STATE_UNKNOWN;
            // Nothing reached the printer: a real error is more informative than a plain cancellation.
            return failed ? FAILED : CANCELLED_BEFORE_TRANSFER;
        }
        if (failed) return FAILED;
        return jobEnded ? DEVICE_REPORTED_JOB_END : TRANSFERRED_STATUS_UNKNOWN;
    }
}
