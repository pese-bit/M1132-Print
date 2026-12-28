package org.m1132print;

/**
 * Tone adjustments applied to every pixel before binarization: brightness, contrast, gamma and inversion.
 *
 * The transform is a fixed 256-entry lookup table, so a 600 dpi page costs one array lookup per pixel and
 * the result is exactly the same for the preview and for the printed raster. Defaults are neutral: every
 * value maps to itself, so documents are unaffected until the user changes something.
 *
 * Order of operations: gamma, contrast, brightness, invert. Gamma is stored as a percentage (100 = 1.0), so
 * the whole value round-trips through the UI and preferences without floating-point drift.
 *
 * Pure Java on purpose: covered by host tests.
 */
final class Tone {
    static final int MIN_BRIGHTNESS = -100;
    static final int MAX_BRIGHTNESS = 100;
    static final int MIN_CONTRAST = -100;
    static final int MAX_CONTRAST = 100;
    static final int MIN_GAMMA_PERCENT = 50;
    static final int MAX_GAMMA_PERCENT = 200;

    static final Tone DEFAULT = new Tone(0, 0, 100, false);

    private final int brightness;
    private final int contrast;
    private final int gammaPercent;
    private final boolean invert;
    private final int[] lut = new int[256];

    Tone(int brightness, int contrast, int gammaPercent, boolean invert) {
        if (brightness < MIN_BRIGHTNESS || brightness > MAX_BRIGHTNESS) {
            throw new IllegalArgumentException(AppText.fmt(
                    "Яркость должна быть %d..%d, получено %d",
                    "Brightness must be %d..%d, got %d",
                    MIN_BRIGHTNESS, MAX_BRIGHTNESS, brightness));
        }
        if (contrast < MIN_CONTRAST || contrast > MAX_CONTRAST) {
            throw new IllegalArgumentException(AppText.fmt(
                    "Контраст должен быть %d..%d, получено %d",
                    "Contrast must be %d..%d, got %d",
                    MIN_CONTRAST, MAX_CONTRAST, contrast));
        }
        if (gammaPercent < MIN_GAMMA_PERCENT || gammaPercent > MAX_GAMMA_PERCENT) {
            throw new IllegalArgumentException(AppText.fmt(
                    "Гамма должна быть %d..%d, получено %d",
                    "Gamma must be %d..%d, got %d",
                    MIN_GAMMA_PERCENT, MAX_GAMMA_PERCENT, gammaPercent));
        }
        this.brightness = brightness;
        this.contrast = contrast;
        this.gammaPercent = gammaPercent;
        this.invert = invert;
        buildTable();
    }

    private void buildTable() {
        double gamma = gammaPercent / 100.0;
        double contrastFactor = 1.0 + (contrast / 100.0) * 0.8;   // 0.2 .. 1.8
        double brightnessShift = (brightness / 100.0) * 0.5;      // -0.5 .. 0.5
        for (int i = 0; i < 256; i++) {
            double v = i / 255.0;
            v = Math.pow(v, 1.0 / gamma);
            v = (v - 0.5) * contrastFactor + 0.5;
            v += brightnessShift;
            if (v < 0) v = 0;
            if (v > 1) v = 1;
            int mapped = (int) Math.round(v * 255);
            lut[i] = invert ? 255 - mapped : mapped;
        }
    }

    /** Maps luminance 0..255 to the adjusted luminance 0..255. */
    int map(int luma) {
        if (luma < 0) luma = 0;
        if (luma > 255) luma = 255;
        return lut[luma];
    }

    int brightness() {
        return brightness;
    }

    int contrast() {
        return contrast;
    }

    int gammaPercent() {
        return gammaPercent;
    }

    boolean invert() {
        return invert;
    }

    boolean isNeutral() {
        return brightness == 0 && contrast == 0 && gammaPercent == 100 && !invert;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Tone)) return false;
        Tone other = (Tone) o;
        return brightness == other.brightness && contrast == other.contrast
                && gammaPercent == other.gammaPercent && invert == other.invert;
    }

    @Override
    public int hashCode() {
        return ((brightness * 31 + contrast) * 31 + gammaPercent) * 31 + (invert ? 1 : 0);
    }
}
