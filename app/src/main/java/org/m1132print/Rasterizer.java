package org.m1132print;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Packs ARGB pixel bands into 1-bit rows in PBM "P4" layout (MSB first, 1 = black).
 *
 * Four binarization modes are available: a plain threshold, Floyd–Steinberg, Atkinson and a 4×4 Bayer
 * ordered matrix. All of them are deterministic and use the same user threshold as the black level, so the
 * slider has the same meaning everywhere.
 *
 * The class is pure Java and works for any row width, which lets the preview binarize a small bitmap with the
 * exact same algorithms as the printed raster.
 */
final class Rasterizer {
    enum Mode {
        THRESHOLD,
        FLOYD_STEINBERG,
        ATKINSON,
        BAYER;

        String displayName() {
            switch (this) {
                case FLOYD_STEINBERG:
                    return AppText.t("Флойд–Стейнберг", "Floyd–Steinberg");
                case ATKINSON:
                    return AppText.t("Аткинсон", "Atkinson");
                case BAYER:
                    return AppText.t("Байер", "Bayer");
                default:
                    return AppText.t("Порог", "Threshold");
            }
        }

        String description() {
            switch (this) {
                case FLOYD_STEINBERG:
                    return AppText.t("Плавные серые оттенки — для фотографий",
                            "Smooth grey tones — for photos");
                case ATKINSON:
                    return AppText.t("Контрастнее и светлее, точек меньше",
                            "Higher contrast, lighter, fewer dots");
                case BAYER:
                    return AppText.t("Ровный регулярный узор из точек",
                            "Even, regular dot pattern");
                default:
                    return AppText.t("Резкий чёрно-белый рисунок — для текста и схем",
                            "Crisp black-and-white — for text and diagrams");
            }
        }
    }

    static final int DPI = 600;
    static final int PAGE_W = 4960;
    static final int PAGE_H = 7016;
    static final int BPL = PAGE_W / 8;      // 620 bytes per row; PAGE_W is a multiple of 8, so no padding bits
    static final int BAND_H = 512;          // rows rendered per band (keeps the bitmap at ~10 MB)

    /** Printable-area clip passed to foo2xqx as -u/-l; kept here so N-up and the driver cannot drift apart. */
    static final int CLIP_X = 88;
    static final int CLIP_Y = 84;

    /** 4×4 ordered dither matrix. */
    private static final int[][] BAYER_4X4 = {
            {0, 8, 2, 10},
            {12, 4, 14, 6},
            {3, 11, 1, 9},
            {15, 7, 13, 5},
    };

    private final Mode mode;
    private final int threshold;
    private final int width;
    private final int bytesPerLine;
    private final Tone tone;
    private int[] errCur;
    private int[] errNext;
    private int[] errNext2;

    /**
     * @param mode      binarization algorithm
     * @param threshold luminance below which a pixel becomes black, 1..255
     * @param width     row width in pixels
     */
    Rasterizer(Mode mode, int threshold, int width) {
        this(mode, threshold, width, Tone.DEFAULT);
    }

    /**
     * @param tone brightness/contrast/gamma/inversion applied to the luminance before binarization
     */
    Rasterizer(Mode mode, int threshold, int width, Tone tone) {
        if (width < 8) {
            throw new IllegalArgumentException(AppText.t("Ширина строки должна быть не меньше 8",
                    "Row width must be at least 8"));
        }
        if (tone == null) {
            throw new IllegalArgumentException(AppText.t("Не заданы настройки яркости",
                    "Tone settings are not set"));
        }
        this.mode = mode == null ? Mode.THRESHOLD : mode;
        this.threshold = Math.max(1, Math.min(255, threshold));
        this.width = width;
        this.bytesPerLine = (width + 7) / 8;
        this.tone = tone;
        if (this.mode == Mode.FLOYD_STEINBERG || this.mode == Mode.ATKINSON) {
            errCur = new int[width + 4];
            errNext = new int[width + 4];
            errNext2 = new int[width + 4];
        }
    }

    /** Full-page rasterizer with the classic 4960-pixel row. */
    Rasterizer(boolean dither, int threshold) {
        this(dither ? Mode.FLOYD_STEINBERG : Mode.THRESHOLD, threshold, PAGE_W);
    }

    Mode mode() {
        return mode;
    }

    Tone tone() {
        return tone;
    }

    int bytesPerLine() {
        return bytesPerLine;
    }

    static byte[] pbmHeader() {
        return ("P4\n" + PAGE_W + " " + PAGE_H + "\n").getBytes(StandardCharsets.US_ASCII);
    }

    /** Call before the first band of every page: clears the error-diffusion state. */
    void startPage() {
        if (errCur != null) {
            Arrays.fill(errCur, 0);
            Arrays.fill(errNext, 0);
            Arrays.fill(errNext2, 0);
        }
    }

    /** Luminance 0..255 of an ARGB pixel, composited over white if it is not opaque. */
    static int luma(int p) {
        int l = (((p >> 16) & 255) * 77 + ((p >> 8) & 255) * 151 + (p & 255) * 28) >> 8;
        int a = p >>> 24;
        if (a != 255) l = (l * a + 255 * (255 - a)) / 255;
        return l;
    }

    /**
     * Converts consecutive page rows.
     *
     * @param argb rows * width pixels, row-major (the layout of Bitmap.getPixels with stride = width)
     * @param rows number of rows in this band
     * @param out  at least rows * {@link #bytesPerLine()} bytes
     */
    void packRows(int[] argb, int rows, byte[] out) {
        if (argb.length < rows * width) {
            throw new IllegalArgumentException(AppText.t("Буфер меньше, чем rows*width",
                    "Buffer is smaller than rows*width"));
        }
        if (out.length < rows * bytesPerLine) {
            throw new IllegalArgumentException(AppText.t(
                    "Выходной буфер меньше, чем rows*bytesPerLine",
                    "Output buffer is smaller than rows*bytesPerLine"));
        }
        Arrays.fill(out, 0, rows * bytesPerLine, (byte) 0);
        switch (mode) {
            case FLOYD_STEINBERG:
                packErrorDiffusion(argb, rows, out, false);
                break;
            case ATKINSON:
                packErrorDiffusion(argb, rows, out, true);
                break;
            case BAYER:
                packBayer(argb, rows, out);
                break;
            default:
                packThreshold(argb, rows, out);
        }
    }

    private void packThreshold(int[] argb, int rows, byte[] out) {
        for (int r = 0; r < rows; r++) {
            int in = r * width;
            int o = r * bytesPerLine;
            for (int x = 0; x < width; x++) {
                if (tone.map(luma(argb[in + x])) < threshold) {
                    out[o + (x >> 3)] |= (byte) (0x80 >> (x & 7));
                }
            }
        }
    }

    /**
     * Floyd–Steinberg (seven sixteenths to four neighbours) and Atkinson (one eighth to six neighbours).
     * The quantizer uses the user threshold, so a darker setting makes the dithered result darker too.
     */
    private void packErrorDiffusion(int[] argb, int rows, byte[] out, boolean atkinson) {
        for (int r = 0; r < rows; r++) {
            int in = r * width;
            int o = r * bytesPerLine;
            for (int x = 0; x < width; x++) {
                int v = tone.map(luma(argb[in + x])) + errCur[x + 2];
                if (v > 255) v = 255;
                if (v < 0) v = 0;
                int q = v < threshold ? 0 : 255;
                if (q == 0) out[o + (x >> 3)] |= (byte) (0x80 >> (x & 7));
                int e = v - q;
                if (atkinson) {
                    int part = e / 8;
                    errCur[x + 3] += part;
                    errCur[x + 4] += part;
                    errNext[x + 1] += part;
                    errNext[x + 2] += part;
                    errNext[x + 3] += part;
                    errNext2[x + 2] += part;
                } else {
                    errCur[x + 3] += e * 7 / 16;
                    errNext[x + 1] += e * 3 / 16;
                    errNext[x + 2] += e * 5 / 16;
                    errNext[x + 3] += e / 16;
                }
            }
            int[] t = errCur;
            errCur = errNext;
            errNext = errNext2;
            errNext2 = t;
            Arrays.fill(errNext2, 0);
        }
    }

    private void packBayer(int[] argb, int rows, byte[] out) {
        int shift = threshold - 128;
        for (int r = 0; r < rows; r++) {
            int in = r * width;
            int o = r * bytesPerLine;
            int[] matrix = BAYER_4X4[r & 3];
            for (int x = 0; x < width; x++) {
                int m = matrix[x & 3];
                int level = ((m * 2 + 1) * 255) / 32 + shift;
                if (level < 1) level = 1;
                if (level > 255) level = 255;
                if (tone.map(luma(argb[in + x])) < level) {
                    out[o + (x >> 3)] |= (byte) (0x80 >> (x & 7));
                }
            }
        }
    }

    /** Expands packed rows back to black/white ARGB, for showing the real print result in the preview. */
    static void unpack(byte[] packed, int width, int rows, int[] argbOut) {
        int bytesPerLine = (width + 7) / 8;
        for (int r = 0; r < rows; r++) {
            int o = r * bytesPerLine;
            int in = r * width;
            for (int x = 0; x < width; x++) {
                boolean black = ((packed[o + (x >> 3)] >> (7 - (x & 7))) & 1) != 0;
                argbOut[in + x] = black ? 0xFF000000 : 0xFFFFFFFF;
            }
        }
    }
}