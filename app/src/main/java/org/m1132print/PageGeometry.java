package org.m1132print;

/**
 * Sheet geometry: full page raster size, printable bounds and resolution.
 *
 * The printable bounds are the same numbers the driver passes to foo2xqx (-u88x84 -l88x84). Content is
 * placed inside those bounds, so the preview shows the real margins and the driver's crop removes only empty
 * space.
 *
 * Pure Java on purpose: covered by host tests.
 */
final class PageGeometry {
    /** A4 at 600×600 dpi for the confirmed M1132 profile. */
    static final PageGeometry A4_600 = new PageGeometry(4960, 7016, 88, 84, 88, 84, 600);

    private final int width;
    private final int height;
    private final int left;
    private final int top;
    private final int right;
    private final int bottom;
    private final int dpi;

    PageGeometry(int width, int height, int left, int top, int right, int bottom, int dpi) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Некорректный размер листа");
        if (left < 0 || top < 0 || right < 0 || bottom < 0) {
            throw new IllegalArgumentException("Отрицательные поля");
        }
        if (left + right >= width || top + bottom >= height) {
            throw new IllegalArgumentException("Поля не оставляют места для печати");
        }
        if (dpi <= 0) throw new IllegalArgumentException("Некорректное разрешение");
        this.width = width;
        this.height = height;
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        this.dpi = dpi;
    }

    int width() {
        return width;
    }

    int height() {
        return height;
    }

    int left() {
        return left;
    }

    int top() {
        return top;
    }

    int printableX() {
        return left;
    }

    int printableY() {
        return top;
    }

    int printableWidth() {
        return width - left - right;
    }

    int printableHeight() {
        return height - top - bottom;
    }

    int dpi() {
        return dpi;
    }

    /**
     * A smaller printable area: user margins are added to the hardware unprintable area, never subtracted.
     *
     * @throws IllegalArgumentException when the result leaves no room to print
     */
    PageGeometry inset(int additionalLeft, int additionalTop, int additionalRight, int additionalBottom) {
        if (additionalLeft < 0 || additionalTop < 0 || additionalRight < 0 || additionalBottom < 0) {
            throw new IllegalArgumentException("Отрицательные поля");
        }
        return new PageGeometry(width, height, left + additionalLeft, top + additionalTop,
                right + additionalRight, bottom + additionalBottom, dpi);
    }

    /** Millimetres to page pixels at this resolution. */
    int mm(float millimetres) {
        return Math.round(millimetres * dpi / 25.4f);
    }
}