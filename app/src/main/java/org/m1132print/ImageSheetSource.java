package org.m1132print;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import java.io.IOException;
import java.util.List;

/**
 * Presents several decoded images as N-up sheets: one {@link PageSource} page is one printed sheet with
 * 1, 2, 4 or 9 images. The same layout is used by the preview and by the printed raster.
 *
 * The images stay owned by their original document source: this wrapper never closes them and never deletes
 * their cache files.
 */
final class ImageSheetSource implements PageSource {
    private final List<ImageSource> images;
    private final int perSheet;
    private final PageGeometry base;
    private PageLayout layout;
    private PageGeometry geometry;
    private int currentSheet = -1;

    ImageSheetSource(List<ImageSource> images, int perSheet) {
        this(images, perSheet, PageGeometry.A4_600, PageLayout.DEFAULT);
    }

    ImageSheetSource(List<ImageSource> images, int perSheet, PageGeometry base, PageLayout layout) {
        if (images == null || images.isEmpty()) throw new IllegalArgumentException(AppText.t("Нет изображений",
                "No images"));
        if (!NUpLayout.isSupported(perSheet)) {
            throw new IllegalArgumentException(AppText.t("N-up поддерживает 1, 2, 4 или 9 страниц",
                    "N-up supports 1, 2, 4 or 9 pages"));
        }
        if (layout == null) throw new IllegalArgumentException(AppText.t("Не заданы параметры листа",
                "Page settings are not set"));
        this.images = images;
        this.perSheet = perSheet;
        this.base = base;
        this.layout = layout;
        this.geometry = layout.geometry(base);
    }

    @Override
    public synchronized void applyLayout(PageLayout layout) {
        if (layout == null) throw new IllegalArgumentException(AppText.t("Не заданы параметры листа",
                "Page settings are not set"));
        this.layout = layout;
        this.geometry = layout.geometry(base);
    }

    int perSheet() {
        return perSheet;
    }

    @Override
    public int pageCount() {
        return NUpLayout.sheetCount(images.size(), perSheet);
    }

    @Override
    public void beginPage(int index) throws IOException {
        if (index < 0 || index >= pageCount()) {
            throw new IOException(AppText.t("Нет листа ", "No sheet ") + (index + 1));
        }
        currentSheet = index;
    }

    @Override
    public void drawBand(Bitmap band, int y0) {
        if (currentSheet < 0) {
            throw new IllegalStateException("drawBand вызван без beginPage");
        }
        List<NUpLayout.Cell> cells = NUpLayout.cells(perSheet, geometry);
        Canvas canvas = new Canvas(band);
        canvas.translate(0, -y0);
        for (int slot = 0; slot < cells.size(); slot++) {
            int index = NUpLayout.pageAt(currentSheet, slot, perSheet, images.size());
            if (index < 0) break;
            images.get(index).drawInto(canvas, cells.get(slot));
        }
    }

    @Override
    public void endPage() {
        currentSheet = -1;
    }

    @Override
    public Bitmap preview(int index, int maxSide) {
        if (index < 0 || index >= pageCount()) {
            throw new IllegalArgumentException(AppText.t("Нет листа ", "No sheet ") + (index + 1));
        }
        float scale = maxSide / (float) geometry.height();
        Bitmap out = Bitmap.createBitmap(Math.max(1, Math.round(geometry.width() * scale)),
                Math.max(1, Math.round(geometry.height() * scale)), Bitmap.Config.ARGB_8888);
        out.eraseColor(Color.WHITE);
        Canvas canvas = new Canvas(out);
        canvas.scale(scale, scale);
        List<NUpLayout.Cell> cells = NUpLayout.cells(perSheet, geometry);
        for (int slot = 0; slot < cells.size(); slot++) {
            int imageIndex = NUpLayout.pageAt(index, slot, perSheet, images.size());
            if (imageIndex < 0) break;
            images.get(imageIndex).drawInto(canvas, cells.get(slot));
        }
        return out;
    }

    @Override
    public void close() {
        // The images belong to the document source that created them.
    }
}