package android.graphics;

/** Host-only pixel buffer for exercising the Android preview adapter. */
public final class Bitmap {
    private final int width;
    private final int[] pixels;
    public int largestRead;

    public Bitmap(int width, int[] pixels) {
        this.width = width;
        this.pixels = pixels;
    }

    public int getWidth() { return width; }
    public int getHeight() { return pixels.length / width; }

    public void getPixels(int[] target, int offset, int stride, int x, int y, int w, int h) {
        if (stride != width || w != width || x != 0) throw new AssertionError();
        largestRead = Math.max(largestRead, h);
        System.arraycopy(pixels, y * width, target, offset, w * h);
    }

    public void setPixels(int[] source, int offset, int stride, int x, int y, int w, int h) {
        if (stride != width || w != width || x != 0) throw new AssertionError();
        System.arraycopy(source, offset, pixels, y * width, w * h);
    }
}
