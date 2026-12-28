package org.m1132print;

import java.io.IOException;

/**
 * The write loop for a USB bulk OUT endpoint, kept free of Android types so the failure rules can be
 * tested on a host JVM.
 *
 * Rules that matter for print integrity:
 *
 * - a negative result is an error or a timeout, and bulkTransfer cannot tell how many bytes of the chunk
 *   went out, so the job must fail instead of retrying a partially accepted XQX stream;
 * - a zero result is no progress at all: retrying it forever is a hang, so it is an error too;
 * - a short result means the rest of that chunk still has to go out, so the offset advances by the
 *   number of bytes the device accepted;
 * - a device cannot accept more bytes than were offered; treat that as a contract violation.
 */
final class BulkTransferWriter {
    /** Largest request passed to one bulkTransfer() call. */
    static final int CHUNK = 16 * 1024;

    interface Sink {
        /** @return bytes accepted, or a negative value on error/timeout */
        int transfer(byte[] buffer, int offset, int length, int timeoutMs) throws IOException;
    }

    interface Cancellation {
        boolean isCancelled();
    }

    static final class Cancelled extends IOException {
        private static final long serialVersionUID = 1L;
        Cancelled() { super(AppText.t("Передача отменена пользователем", "Transfer cancelled by the user")); }
    }

    /** Notified after every accepted chunk, so a partial transfer is accounted for even on failure. */
    interface Progress {
        void accepted(int chunkBytes, long totalBytes);
    }

    private BulkTransferWriter() {}

    /**
     * Writes {@code len} bytes from {@code buffer} starting at {@code off}.
     *
     * @return the number of bytes the device accepted (equal to {@code len} on success)
     * @throws IOException on timeout, error, zero progress or cancellation
     */
    static long write(Sink sink, byte[] buffer, int off, int len, int timeoutMs, Cancellation cancellation)
            throws IOException {
        return write(sink, buffer, off, len, timeoutMs, cancellation, null);
    }

    /**
     * Same as {@link #write(Sink, byte[], int, int, int, Cancellation)}, additionally reporting every
     * accepted chunk through {@code progress}. The callback runs before the next chunk is offered, so the
     * caller's byte counter stays correct even when the following chunk fails or the user cancels.
     */
    static long write(Sink sink, byte[] buffer, int off, int len, int timeoutMs, Cancellation cancellation,
            Progress progress) throws IOException {
        if (off < 0 || len < 0 || off + len > buffer.length) {
            throw new IllegalArgumentException("Некорректный диапазон буфера: off=" + off + ", len=" + len
                    + ", length=" + buffer.length);
        }
        long total = 0;
        while (len > 0) {
            if (cancellation != null && cancellation.isCancelled()) {
                throw new Cancelled();
            }
            int request = Math.min(len, CHUNK);
            int written = sink.transfer(buffer, off, request, timeoutMs);
            if (written < 0) {
                String uncertain = total == 0
                        ? AppText.t(" Принтер мог получить часть первого блока: проверьте листы перед повтором.",
                                " The printer may have received part of the first block: check the pages before retrying.")
                        : "";
                throw new IOException(AppText.t("Принтер не принимает данные (ошибка USB или таймаут ",
                        "The printer is not accepting data (USB error or timeout ")
                        + timeoutMs / 1000
                        + AppText.t(" с). Проверьте бумагу, крышку, замятие и кабель.",
                                " s). Check paper, the cover, paper jams and the cable.") + uncertain);
            }
            if (written == 0) {
                throw new IOException(AppText.t("Принтер не принимает данные: нет прогресса передачи. "
                                + "Передача остановлена, задание не будет продолжено.",
                        "The printer is not accepting data: no transfer progress. "
                                + "The transfer was stopped and the job will not continue."));
            }
            if (written > request) {
                throw new IOException(AppText.t("USB-контроллер принял больше данных, чем было отправлено (",
                        "The USB controller accepted more data than was sent (")
                        + written + " > " + request + AppText.t("). Передача остановлена.",
                        "). The transfer was stopped."));
            }
            off += written;
            len -= written;
            total += written;
            if (progress != null) progress.accepted(written, total);
        }
        return total;
    }
}
