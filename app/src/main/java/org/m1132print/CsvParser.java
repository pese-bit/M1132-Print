package org.m1132print;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Parses CSV/TSV with the usual quoting rules: quoted fields may contain the delimiter, newlines and doubled
 * quotes; CRLF and LF are both accepted.
 *
 * The delimiter is detected from the first line outside quotes, so a European file with semicolons works
 * without asking the user.
 *
 * Pure Java on purpose: covered by host tests.
 */
final class CsvParser {
    static final class Table {
        private final List<List<String>> rows;
        private final char delimiter;

        Table(List<List<String>> rows, char delimiter) {
            this.rows = Collections.unmodifiableList(rows);
            this.delimiter = delimiter;
        }

        List<List<String>> rows() {
            return rows;
        }

        char delimiter() {
            return delimiter;
        }
    }

    private CsvParser() {}

    /**
     * Fallback when the provider reports neither a name nor a MIME type: a first line with several
     * semicolons/tabs (or at least three comma-separated fields) is treated as a table. Plain prose with a
     * single comma stays text.
     */
    static boolean looksLikeTable(String text) {
        if (text == null || text.isEmpty()) return false;
        int end = text.indexOf('\n');
        String firstLine = end < 0 ? text : text.substring(0, end);
        if (firstLine.indexOf(';') >= 0 || firstLine.indexOf('\t') >= 0) {
            return countOutsideQuotes(firstLine, detectDelimiter(firstLine)) >= 1;
        }
        return countOutsideQuotes(firstLine, ',') >= 2;
    }

    private static int countOutsideQuotes(String line, char delimiter) {
        int count = 0;
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') quoted = !quoted;
            else if (!quoted && c == delimiter) count++;
        }
        return count;
    }

    static char detectDelimiter(String text) {
        int[] counts = new int[3];
        char[] candidates = {',', ';', '\t'};
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                quoted = !quoted;
            } else if (!quoted && (c == '\n' || c == '\r')) {
                break;
            } else if (!quoted) {
                for (int k = 0; k < candidates.length; k++) {
                    if (c == candidates[k]) counts[k]++;
                }
            }
        }
        int best = 0;
        for (int k = 1; k < counts.length; k++) {
            if (counts[k] > counts[best]) best = k;
        }
        return counts[best] == 0 ? ',' : candidates[best];
    }

    /**
     * @throws IllegalArgumentException when the table is empty or exceeds the row/column limits
     */
    static Table parse(String text, int maxRows, int maxColumns) {
        if (text == null || text.isEmpty()) throw new IllegalArgumentException(AppText.t(
                "Таблица пуста", "The table is empty"));
        if (maxRows < 1 || maxColumns < 1) throw new IllegalArgumentException(AppText.t(
                "Некорректные лимиты таблицы", "Invalid table limits"));
        char delimiter = detectDelimiter(text);

        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;

        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    field.append(c);
                }
                continue;
            }
            if (c == '"' && field.length() == 0) {
                quoted = true;
            } else if (c == delimiter) {
                row.add(field.toString());
                field.setLength(0);
                if (row.size() > maxColumns) {
                    throw new IllegalArgumentException(AppText.fmt(
                            "Слишком много колонок, лимит %d", "Too many columns, limit is %d", maxColumns));
                }
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                row.add(field.toString());
                field.setLength(0);
                addRow(rows, row, maxColumns);
                row = new ArrayList<>();
                if (rows.size() > maxRows) {
                    throw new IllegalArgumentException(AppText.fmt(
                            "Слишком много строк, лимит %d", "Too many rows, limit is %d", maxRows));
                }
            } else {
                field.append(c);
            }
        }
        row.add(field.toString());
        if (!(row.size() == 1 && row.get(0).isEmpty() && !rows.isEmpty())) {
            addRow(rows, row, maxColumns);
        }
        if (rows.isEmpty()) throw new IllegalArgumentException(AppText.t(
                "Таблица пуста", "The table is empty"));
        if (rows.size() > maxRows) throw new IllegalArgumentException(AppText.fmt(
                "Слишком много строк, лимит %d", "Too many rows, limit is %d", maxRows));

        int columns = 0;
        for (List<String> r : rows) columns = Math.max(columns, r.size());
        List<List<String>> padded = new ArrayList<>(rows.size());
        for (List<String> r : rows) {
            List<String> copy = new ArrayList<>(r);
            while (copy.size() < columns) copy.add("");
            padded.add(Collections.unmodifiableList(copy));
        }
        return new Table(padded, delimiter);
    }

    private static void addRow(List<List<String>> rows, List<String> row, int maxColumns) {
        if (row.size() > maxColumns) {
            throw new IllegalArgumentException("Слишком много колонок, лимит " + maxColumns);
        }
        rows.add(Collections.unmodifiableList(new ArrayList<>(row)));
    }
}