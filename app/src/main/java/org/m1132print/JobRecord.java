package org.m1132print;

import java.util.Locale;

/**
 * One finished print job, as stored in the on-device history.
 *
 * Only metadata that is useful for diagnostics is kept: time, duration, page and copy counts, document
 * format (not the name), printer profile, outcome and transferred bytes. Document names, absolute paths,
 * URI grants and printer panel text are deliberately absent so the history cannot leak what was printed.
 *
 * The line format is tab-separated with a version tag; decoding is strict and returns null for anything it
 * does not understand, so a hand-edited or truncated file cannot crash the diagnostics screen.
 *
 * Pure Java on purpose: covered by host tests.
 */
final class JobRecord {
    static final String VERSION = "v1";
    private static final char SEP = '\t';

    private final long startedAtMillis;
    private final long durationMillis;
    private final int pages;
    private final int copies;
    private final String format;
    private final String profile;
    private final JobOutcome outcome;
    private final long bytesSent;

    JobRecord(long startedAtMillis, long durationMillis, int pages, int copies, String format, String profile,
            JobOutcome outcome, long bytesSent) {
        if (startedAtMillis <= 0) throw new IllegalArgumentException("Некорректное время задания");
        if (durationMillis < 0) throw new IllegalArgumentException("Отрицательная длительность");
        if (pages < 0 || copies < 0) throw new IllegalArgumentException("Отрицательные счётчики");
        if (outcome == null) throw new IllegalArgumentException("Не задан исход задания");
        if (bytesSent < 0) throw new IllegalArgumentException("Отрицательный объём передачи");
        this.startedAtMillis = startedAtMillis;
        this.durationMillis = durationMillis;
        this.pages = pages;
        this.copies = copies;
        this.format = safe(format);
        this.profile = safe(profile);
        this.outcome = outcome;
        this.bytesSent = bytesSent;
    }

    private static String safe(String value) {
        if (value == null) return "-";
        String v = value.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim();
        return v.isEmpty() ? "-" : v;
    }

    long startedAtMillis() {
        return startedAtMillis;
    }

    long durationMillis() {
        return durationMillis;
    }

    int pages() {
        return pages;
    }

    int copies() {
        return copies;
    }

    String format() {
        return format;
    }

    String profile() {
        return profile;
    }

    JobOutcome outcome() {
        return outcome;
    }

    long bytesSent() {
        return bytesSent;
    }

    String encode() {
        return VERSION + SEP + startedAtMillis + SEP + durationMillis + SEP + pages + SEP + copies
                + SEP + format + SEP + profile + SEP + outcome.name() + SEP + bytesSent;
    }

    /** Parses one stored line; returns null when the line is empty, truncated or of an unknown version. */
    static JobRecord decode(String line) {
        if (line == null) return null;
        String[] f = line.split("\t", -1);
        if (f.length != 9 || !VERSION.equals(f[0])) return null;
        try {
            long started = Long.parseLong(f[1]);
            long duration = Long.parseLong(f[2]);
            int pages = Integer.parseInt(f[3]);
            int copies = Integer.parseInt(f[4]);
            DetectedFormat format = DetectedFormat.valueOf(f[5]);
            JobOutcome outcome = JobOutcome.valueOf(f[7]);
            long bytes = Long.parseLong(f[8]);
            return new JobRecord(started, duration, pages, copies, format.name(), f[6], outcome, bytes);
        } catch (IllegalArgumentException e) {          // includes NumberFormatException
            return null;
        }
    }

    String pageSummary() {
        String prefix = outcome == JobOutcome.INTERRUPTED_UNKNOWN
                ? AppText.t("по плану: ", "planned: ") : "";
        String pagesText = AppText.count(pages, "страница", "страницы", "страниц", "page", "pages");
        String copiesText = copies == 1 ? ""
                : " · " + AppText.count(copies, "копия", "копии", "копий", "copy", "copies");
        return prefix + pagesText + copiesText;
    }

    /** Human-readable one-line summary, used by the diagnostics screen and report. */
    String describe() {
        String head = DiagnosticsReport.describeTime(startedAtMillis) + " — " + formatLabel() + ", "
                + pageSummary() + AppText.t(". Принтер: ", ". Printer: ") + profile
                + AppText.t(". Итог: ", ". Result: ") + outcome.displayName()
                + " (" + outcome.name() + "). ";
        if (outcome == JobOutcome.INTERRUPTED_UNKNOWN) {
            return head + AppText.t("Объём отправки неизвестен", "Transfer size unknown");
        }
        return head + AppText.t("Длительность: ", "Duration: ")
                + DiagnosticsReport.describeDuration(durationMillis)
                + AppText.t(", отправлено: ", ", sent: ") + bytesSent / 1024
                + AppText.t(" КБ", " KB");
    }

    /** Stored format is the enum name; show the UI label, but never fail on an unknown value. */
    String formatLabel() {
        try {
            return DetectedFormat.valueOf(format).displayName();
        } catch (IllegalArgumentException unknown) {
            return format;
        }
    }
}
