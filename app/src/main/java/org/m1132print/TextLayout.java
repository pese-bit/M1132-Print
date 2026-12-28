package org.m1132print;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Breaks a plain-text document into A4 pages of positioned lines: wrapping, tab stops and page breaks.
 *
 * Widths come from a {@link Metrics} callback, so the same layout code runs against Android text measurement
 * in the app and against a fake measurement in host tests. Nothing here knows about Android or printing.
 */
final class TextLayout {
    interface Metrics {
        /** Width in page pixels of {@code text} between {@code start} and {@code end}. */
        float width(String text, int start, int end);

        /** Distance between baselines in page pixels. */
        float lineHeight();
    }

    static final class Line {
        private final String text;
        private final float x;
        private final float y;

        Line(String text, float x, float y) {
            this.text = text;
            this.x = x;
            this.y = y;
        }

        String text() {
            return text;
        }

        float x() {
            return x;
        }

        /** Top of the line box, measured from the top of the page raster. */
        float y() {
            return y;
        }
    }

    static final class Page {
        private final List<Line> lines;

        Page(List<Line> lines) {
            this.lines = Collections.unmodifiableList(lines);
        }

        List<Line> lines() {
            return lines;
        }
    }

    static final class Result {
        private final List<Page> pages;
        private final int truncatedLines;

        Result(List<Page> pages, int truncatedLines) {
            this.pages = Collections.unmodifiableList(pages);
            this.truncatedLines = truncatedLines;
        }

        List<Page> pages() {
            return pages;
        }

        /** Lines that did not fit into {@code maxPages}; 0 when the whole document was laid out. */
        int truncatedLines() {
            return truncatedLines;
        }

        void requireComplete() {
            if (truncatedLines > 0) {
                throw new IllegalArgumentException(AppText.t("Текст превышает лимит страниц (",
                        "The text exceeds the page limit (") + pages.size()
                        + AppText.t("). Разделите документ на части.",
                                "). Split the document into parts."));
            }
        }
    }

    private TextLayout() {}

    /**
     * @param pageWidth   page raster width in pixels
     * @param pageHeight  page raster height in pixels
     * @param marginX     left and right margin in pixels
     * @param marginY     top and bottom margin in pixels
     * @param tabStops    how many characters a tab advances
     * @param maxPages    hard page cap; remaining lines are counted as truncated instead of printed
     */
    static Result paginate(String text, Metrics metrics, int pageWidth, int pageHeight, int marginX,
            int marginY, int tabStops, int maxPages) {
        if (text == null) throw new IllegalArgumentException(AppText.t("Нет текста", "No text"));
        if (maxPages < 1) throw new IllegalArgumentException(AppText.t("Лимит страниц должен быть > 0",
                "The page limit must be > 0"));
        float lineHeight = metrics.lineHeight();
        if (lineHeight <= 0) throw new IllegalArgumentException(AppText.t("Некорректная высота строки",
                "Invalid line height"));
        int usableWidth = pageWidth - 2 * marginX;
        int usableHeight = pageHeight - 2 * marginY;
        if (usableWidth <= 0 || usableHeight <= 0) throw new IllegalArgumentException(AppText.t("Лист слишком мал",
                "The page is too small"));
        int linesPerPage = Math.max(1, (int) (usableHeight / lineHeight));

        List<Page> pages = new ArrayList<>();
        List<Line> current = new ArrayList<>();
        float y = marginY;
        int truncated = 0;
        boolean full = false;

        for (String logical : splitLines(text)) {
            for (String piece : wrap(expandTabs(logical, tabStops), metrics, usableWidth)) {
                if (full) {
                    truncated++;
                    continue;
                }
                if (current.size() >= linesPerPage) {
                    pages.add(new Page(current));
                    current = new ArrayList<>();
                    y = marginY;
                    if (pages.size() >= maxPages) {
                        full = true;
                        truncated++;
                        continue;
                    }
                }
                current.add(new Line(piece, marginX, y));
                y += lineHeight;
            }
        }
        if (!current.isEmpty()) pages.add(new Page(current));
        if (pages.isEmpty()) pages.add(new Page(new ArrayList<Line>()));
        return new Result(pages, truncated);
    }

    /** Physical lines, with CRLF and lone CR normalised. */
    static List<String> splitLines(String text) {
        List<String> out = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\r') {
                out.add(text.substring(start, i));
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                start = i + 1;
            }
        }
        out.add(text.substring(start));
        return out;
    }

    /** Expands tabs to spaces at fixed stops; keeps the rest of the line intact. */
    static String expandTabs(String line, int tabStops) {
        if (line.indexOf('\t') < 0) return line;
        int stop = Math.max(1, tabStops);
        StringBuilder sb = new StringBuilder(line.length() + 8);
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\t') {
                int pad = stop - (sb.length() % stop);
                for (int k = 0; k < pad; k++) sb.append(' ');
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * Splits one logical line into pieces that fit {@code usableWidth}. A single character wider than the
     * page is emitted on its own line instead of looping forever.
     */
    static List<String> wrap(String line, Metrics metrics, int usableWidth) {
        List<String> out = new ArrayList<>();
        if (line.isEmpty()) {
            out.add("");
            return out;
        }
        int start = 0;
        while (start < line.length()) {
            int end = fittingEnd(line, metrics, usableWidth, start);
            if (end > start && end < line.length() && Character.isLowSurrogate(line.charAt(end))
                    && Character.isHighSurrogate(line.charAt(end - 1))) end--;
            if (end <= start) end = start + Character.charCount(line.codePointAt(start));
            int breakAt = end;
            if (end < line.length()) {
                int space = end - 1;
                while (space >= start && line.charAt(space) != ' ') space--;
                if (space >= start) breakAt = space + 1;   // keep the trailing space out of the next piece
            }
            String piece = line.substring(start, breakAt);
            out.add(piece);
            start = breakAt;
            while (start < line.length() && line.charAt(start) == ' ' && piece.endsWith(" ")) start++;
        }
        return out;
    }

    /** Largest end index (exclusive) such that text[start, end) fits, but at least start + 1. */
    private static int fittingEnd(String line, Metrics metrics, int usableWidth, int start) {
        int lo = start + 1;
        int hi = lo;
        int best = start;
        // Bracket just the next line. Measuring half of the entire remaining document on
        // every wrap makes a long unbroken line quadratic on Android's text renderer.
        while (metrics.width(line, start, hi) <= usableWidth) {
            if (hi == line.length()) return hi;
            best = hi;
            lo = hi + 1;
            hi += Math.min(hi - start, line.length() - hi);
        }
        hi--;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (metrics.width(line, start, mid) <= usableWidth) {
                best = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return best;
    }
}
