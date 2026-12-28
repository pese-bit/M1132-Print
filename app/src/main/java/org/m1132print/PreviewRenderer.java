package org.m1132print;

import android.graphics.Bitmap;

/**
 * Turns a source preview into the image the printer will actually produce: the same binarization mode and
 * threshold as the job, applied at preview resolution. This is what makes the preview honest about grey and
 * colour areas instead of showing a smooth picture that prints almost white.
 */
final class PreviewRenderer {
    // A4 at 2688 px uses ~19.5 MiB. Keep a single mutable bitmap and bounded scratch space.
    static final int DOCUMENT_SIDE = 2688;
    static final int TEST_SIDE = 2048;
    private static final int BAND = 64; // multiple of the Bayer matrix period (4 rows)

    private PreviewRenderer() {}

    static Bitmap binarize(Bitmap source, Rasterizer.Mode mode, int threshold) {
        return binarize(source, mode, threshold, Tone.DEFAULT);
    }

    static Bitmap binarize(Bitmap source, Rasterizer.Mode mode, int threshold, Tone tone) {
        return binarize(source, mode, threshold, tone, null);
    }

    static Bitmap binarize(Bitmap source, Rasterizer.Mode mode, int threshold, Tone tone, PageSource page) {
        int w = source.getWidth();
        int h = source.getHeight();
        int[] argb = new int[w * Math.min(BAND, h)];
        Rasterizer r = new Rasterizer(mode, threshold, w, tone);
        byte[] packed = new byte[r.bytesPerLine() * Math.min(BAND, h)];
        r.startPage();
        for (int y = 0; y < h; y += BAND) {
            int rows = Math.min(BAND, h - y);
            source.getPixels(argb, 0, w, 0, y, w, rows);
            r.packRows(argb, rows, packed);
            if (page != null) page.overlayReference(packed, w, h, y, rows);
            Rasterizer.unpack(packed, w, rows, argb);
            source.setPixels(argb, 0, w, 0, y, w, rows);
        }
        return source;
    }
}
