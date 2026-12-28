// SPDX-License-Identifier: GPL-2.0-or-later
package org.m1132print;

/** Fixed 1-bit reference, independent of tone and threshold. Coordinates are page-relative. */
final class DiagnosticRamp {
    // Clustered dots: a complete tile has exactly 15 sites, yielding 16 coverages.
    private static final int[][] RANK = {
            {13, 7, 3, 5, 11},
            { 9, 1, 0, 2, 10},
            {14, 6, 4, 8, 12}
    };

    private DiagnosticRamp() {}

    static int top(PageGeometry g) {
        return g.printableY() + g.printableHeight() - 420;
    }

    static void apply(PageGeometry g, byte[] packed, int width, int height, int y0, int rows) {
        float scale = height / (float) g.height();
        int top = Math.round(top(g) * scale);
        int bottom = Math.round((top(g) + 240) * scale);
        if (y0 >= bottom || y0 + rows <= top) return;
        // Clear the 90 px side ticks; at 600 dpi each step spans 19 complete tiles.
        int left = Math.round((g.printableX() + 112) * scale);
        int right = Math.min(width, Math.round((g.printableX() + g.printableWidth() - 112) * scale));
        if (right <= left) return;
        int stride = (width + 7) / 8;
        int dot = Math.max(1, Math.round(3 * scale));
        for (int y = Math.max(top, y0); y < Math.min(bottom, y0 + rows); y++) {
            int[] ranks = RANK[(y - top) / dot % 3];
            for (int x = left; x < right; x++) {
                int step = (x - left) * 16 / (right - left);
                int offset = (y - y0) * stride + x / 8;
                int mask = 0x80 >> (x & 7);
                if (ranks[(x - left) / dot % 5] < 15 - step) packed[offset] |= mask;
                else packed[offset] &= ~mask;
            }
        }
    }
}
