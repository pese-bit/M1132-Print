package org.m1132print;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.IOException;

/**
 * PDF through the framework PdfRenderer. Page size is in points (1/72 inch), so the Matrix handed to
 * render() maps points to page pixels: Placement.scale already includes the 600/72 factor.
 * PdfRenderer is not thread-safe and keeps one page open at a time, hence the synchronized methods.
 */
final class PdfSource implements PageSource {
    private final File file;
    private final PageGeometry base;
    private PageLayout layout = PageLayout.DEFAULT;
    private PageGeometry geometry;
    private final ParcelFileDescriptor pfd;
    private final PdfRenderer renderer;
    private PdfRenderer.Page page;
    private Placement placement;
    private final Paint marginPaint = new Paint();

    PdfSource(File f) throws IOException {
        this(f, PageGeometry.A4_600);
    }

    PdfSource(File f, PageGeometry geometry) throws IOException {
        file = f;
        this.base = geometry;
        this.geometry = layout.geometry(base);
        marginPaint.setColor(Color.WHITE);
        marginPaint.setStyle(Paint.Style.FILL);
        pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
        PdfRenderer r;
        try {
            r = new PdfRenderer(pfd);
        } catch (IOException | RuntimeException e) {
            pfd.close();
            throw e;
        }
        renderer = r;
        if (renderer.getPageCount() < 1) {
            close();
            throw new IOException(AppText.t("В PDF нет страниц", "The PDF has no pages"));
        }
    }

    @Override
    public int pageCount() {
        return renderer.getPageCount();
    }

    @Override
    public synchronized void beginPage(int index) {
        endPage();
        page = renderer.openPage(index);
        placement = layout.place(page.getWidth(), page.getHeight(), geometry, geometry.dpi() / 72f);
    }

    @Override
    public synchronized void drawBand(Bitmap band, int y0) {
        Matrix m = new Matrix();
        if (placement.rotated) {
            m.postRotate(90);
            m.postTranslate(page.getHeight(), 0);
        }
        m.postScale(placement.scale, placement.scale);
        m.postTranslate(placement.dx + geometry.printableX(), placement.dy + geometry.printableY() - y0);
        // PdfRenderer renders straight into the band, so the printable clip is applied by masking the
        // hardware margins afterwards. foo2xqx crops the same area, so the preview and paper agree.
        page.render(band, null, m, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
        maskBand(band, y0);
    }

    /** Clears the part of this band that lies outside the printable area. */
    private void maskBand(Bitmap band, int y0) {
        int h = band.getHeight();
        int px = geometry.printableX();
        int py = geometry.printableY();
        int pw = geometry.printableWidth();
        int ph = geometry.printableHeight();
        int top = Math.max(0, py - y0);
        int bottom = Math.min(h, py + ph - y0);
        if (top <= 0 && bottom >= h) return;
        Canvas c = new Canvas(band);
        if (top > 0) c.drawRect(0, 0, band.getWidth(), top, marginPaint);
        if (bottom < h) c.drawRect(0, bottom, band.getWidth(), h, marginPaint);
        if (bottom > top) {
            if (px > 0) c.drawRect(0, top, px, bottom, marginPaint);
            if (px + pw < band.getWidth()) c.drawRect(px + pw, top, band.getWidth(), bottom, marginPaint);
        }
    }

    @Override
    public synchronized void endPage() {
        if (page != null) {
            page.close();
            page = null;
        }
    }

    @Override
    public synchronized void applyLayout(PageLayout layout) {
        if (layout == null) throw new IllegalArgumentException(AppText.t("Не заданы параметры листа", "Page settings are not set"));
        this.layout = layout;
        this.geometry = layout.geometry(base);
    }

    @Override
    public synchronized Bitmap preview(int index, int maxSide) {
        endPage();
        PdfRenderer.Page p = renderer.openPage(index);
        try {
            // Same placement as the printed raster, only scaled down: margins and rotation must match.
            float s = maxSide / (float) geometry.height();
            Bitmap b = Bitmap.createBitmap(Math.max(1, Math.round(geometry.width() * s)),
                    Math.max(1, Math.round(geometry.height() * s)), Bitmap.Config.ARGB_8888);
            b.eraseColor(Color.WHITE);
            Placement pl = layout.place(p.getWidth(), p.getHeight(), geometry, geometry.dpi() / 72f);
            Matrix m = new Matrix();
            if (pl.rotated) {
                m.postRotate(90);
                m.postTranslate(p.getHeight(), 0);
            }
            m.postScale(pl.scale * s, pl.scale * s);
            m.postTranslate((pl.dx + geometry.printableX()) * s, (pl.dy + geometry.printableY()) * s);
            p.render(b, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            maskMargins(b, s);
            return b;
        } finally {
            p.close();
        }
    }

    /** Clears everything outside the printable area of a downscaled preview bitmap. */
    private void maskMargins(Bitmap b, float scale) {
        int left = Math.round(geometry.printableX() * scale);
        int top = Math.round(geometry.printableY() * scale);
        int right = Math.round((geometry.printableX() + geometry.printableWidth()) * scale);
        int bottom = Math.round((geometry.printableY() + geometry.printableHeight()) * scale);
        Canvas c = new Canvas(b);
        c.drawRect(0, 0, b.getWidth(), top, marginPaint);
        c.drawRect(0, bottom, b.getWidth(), b.getHeight(), marginPaint);
        c.drawRect(0, top, left, bottom, marginPaint);
        c.drawRect(right, top, b.getWidth(), bottom, marginPaint);
    }

    @Override
    public synchronized void close() {
        endPage();
        try {
            renderer.close();
        } catch (RuntimeException ignored) {
            // already closed
        }
        try {
            pfd.close();
        } catch (IOException ignored) {
            // nothing to do
        }
        file.delete();
    }
}
