package org.m1132print;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Lays a CSV table onto A4 pages: column widths, cell wrapping and a repeated header row.
 *
 * Widths are measured with the same {@link TextLayout.Metrics} the text renderer uses, and the layout code
 * stays free of Android types so it can be tested on a host JVM.
 */
final class CsvLayout {
    static final class Cell {
        private final float x;
        private final float y;
        private final String text;

        Cell(float x, float y, String text) {
            this.x = x;
            this.y = y;
            this.text = text;
        }

        float x() {
            return x;
        }

        /** Baseline position from the top of the page. */
        float y() {
            return y;
        }

        String text() {
            return text;
        }
    }

    static final class Row {
        private final List<Cell> cells;
        private final float y;
        private final boolean header;

        Row(List<Cell> cells, float y, boolean header) {
            this.cells = Collections.unmodifiableList(cells);
            this.y = y;
            this.header = header;
        }

        List<Cell> cells() {
            return cells;
        }

        float y() {
            return y;
        }

        boolean header() {
            return header;
        }
    }

    static final class Page {
        private final List<Row> rows;

        Page(List<Row> rows) {
            this.rows = Collections.unmodifiableList(rows);
        }

        List<Row> rows() {
            return rows;
        }
    }

    static final class Result {
        private final List<Page> pages;
        private final List<Float> columnStarts;
        private final String error;

        Result(List<Page> pages, List<Float> columnStarts, String error) {
            this.pages = Collections.unmodifiableList(pages);
            this.columnStarts = Collections.unmodifiableList(columnStarts);
            this.error = error;
        }

        void requireComplete() {
            if (error != null) throw new IllegalArgumentException(error);
        }

        List<Page> pages() {
            return pages;
        }

        /** Left edge of every column, for the header rule and vertical separators. */
        List<Float> columnStarts() {
            return columnStarts;
        }
    }

    private CsvLayout() {}

    /**
     * @param rows        table rows, first row is the header
     * @param metrics     text measurement used for widths and line height
     * @param usableWidth width of the page between the margins
     * @param usableHeight height of the page between the margins
     * @param padding     horizontal padding before each cell, in pixels
     * @param maxPages    page cap; extra rows are dropped and reported
     */
    static Result paginate(List<List<String>> rows, TextLayout.Metrics metrics, int usableWidth,
            int usableHeight, int padding, int maxPages) {
        if (rows == null || rows.isEmpty()) throw new IllegalArgumentException(AppText.t("Таблица пуста",
                "The table is empty"));
        if (maxPages < 1) throw new IllegalArgumentException(AppText.t("Лимит страниц должен быть > 0",
                "The page limit must be > 0"));
        int columns = rows.get(0).size();
        if (columns == 0) throw new IllegalArgumentException(AppText.t("В таблице нет колонок",
                "The table has no columns"));

        List<Float> widths = columnWidths(rows, metrics, usableWidth, padding);
        List<Float> starts = new ArrayList<>(columns);
        float x = 0;
        for (float w : widths) {
            starts.add(x);
            x += w + padding;
        }

        float lineHeight = metrics.lineHeight();
        float rowPadding = lineHeight * 0.25f;
        float headerRule = lineHeight * 0.15f;

        List<Page> pages = new ArrayList<>();
        List<Row> current = new ArrayList<>();
        float y = 0f;

        List<Cell> headerCells = layoutRow(rows.get(0), starts, widths, metrics, 0f);
        int headerLines = linesIn(rows.get(0), widths, metrics);
        float headerHeight = headerLines * lineHeight + rowPadding + headerRule;
        String error = headerHeight > usableHeight
                ? AppText.t("Заголовок таблицы не помещается на лист.",
                        "The table header does not fit on the page.")
                : null;

        current.add(new Row(headerCells, y, true));
        y += headerHeight;

        for (int r = 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            int lines = linesIn(row, widths, metrics);
            float height = lines * lineHeight + rowPadding;
            if (headerHeight + height > usableHeight && error == null) {
                error = AppText.t("Строка ", "Row ") + (r + 1)
                        + AppText.t(" не помещается на лист вместе с заголовком.",
                                " does not fit on the page with the header.");
            }
            if (y + height > usableHeight) {
                pages.add(new Page(current));
                if (pages.size() >= maxPages) {
                    return new Result(pages, starts, error != null ? error :
                            AppText.t("Таблица превышает лимит страниц (",
                                    "The table exceeds the page limit (") + maxPages
                                    + AppText.t("). Разделите её на части.",
                                            "). Split it into parts."));
                }
                current = new ArrayList<>();
                y = 0f;
                current.add(new Row(layoutRow(rows.get(0), starts, widths, metrics, y), y, true));
                y += headerHeight;
            }
            current.add(new Row(layoutRow(row, starts, widths, metrics, y), y, false));
            y += height;
        }
        if (!current.isEmpty()) pages.add(new Page(current));
        return new Result(pages, starts, error);
    }

    /** Content widths that fit the page; columns are scaled down proportionally when needed. */
    static List<Float> columnWidths(List<List<String>> rows, TextLayout.Metrics metrics, int usableWidth,
            int padding) {
        int columns = rows.get(0).size();
        float[] natural = new float[columns];
        for (List<String> row : rows) {
            for (int c = 0; c < columns && c < row.size(); c++) {
                natural[c] = Math.max(natural[c], metrics.width(row.get(c), 0, row.get(c).length()));
            }
        }
        float total = 0;
        for (float w : natural) total += w;
        float available = usableWidth - padding * columns;
        if (available <= 0) throw new IllegalArgumentException(AppText.t("Лист слишком мал для таблицы",
                "The page is too small for the table"));

        List<Float> widths = new ArrayList<>(columns);
        if (total <= available) {
            for (float w : natural) widths.add(Math.max(w, metrics.width("mmmm", 0, 4)));
            return widths;
        }
        float minWidth = metrics.width("mmmm", 0, 4);
        float[] scaled = new float[columns];
        float sum = 0;
        for (int i = 0; i < columns; i++) {
            scaled[i] = Math.max(minWidth, available * (natural[i] / total));
            sum += scaled[i];
        }
        if (sum > available) {
            // Minimum widths did not fit either: shrink everything proportionally so the table stays on the page.
            for (int i = 0; i < columns; i++) {
                scaled[i] = Math.max(1f, scaled[i] * available / sum);
            }
        }
        for (float w : scaled) widths.add(w);
        return widths;
    }

    private static List<Cell> layoutRow(List<String> row, List<Float> starts, List<Float> widths,
            TextLayout.Metrics metrics, float y) {
        List<Cell> cells = new ArrayList<>(row.size());
        for (int c = 0; c < row.size() && c < starts.size(); c++) {
            int limit = Math.max(1, widths.get(c).intValue());
            List<String> pieces = TextLayout.wrap(row.get(c), metrics, limit);
            float lineY = y;
            for (String piece : pieces) {
                cells.add(new Cell(starts.get(c), lineY, piece));
                lineY += metrics.lineHeight();
            }
        }
        return cells;
    }

    private static int linesIn(List<String> row, List<Float> widths, TextLayout.Metrics metrics) {
        int lines = 1;
        for (int c = 0; c < row.size() && c < widths.size(); c++) {
            int limit = Math.max(1, widths.get(c).intValue());
            lines = Math.max(lines, TextLayout.wrap(row.get(c), metrics, limit).size());
        }
        return lines;
    }

}
