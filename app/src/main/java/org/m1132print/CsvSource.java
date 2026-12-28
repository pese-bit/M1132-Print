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
 * A CSV/TSV table as printable pages: columns are measured and wrapped, and the header row is repeated on
 * every page.
 *
 * The table is decoded once (UTF-8/UTF-16), parsed by the pure {@link CsvParser} and laid out by
 * {@link CsvLayout}; this class only draws it with Android text APIs.
 */
final class CsvSource implements PageSource {
    private static final float TEXT_SIZE_PX = 8f * Rasterizer.DPI / 72f;
    private static final float LINE_SPACING = 1.35f;
    private static final float TABLE_MARGIN_MM = 12f;
    private static final int CELL_PADDING = 10;
    private static final int MAX_ROWS = 5000;
    private static final int MAX_COLUMNS = 20;

    private final File file;
    private final PageGeometry base;
    private PageLayout layoutSettings = PageLayout.DEFAULT;
    private PageGeometry geometry;
    private final ImportLimits limits;
    private CsvParser.Table table;
    private CsvLayout.Result layout;
    private final Paint paint = new Paint();
    private final Paint headerPaint = new Paint();
    private final float baselineOffset;
    private int currentPage = -1;

    CsvSource(File f, ImportLimits limits) throws IOException {
        this(f, limits, PageGeometry.A4_600);
    }

    CsvSource(File f, ImportLimits limits, PageGeometry geometry) throws IOException {
        file = f;
        this.base = geometry;
        this.limits = limits;
        this.geometry = layoutSettings.geometry(base);
        String text = TextEncoding.read(f, limits);
        if (text.isEmpty()) throw new IOException(AppText.t("Таблица пуста", "The table is empty"));

        paint.setTypeface(Typeface.MONOSPACE);
        paint.setTextSize(TEXT_SIZE_PX);
        paint.setAntiAlias(false);
        paint.setColor(Color.BLACK);
        headerPaint.set(paint);
        headerPaint.setFakeBoldText(true);
        baselineOffset = -paint.ascent();

        CsvParser.Table table;
        try {
            table = CsvParser.parse(text, MAX_ROWS, MAX_COLUMNS);
        } catch (IllegalArgumentException e) {
            throw new IOException(e.getMessage(), e);
        }
        this.table = table;
        layout = layoutTable(table);
    }

    /** Lays the table out for the current printable area; the header is repeated on every page. */
    private CsvLayout.Result layoutTable(CsvParser.Table table) {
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
        int marginX = geometry.mm(TABLE_MARGIN_MM);
        int marginY = geometry.mm(TABLE_MARGIN_MM);
        return CsvLayout.paginate(table.rows(), metrics, geometry.printableWidth() - 2 * marginX,
                geometry.printableHeight() - 2 * marginY, CELL_PADDING, limits.maxPages());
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
        this.layout = layoutTable(table);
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
        List<CsvLayout.Row> rows = layout.pages().get(currentPage).rows();
        float ruleY = -1;
        float firstDataY = -1;
        for (CsvLayout.Row row : rows) {
            if (row.header()) {
                ruleY = row.y();
            } else if (firstDataY < 0) {
                firstDataY = row.y();
            }
        }
        if (ruleY >= 0 && firstDataY > ruleY) {
            float y = firstDataY - (TEXT_SIZE_PX * LINE_SPACING) * 0.25f;
            if (y >= y0 && y <= y0 + band.getHeight()) {
                canvas.drawRect(geometry.printableX() + geometry.mm(TABLE_MARGIN_MM), y - y0,
                        geometry.printableX() + geometry.printableWidth() - geometry.mm(TABLE_MARGIN_MM),
                        y - y0 + 2, paint);
            }
        }
        for (CsvLayout.Row row : rows) {
            Paint p = row.header() ? headerPaint : paint;
            for (CsvLayout.Cell cell : row.cells()) {
                float baseline = geometry.printableY() + geometry.mm(TABLE_MARGIN_MM) + cell.y()
                        + baselineOffset;
                if (baseline < y0 || baseline - TEXT_SIZE_PX > y0 + band.getHeight()) continue;
                canvas.drawText(cell.text(),
                        geometry.printableX() + geometry.mm(TABLE_MARGIN_MM) + cell.x(), baseline - y0, p);
            }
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
        for (CsvLayout.Row row : layout.pages().get(index).rows()) {
            Paint p = row.header() ? headerPaint : paint;
            for (CsvLayout.Cell cell : row.cells()) {
                canvas.drawText(cell.text(),
                        geometry.printableX() + geometry.mm(TABLE_MARGIN_MM) + cell.x(),
                        geometry.printableY() + geometry.mm(TABLE_MARGIN_MM) + cell.y() + baselineOffset, p);
            }
        }
        return out;
    }

    @Override
    public void close() {
        file.delete();
    }
}
