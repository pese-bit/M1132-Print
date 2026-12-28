package org.m1132print;

import android.graphics.Bitmap;
import java.io.Closeable;
import java.io.IOException;

/** A printable document: a PDF or a single image, rendered onto the A4 / 600 dpi page raster in bands. */
interface PageSource extends Closeable {
    int pageCount();

    /** Reject incomplete pagination before accepting an import or starting a print job. */
    default void requireComplete() {}

    /** Opens page {@code index} (0-based) for rendering. Only one page is open at a time. */
    void beginPage(int index) throws IOException;

    /**
     * Draws the open page into {@code band}: Rasterizer.PAGE_W pixels wide, already filled with white,
     * where band row 0 is page row {@code y0}.
     */
    void drawBand(Bitmap band, int y0);

    /** Optional diagnostic marks in the final monochrome band, after user tone adjustments. */
    default void overlayReference(byte[] packed, int width, int height, int y0, int rows) {}

    void endPage();

    /**
     * Applies page setup (extra margins, content rotation and fit mode) to the whole document.
     *
     * Called on the document outside a running job, before the preview and the print job. Sources that
     * re-flow their content (text, CSV) may redo their pagination here.
     */
    void applyLayout(PageLayout layout);

    /** A fresh mutable white-backed preview, long side at most {@code maxSide}. Caller may edit in place. */
    Bitmap preview(int index, int maxSide) throws IOException;
}
