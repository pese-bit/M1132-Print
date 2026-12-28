package org.m1132print;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;

/**
 * One-page diagnostic sheet, independent of any user document.
 *
 * It exercises the same raster path as a normal job (printable area, tone, dithering, PBM bands) and shows
 * the settings that produced it. The printable box, corner marks and ticks every 512 rows make it possible to
 * judge margins, rotation and band seams on paper without printing anyone's content.
 *
 * The page carries no document names or paths; the caller passes only version, device and page-setup text.
 */
final class TestPageSource implements PageSource {
    private static final float TITLE_PX = 14f * Rasterizer.DPI / 72f;
    private static final float BODY_PX = 9f * Rasterizer.DPI / 72f;
    private static final int LINE_STEP = 92;

    private final PageGeometry geometry;
    private final String[] lines;
    private final String footer;
    private final Paint paint = new Paint();
    private final Paint titlePaint = new Paint();

    /**
     * @param lines  short lines printed under the title (version, device, page setup, time…)
     * @param footer one line under the patterns, e.g. the dither mode and tone
     */
    TestPageSource(PageGeometry geometry, String[] lines, String footer) {
        if (geometry == null) {
            throw new IllegalArgumentException(AppText.t("Не задана геометрия листа",
                    "Page geometry is not set"));
        }
        this.geometry = geometry;
        this.lines = lines == null ? new String[0] : lines.clone();
        this.footer = footer == null ? "" : footer;
        paint.setTypeface(Typeface.MONOSPACE);
        paint.setTextSize(BODY_PX);
        paint.setAntiAlias(false);
        paint.setColor(Color.BLACK);
        titlePaint.set(paint);
        titlePaint.setTextSize(TITLE_PX);
        titlePaint.setFakeBoldText(true);
    }

    @Override
    public int pageCount() {
        return 1;
    }

    @Override
    public void beginPage(int index) {
        if (index != 0) {
            throw new IllegalArgumentException(AppText.t("Тестовая страница одна",
                    "There is only one test page"));
        }
    }

    @Override
    public void drawBand(Bitmap band, int y0) {
        Canvas canvas = new Canvas(band);
        canvas.translate(0, -y0);
        drawContent(canvas);
    }

    @Override
    public void endPage() {
        // nothing held open
    }

    @Override
    public void applyLayout(PageLayout layout) {
        // The diagnostic sheet always uses the profile geometry: user margins would make the printable-box
        // test meaningless.
    }

    @Override
    public Bitmap preview(int index, int maxSide) {
        if (index != 0) {
            throw new IllegalArgumentException(AppText.t("Тестовая страница одна",
                    "There is only one test page"));
        }
        float scale = maxSide / (float) geometry.height();
        Bitmap out = Bitmap.createBitmap(Math.max(1, Math.round(geometry.width() * scale)),
                Math.max(1, Math.round(geometry.height() * scale)), Bitmap.Config.ARGB_8888);
        out.eraseColor(Color.WHITE);
        Canvas canvas = new Canvas(out);
        canvas.scale(scale, scale);
        drawContent(canvas);
        return out;
    }

    @Override
    public void close() {
        // no files or native resources
    }

    private void drawContent(Canvas c) {
        int px = geometry.printableX();
        int py = geometry.printableY();
        int pw = geometry.printableWidth();
        int ph = geometry.printableHeight();

        c.drawText(AppText.t("M1132 OTG Print — тестовая страница",
                "M1132 OTG Print — test page"), px + 40, py + 120, titlePaint);
        int y = py + 240;
        for (String line : lines) {
            c.drawText(line, px + 40, y, paint);
            y += LINE_STEP;
        }

        // Printable box: the outer edge must line up with the driver's -u/-l clip.
        Paint stroke = paint;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(10);
        c.drawRect(px + 5, py + 5, px + pw - 5, py + ph - 5, stroke);
        stroke.setStyle(Paint.Style.FILL);

        cornerMarks(c, px, py, pw, ph);
        bandTicks(c, px, py, pw, ph);
        resolutionTarget(c, px + 60, py + 1500);

        int rampY = DiagnosticRamp.top(geometry);
        c.drawText(AppText.t("Серая шкала 0…255 (16 ступеней, без коррекции тона)",
                "Greyscale 0…255 (16 steps, no tone correction)"), px + 112, rampY - 24, paint);

        int checkX = px + pw - 520;
        int checkY = rampY - 200;               // above the ramp, strictly inside the printable box
        drawCheckerboard(c, checkX, checkY, 400, 160, 20);
        c.drawText(AppText.t("Шахматка 20 пикселей", "Checkerboard 20 pixels"),
                checkX, checkY - 24, paint);

        if (!footer.isEmpty()) {
            c.drawText(footer, px + 40, py + ph - 80, paint);
        }
    }

    private void cornerMarks(Canvas c, int px, int py, int pw, int ph) {
        int arm = 90;
        c.drawLine(px, py, px + arm, py, paint);
        c.drawLine(px, py, px, py + arm, paint);
        c.drawLine(px + pw, py, px + pw - arm, py, paint);
        c.drawLine(px + pw, py, px + pw, py + arm, paint);
        c.drawLine(px, py + ph, px + arm, py + ph, paint);
        c.drawLine(px, py + ph, px, py + ph - arm, paint);
        c.drawLine(px + pw, py + ph, px + pw - arm, py + ph, paint);
        c.drawLine(px + pw, py + ph, px + pw, py + ph - arm, paint);
        int cx = px + pw / 2;
        int cy = py + ph / 2;
        c.drawLine(cx - 60, cy, cx + 60, cy, paint);
        c.drawLine(cx, cy - 60, cx, cy + 60, paint);
    }

    /** Ticks at the 512-row band boundaries: a seam in the pattern would show up here. */
    private void bandTicks(Canvas c, int px, int py, int pw, int ph) {
        for (int row = Rasterizer.BAND_H; row < ph; row += Rasterizer.BAND_H) {
            int y = py + row;
            c.drawLine(px + 6, y, px + 90, y, paint);
            c.drawLine(px + pw - 90, y, px + pw - 6, y, paint);
        }
    }

    /**
     * Solid fill and line pairs of 1–4 px: enough to judge toner density and whether thin lines survive the
     * raster and the printer's halftone.
     */
    private void resolutionTarget(Canvas c, int x, int y) {
        c.drawText(AppText.t("Плотность и линии 1–4 пикселя",
                "Density and 1–4 pixel lines"), x, y - 40, paint);
        Paint solid = new Paint();
        solid.setColor(Color.BLACK);
        solid.setStyle(Paint.Style.FILL);
        c.drawRect(x, y, x + 420, y + 300, solid);
        int lineX = x + 520;
        for (int width = 1; width <= 4; width++) {
            Paint p = new Paint();
            p.setColor(Color.BLACK);
            p.setStrokeWidth(width);
            for (int i = 0; i < 4; i++) {
                int lx = lineX + i * 90;
                c.drawLine(lx, y, lx, y + 300, p);
            }
            lineX += 420;
        }
    }

    @Override
    public void overlayReference(byte[] packed, int width, int height, int y0, int rows) {
        DiagnosticRamp.apply(geometry, packed, width, height, y0, rows);
    }

    private void drawCheckerboard(Canvas c, int x, int y, int width, int height, int cell) {
        Paint black = new Paint();
        black.setColor(Color.BLACK);
        black.setStyle(Paint.Style.FILL);
        for (int row = 0; row * cell < height; row++) {
            for (int col = 0; col * cell < width; col++) {
                if (((row + col) & 1) == 0) {
                    c.drawRect(x + col * cell, y + row * cell,
                            Math.min(x + (col + 1) * cell, x + width),
                            Math.min(y + (row + 1) * cell, y + height), black);
                }
            }
        }
    }
}
