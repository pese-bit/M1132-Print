package org.m1132print;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Collects the text the printer sends back on the bulk IN endpoint (PJL USTATUS messages, which
 * the foo2xqx job header switches on) and extracts what is useful for the UI. Purely advisory:
 * printing never depends on it.
 *
 * The buffer keeps a byte-preserving ISO-8859-1 view so a multi-byte character split between two USB reads
 * stays intact. Text fields are decoded when they leave the buffer: the M1132 sends DISPLAY as UTF-8
 * (e.g. "ДОКУМЕНТА"), while PJL itself specifies ASCII, so a strict UTF-8 decode with an ISO-8859-1
 * fallback covers both without guessing a single-byte code page.
 */
final class PjlStatus {
    /** Upper bound on the retained text; older bytes are dropped so a chatty printer cannot grow memory. */
    static final int MAX_CHARS = 8192;
    private static final Pattern JOB_HEADER = Pattern.compile("@PJL[ \\t]+USTATUS[ \\t]+JOB");
    private static final Pattern RESULT_OK = Pattern.compile("RESULT[ \\t]*=[ \\t]*OK");
    private static final Pattern DISPLAY = Pattern.compile("DISPLAY=\"([^\"]*)\"");
    private static final Pattern CODE = Pattern.compile("CODE=(\\d+)");

    private final StringBuilder text = new StringBuilder();
    private final StringBuilder frame = new StringBuilder();
    private boolean overflow;
    private boolean ended;
    private boolean rejected;
    private boolean any;
    private long lastFeedAt;

    synchronized void feed(byte[] buf, int n) {
        feed(buf, n, 0L);
    }

    /**
     * @param nowMillis wall-clock time of this USB read, or 0 when the caller has no clock; stored so the
     *                  diagnostics screen can show when the printer last spoke instead of implying "now"
     */
    synchronized void feed(byte[] buf, int n, long nowMillis) {
        if (n <= 0) return;
        any = true;
        if (nowMillis > 0) lastFeedAt = nowMillis;
        for (int i = 0; i < n; i++) {
            char c = (char) (buf[i] & 0xff);
            if (c != '\r') text.append(c);
            if (c == '\f') {
                if (!overflow) acceptFrame();
                frame.setLength(0);
                overflow = false;
            } else if (frame.length() < MAX_CHARS) {
                frame.append(c);
            } else {
                overflow = true;
            }
        }
        if (text.length() > MAX_CHARS) text.delete(0, text.length() - MAX_CHARS);
    }

    // END alone is provisional: a later USB chunk may still contain RESULT=USER_CANCELED.
    private void acceptFrame() {
        String[] lines = frame.toString().trim().split("\\r?\\n");
        if (lines.length < 2 || !JOB_HEADER.matcher(lines[0].trim()).matches()
                || !"END".equals(lines[1].trim())) return;
        boolean hasResult = false;
        for (int i = 2; i < lines.length; i++) {
            String field = lines[i].trim();
            if (!field.startsWith("RESULT")) continue;
            if (hasResult || !RESULT_OK.matcher(field).matches()) {
                // A confirmed END stays valid; a later frame from another job must not undo it.
                if (!ended) rejected = true;
                return;
            }
            hasResult = true;
        }
        // A complete good END supersedes an earlier rejected frame.
        ended = true;
        rejected = false;
    }

    /** Wall-clock time of the last non-empty read, or 0 when nothing was received or no clock was passed. */
    synchronized long lastFeedAt() {
        return lastFeedAt;
    }

    synchronized boolean hasData() {
        return any;
    }

    /** Retained text length; package-private so host tests can assert the buffer bound. */
    synchronized int bufferedChars() {
        return text.length();
    }

    synchronized boolean jobEnded() {
        return ended && !rejected;
    }

    synchronized boolean jobRejected() {
        return rejected;
    }

    /** Last DISPLAY="..." text (e.g. the front-panel message), or null. */
    synchronized String lastDisplay() {
        String raw = last(DISPLAY);
        return raw == null ? null : decode(raw);
    }

    /** Last CODE=nnnnn status code, or null. */
    synchronized String lastCode() {
        return last(CODE);
    }

    private String last(Pattern p) {
        Matcher m = p.matcher(text);
        String r = null;
        while (m.find()) r = m.group(1);
        return r;
    }

    /**
     * Decodes a field taken from the ISO-8859-1 buffer: strict UTF-8 when the bytes are valid UTF-8,
     * otherwise the byte-for-byte ISO-8859-1 value (plain PJL ASCII, or an unknown code page).
     */
    static String decode(String latin1) {
        byte[] raw = latin1.getBytes(StandardCharsets.ISO_8859_1);
        CharsetDecoder utf8 = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return utf8.decode(ByteBuffer.wrap(raw)).toString();
        } catch (CharacterCodingException notUtf8) {
            return latin1;
        }
    }
}
