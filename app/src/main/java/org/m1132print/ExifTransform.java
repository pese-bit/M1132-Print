package org.m1132print;

/**
 * How an EXIF orientation tag (1..8) turns stored pixels upright.
 *
 * The transformation is always "rotate clockwise, then mirror horizontally", which reproduces all eight EXIF
 * cases. Keeping it free of Android types lets the corner mapping be checked on a host JVM, while the
 * Android Matrix is built from the same two parameters.
 */
final class ExifTransform {
    static final ExifTransform NORMAL = new ExifTransform(0, false);

    private final int rotation;
    private final boolean mirror;

    private ExifTransform(int rotation, boolean mirror) {
        this.rotation = rotation;
        this.mirror = mirror;
    }

    /** @param exifOrientation value of tag 0x0112; anything outside 1..8 is treated as normal */
    static ExifTransform of(int exifOrientation) {
        switch (exifOrientation) {
            case 2:
                return new ExifTransform(0, true);
            case 3:
                return new ExifTransform(180, false);
            case 4:
                return new ExifTransform(180, true);
            case 5:
                return new ExifTransform(90, true);
            case 6:
                return new ExifTransform(90, false);
            case 7:
                return new ExifTransform(270, true);
            case 8:
                return new ExifTransform(270, false);
            default:
                return NORMAL;
        }
    }

    /** Clockwise rotation in degrees: 0, 90, 180 or 270. */
    int rotation() {
        return rotation;
    }

    /** Horizontal mirror applied after the rotation. */
    boolean mirror() {
        return mirror;
    }

    int uprightWidth(int storedWidth, int storedHeight) {
        return rotation == 90 || rotation == 270 ? storedHeight : storedWidth;
    }

    int uprightHeight(int storedWidth, int storedHeight) {
        return rotation == 90 || rotation == 270 ? storedWidth : storedHeight;
    }

    /**
     * Maps a point from stored image coordinates to upright coordinates.
     *
     * @return {x, y} in the upright image, whose size is {@link #uprightWidth} × {@link #uprightHeight}
     */
    float[] map(float x, float y, float storedWidth, float storedHeight) {
        float px;
        float py;
        switch (rotation) {
            case 90:
                px = storedHeight - y;
                py = x;
                break;
            case 180:
                px = storedWidth - x;
                py = storedHeight - y;
                break;
            case 270:
                px = y;
                py = storedWidth - x;
                break;
            default:
                px = x;
                py = y;
                break;
        }
        if (mirror) px = uprightWidth((int) storedWidth, (int) storedHeight) - px;
        return new float[] {px, py};
    }
}