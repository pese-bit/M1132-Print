package org.m1132print;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import java.io.File;
import java.io.IOException;
import java.util.List;

/**
 * A plain-text document as printable pages.
 *
 * The text is decoded once (UTF-8/UTF-16, no code-page guessing), laid out by the pure {@link TextLayout}
 * and rendered with a monospace face. Anti-aliasing is off on purpose: the rasterizer thresholds the image,
 * and crisp glyph edges at 600 dpi look better than grey fringes that may fall below the threshold.
 */
final class TextSource implements PageSource {
    /** 10 pt at 600 dpi, the same physical size a text editor would print. */
    private static final float TEXT_SIZE_PX = 10f * Rasterizer.DPI / 72f;
    private static final float LINE_SPACING = 1.4f;
    private static final int TAB_STOPS = 4;
    private static final float TEXT_MARGIN_MM = 12f;

    private final File file;
    private final PageGeometry base;
    private PageLayout layoutSettings = PageLayout.DEFAULT;
    private PageGeometry geometry;
    private final ImportLimits limits;
    private final String text;
    private TextLayout.Result layout;
    private final Paint paint = new Paint();
    private final float baselineOffset;
    private int currentPage = -1;

    TextSource(File f, ImportLimits limits) throws IOException {
        this(f, limits, PageGeometry.A4_600);
    }

    TextSource(File f, ImportLimits limits, PageGeometry geometry) throws IOException {
        file = f;
        this.base = geometry;
        this.limits = limits;
        this.geometry = layoutSettings.geometry(base);
        text = TextEncoding.read(f, limits);
        if (text.isEmpty()) throw new IOException(AppText.t("Текстовый файл пуст", "The text file is empty"));

        paint.setTypeface(Typeface.MONOSPACE);
        paint.setTextSize(TEXT_SIZE_PX);
        paint.setAntiAlias(false);
        paint.setColor(Color.BLACK);
        baselineOffset = -paint.ascent();
        layout = paginate();
    }

    /** Re-flows the text for the current printable area. */
    private TextLayout.Result paginate() {
        final Paint measure = paint;
        TextLayout.Metrics metrics = new TextLayout.Metrics() {
            @Override
            public float width(String s, int start, int end) {
                return measure.measureText(s, start, end);
            }

            @Override
            public float lineHeight() {
                return TEXT_SIZE_PX * LINE_SPACING;
            }
        };
        return TextLayout.paginate(text, metrics, geometry.printableWidth(), geometry.printableHeight(),
                geometry.mm(TEXT_MARGIN_MM), geometry.mm(TEXT_MARGIN_MM), TAB_STOPS, limits.maxPages());
    }

    @Override
    public synchronized void requireComplete() {
        layout.requireComplete();
    }

    @Override
    public int pageCount() {
        return layout.pages().size();
    }

    @Override
    public synchronized void applyLayout(PageLayout layout) {
        if (layout == null) throw new IllegalArgumentException(AppText.t("Не заданы параметры листа",
                "Page settings are not set"));
        layoutSettings = layout;
        geometry = layout.geometry(base);
        currentPage = -1;
        this.layout = paginate();
    }

    @Override
    public void beginPage(int index) {
        if (index < 0 || index >= pageCount()) throw new IllegalArgumentException(AppText.t("Нет страницы ", "No page ") + index);
        currentPage = index;
    }

    @Override
    public void drawBand(Bitmap band, int y0) {
        if (currentPage < 0) throw new IllegalStateException("drawBand вызван без beginPage");
        Canvas canvas = new Canvas(band);
        List<TextLayout.Line> lines = layout.pages().get(currentPage).lines();
        for (TextLayout.Line line : lines) {
            float top = line.y();
            if (top + TEXT_SIZE_PX * LINE_SPACING < y0) continue;
            if (top > y0 + band.getHeight()) break;
            canvas.drawText(line.text(), line.x() + geometry.printableX(),
                    top + baselineOffset + geometry.printableY() - y0, paint);
        }
    }

    @Override
    public void endPage() {
        currentPage = -1;
    }

    @Override
    public Bitmap preview(int index, int maxSide) {
        float scale = maxSide / (float) geometry.height();
        Bitmap out = Bitmap.createBitmap(Math.max(1, Math.round(geometry.width() * scale)),
                Math.max(1, Math.round(geometry.height() * scale)), Bitmap.Config.ARGB_8888);
        out.eraseColor(Color.WHITE);
        Canvas canvas = new Canvas(out);
        canvas.scale(scale, scale);
        for (TextLayout.Line line : layout.pages().get(index).lines()) {
            canvas.drawText(line.text(), line.x() + geometry.printableX(),
                    line.y() + baselineOffset + geometry.printableY(), paint);
        }
        return out;
    }

    @Override
    public void close() {
        file.delete();
    }
}
