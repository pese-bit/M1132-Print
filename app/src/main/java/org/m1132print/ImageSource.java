package org.m1132print;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import androidx.exifinterface.media.ExifInterface;
import java.io.File;
import java.io.IOException;
import java.util.List;

/**
 * A single image (JPEG, PNG, WebP, ...) as a one-page document. It is decoded once, capped at
 * its share of the decoded pixel budget, honours the EXIF orientation and is
 * fitted to the page like a PDF page, with the source pixels as units.
 */
final class ImageSource implements PageSource, ImagePages {
    private final File file;
    private final PageGeometry base;
    private PageLayout layout = PageLayout.DEFAULT;
    private PageGeometry geometry;
    private final Bitmap bmp;
    private final ExifTransform transform;
    private final float uprightW;
    private final float uprightH;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private Placement placement;

    ImageSource(File f) throws IOException {
        this(f, ImportLimits.defaults(), PageGeometry.A4_600);
    }

    ImageSource(File f, ImportLimits limits) throws IOException {
        this(f, limits, PageGeometry.A4_600);
    }

    ImageSource(File f, ImportLimits limits, PageGeometry geometry) throws IOException {
        file = f;
        this.base = geometry;
        this.geometry = layout.geometry(base);
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        if (o.outWidth <= 0 || o.outHeight <= 0) throw new IOException(AppText.t("Не удалось прочитать изображение",
                    "Could not read the image"));

        o.inJustDecodeBounds = false;
        o.inSampleSize = limits.imageSample(o.outWidth, o.outHeight);
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
        if (b == null) throw new IOException(AppText.t("Не удалось открыть изображение.", "Could not open the image."));
        if ((long) b.getWidth() * b.getHeight() > limits.maxDecodedPixels()) {
            b.recycle();
            throw new IOException(AppText.t("Изображение слишком большое: превышен допустимый размер в пикселях.",
                    "The image is too large: the allowed pixel limit was exceeded."));
        }
        bmp = b;

        int orientation = ExifInterface.ORIENTATION_NORMAL;
        try {
            orientation = new ExifInterface(f.getPath())
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (IOException ignored) {
            // no EXIF (PNG, ...) is normal
        }
        transform = ExifTransform.of(orientation);
        uprightW = transform.uprightWidth(bmp.getWidth(), bmp.getHeight());
        uprightH = transform.uprightHeight(bmp.getWidth(), bmp.getHeight());
    }

    /**
     * Source pixels -> upright image coordinates: rotate clockwise, then mirror horizontally (see
     * {@link ExifTransform}). The final translation comes from the mapped corners, so every one of the eight
     * EXIF cases lands in [0, uprightW] × [0, uprightH] without hand-written offsets.
     */
    private Matrix upright() {
        Matrix m = new Matrix();
        if (transform.rotation() != 0) m.postRotate(transform.rotation());
        if (transform.mirror()) m.postScale(-1, 1);
        if (transform == ExifTransform.NORMAL) return m;

        int w = bmp.getWidth();
        int h = bmp.getHeight();
        float[] corners = {0, 0, w, 0, 0, h, w, h};
        m.mapPoints(corners);
        float minX = Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        for (int i = 0; i < corners.length; i += 2) {
            minX = Math.min(minX, corners[i]);
            minY = Math.min(minY, corners[i + 1]);
        }
        m.postTranslate(-minX, -minY);
        return m;
    }

    @Override
    public int pageCount() {
        return 1;
    }

    @Override
    public synchronized void beginPage(int index) {
        placement = layout.place(uprightW, uprightH, geometry, 1f);
    }

    @Override
    public synchronized void drawBand(Bitmap band, int y0) {
        Canvas canvas = new Canvas(band);
        int save = canvas.save();
        canvas.translate(0, -y0);
        clipToPrintable(canvas);
        Matrix m = upright();
        if (placement.rotated) {
            m.postRotate(90);
            m.postTranslate(uprightH, 0);
        }
        m.postScale(placement.scale, placement.scale);
        m.postTranslate(placement.dx + geometry.printableX(), placement.dy + geometry.printableY());
        canvas.drawBitmap(bmp, m, paint);
        canvas.restoreToCount(save);
    }

    /** Content outside the printable area never reaches paper: foo2xqx crops it, the preview must too. */
    private void clipToPrintable(Canvas canvas) {
        canvas.clipRect(geometry.printableX(), geometry.printableY(),
                geometry.printableX() + geometry.printableWidth(),
                geometry.printableY() + geometry.printableHeight());
    }

    @Override
    public synchronized void applyLayout(PageLayout layout) {
        if (layout == null) throw new IllegalArgumentException(AppText.t("Не заданы параметры листа", "Page settings are not set"));
        this.layout = layout;
        this.geometry = layout.geometry(base);
    }

    synchronized PageGeometry baseGeometry() {
        return base;
    }

    @Override
    public void endPage() {
        // nothing is held open per page
    }

    @Override
    public synchronized Bitmap preview(int index, int maxSide) {
        // The preview is the whole sheet, not just the picture: the same margins as the printed raster.
        float pageScale = maxSide / (float) geometry.height();
        Bitmap out = Bitmap.createBitmap(Math.max(1, Math.round(geometry.width() * pageScale)),
                Math.max(1, Math.round(geometry.height() * pageScale)), Bitmap.Config.ARGB_8888);
        out.eraseColor(Color.WHITE);
        Placement pl = layout.place(uprightW, uprightH, geometry, 1f);
        Canvas canvas = new Canvas(out);
        canvas.scale(pageScale, pageScale);
        clipToPrintable(canvas);
        Matrix m = upright();
        if (pl.rotated) {
            m.postRotate(90);
            m.postTranslate(uprightH, 0);
        }
        m.postScale(pl.scale, pl.scale);
        m.postTranslate(pl.dx + geometry.printableX(), pl.dy + geometry.printableY());
        canvas.drawBitmap(bmp, m, paint);
        return out;
    }

    /**
     * Draws the upright image fitted into a cell of the sheet (in page pixels). The cell is part of the page
     * raster, so the band translation is applied by the caller through the canvas.
     */
    synchronized void drawInto(Canvas canvas, NUpLayout.Cell cell) {
        Placement p = Placement.fitNoRotate(uprightW, uprightH, cell.width, cell.height);
        Matrix m = upright();
        m.postScale(p.scale, p.scale);
        m.postTranslate(cell.x + p.dx, cell.y + p.dy);
        canvas.drawBitmap(bmp, m, paint);
    }

    @Override
    public List<ImageSource> imagePages() {
        return java.util.Collections.singletonList(this);
    }

    @Override
    public synchronized void close() {
        bmp.recycle();
        file.delete();
    }
}
