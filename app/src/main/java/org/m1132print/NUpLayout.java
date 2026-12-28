package org.m1132print;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Grid of cells on one sheet for N-up printing: 1, 2, 4 or 9 pages per sheet.
 *
 * Cells are laid out row-major (left to right, top to bottom) inside the printable area, with a fixed gap
 * between them. The same layout is used by the preview and by the printed raster, so page order cannot
 * diverge between what the user sees and what comes out of the printer.
 *
 * Pure Java on purpose: the geometry is covered by host tests.
 */
final class NUpLayout {
    /** Clip of the printable area, taken from the same constants the driver arguments use. */
    static final int MARGIN_X = Rasterizer.CLIP_X;
    static final int MARGIN_Y = Rasterizer.CLIP_Y;
    static final int GAP = 40;

    static final class Cell {
        final int x;
        final int y;
        final int width;
        final int height;

        Cell(int x, int y, int width, int height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }
    }

    private NUpLayout() {}

    static boolean isSupported(int perSheet) {
        return perSheet == 1 || perSheet == 2 || perSheet == 4 || perSheet == 9;
    }

    /**
     * @throws IllegalArgumentException for anything but 1, 2, 4 or 9, or when the sheet is too small
     */
    static List<Cell> cells(int perSheet, int pageWidth, int pageHeight) {
        return cells(perSheet, MARGIN_X, MARGIN_Y, pageWidth - 2 * MARGIN_X, pageHeight - 2 * MARGIN_Y);
    }

    /**
     * Cells inside the printable area of the given geometry, so user margins move the cells with it.
     */
    static List<Cell> cells(int perSheet, PageGeometry geometry) {
        if (geometry == null) throw new IllegalArgumentException("Не задана геометрия листа");
        return cells(perSheet, geometry.printableX(), geometry.printableY(), geometry.printableWidth(),
                geometry.printableHeight());
    }

    private static List<Cell> cells(int perSheet, int marginX, int marginY, int areaW, int areaH) {
        if (!isSupported(perSheet)) {
            throw new IllegalArgumentException("N-up поддерживает 1, 2, 4 или 9 страниц, получено " + perSheet);
        }
        int columns = perSheet == 1 ? 1 : perSheet == 2 ? 1 : perSheet == 4 ? 2 : 3;
        int rows = perSheet == 1 ? 1 : perSheet == 2 ? 2 : perSheet == 4 ? 2 : 3;

        int usableW = areaW - GAP * (columns - 1);
        int usableH = areaH - GAP * (rows - 1);
        if (usableW <= 0 || usableH <= 0) {
            throw new IllegalArgumentException("Лист слишком мал для " + perSheet + "-up");
        }
        int cellW = usableW / columns;
        int cellH = usableH / rows;
        if (cellW <= 0 || cellH <= 0) {
            throw new IllegalArgumentException("Лист слишком мал для " + perSheet + "-up");
        }

        List<Cell> cells = new ArrayList<>(perSheet);
        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < columns; col++) {
                int x = marginX + col * (cellW + GAP);
                int y = marginY + row * (cellH + GAP);
                cells.add(new Cell(x, y, cellW, cellH));
            }
        }
        return Collections.unmodifiableList(cells);
    }

    /**
     * Document page shown in {@code slot} (0-based) of {@code sheet}, or -1 when that slot stays empty.
     * The last sheet is usually partially filled.
     */
    static int pageAt(int sheet, int slot, int perSheet, int pageCount) {
        if (sheet < 0 || slot < 0 || slot >= perSheet) {
            throw new IllegalArgumentException("Некорректная ячейка листа");
        }
        int index = sheet * perSheet + slot;
        return index < pageCount ? index : -1;
    }

    /** Number of pages on {@code sheet}; the last sheet may be partial. */
    static int slotsOnSheet(int sheet, int perSheet, int pageCount) {
        int filled = 0;
        for (int slot = 0; slot < perSheet; slot++) {
            if (pageAt(sheet, slot, perSheet, pageCount) >= 0) filled++;
        }
        return filled;
    }

    /** Number of sheets needed for {@code pages} pages at {@code perSheet} pages per sheet. */
    static int sheetCount(int pages, int perSheet) {
        if (!isSupported(perSheet)) {
            throw new IllegalArgumentException("N-up поддерживает 1, 2, 4 или 9 страниц, получено " + perSheet);
        }
        if (pages <= 0) throw new IllegalArgumentException("Нет страниц");
        return (pages + perSheet - 1) / perSheet;
    }
}