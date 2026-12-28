package org.m1132print;

/**
 * Where a piece of content (a PDF page in points, or an image in pixels) lands on the page raster:
 * scaled and centred, optionally turned by 90 degrees. Pure math, no Android.
 *
 * The scale is chosen by {@link PageLayout.Fit}: FIT shows the whole content, FILL covers the whole box
 * (content may be cropped by the printable area) and ACTUAL keeps source units at their natural size.
 *
 * Mapping from content coordinates (x right, y down, origin top-left) to page pixels:
 *   if rotated:  (x, y) -> (contentH - y, x)      // 90 degrees clockwise
 *   then         p = scale * p + (dx, dy)
 */
final class Placement {
    final boolean rotated;
    final float scale;
    final float dx;
    final float dy;
    final float contentH;

    private Placement(boolean rotated, float scale, float dx, float dy, float contentH) {
        this.rotated = rotated;
        this.scale = scale;
        this.dx = dx;
        this.dy = dy;
        this.contentH = contentH;
    }

    static Placement fit(float cw, float ch, int pageW, int pageH) {
        if (cw <= 0 || ch <= 0) throw new IllegalArgumentException("empty content");
        boolean rot = (cw > ch) != (pageW > pageH);       // landscape content on a portrait page, or vice versa
        return place(cw, ch, pageW, pageH, rot, PageLayout.Fit.FIT, 1f);
    }

    /**
     * Placement with an explicit rotation decision and fit mode.
     *
     * @param rotated      turn the content 90 degrees clockwise before scaling
     * @param fit          FIT keeps everything visible, FILL covers the box, ACTUAL uses {@code naturalScale}
     * @param naturalScale content unit to raster pixel factor used by ACTUAL (1 for images, dpi/72 for PDF)
     */
    static Placement place(float cw, float ch, int pageW, int pageH, boolean rotated, PageLayout.Fit fit,
            float naturalScale) {
        if (cw <= 0 || ch <= 0) throw new IllegalArgumentException("empty content");
        if (fit == null) throw new IllegalArgumentException("empty fit mode");
        if (!(naturalScale > 0) || Float.isInfinite(naturalScale) || Float.isNaN(naturalScale)) {
            throw new IllegalArgumentException("naturalScale must be positive");
        }
        float w = rotated ? ch : cw;
        float h = rotated ? cw : ch;
        float s;
        switch (fit) {
            case FILL:
                s = Math.max(pageW / w, pageH / h);
                break;
            case ACTUAL:
                s = naturalScale;
                break;
            default:
                s = Math.min(pageW / w, pageH / h);
        }
        return new Placement(rotated, s, (pageW - w * s) / 2f, (pageH - h * s) / 2f, ch);
    }

    /** Fits content into a fixed box without rotating it; used for N-up cells. */
    static Placement fitNoRotate(float cw, float ch, int boxW, int boxH) {
        if (cw <= 0 || ch <= 0) throw new IllegalArgumentException("empty content");
        float s = Math.min(boxW / cw, boxH / ch);
        return new Placement(false, s, (boxW - cw * s) / 2f, (boxH - ch * s) / 2f, ch);
    }

    /** Same mapping as the Android Matrix built in the page sources; used by tests. */
    float[] map(float x, float y) {
        float px = x;
        float py = y;
        if (rotated) {
            px = contentH - y;
            py = x;
        }
        return new float[] {px * scale + dx, py * scale + dy};
    }
}
