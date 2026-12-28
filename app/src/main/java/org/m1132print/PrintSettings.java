package org.m1132print;

/**
 * Validated, immutable print parameters.
 *
 * Everything the engine needs to know about pages, copies and image processing is fixed here before a job
 * starts. Out-of-range values are rejected with a readable message instead of being silently clamped, so a
 * typo in the UI cannot turn into a 100-copy run.
 *
 * Pure Java on purpose: the validation rules are covered by host tests.
 */
final class PrintSettings {
    static final int MIN_COPIES = 1;
    static final int MAX_COPIES = 99;
    static final int MIN_DENSITY = 1;
    static final int MAX_DENSITY = 5;
    static final int MIN_THRESHOLD = 1;
    static final int MAX_THRESHOLD = 255;

    private final int[] pages;
    private final int copies;
    private final int density;
    private final boolean econo;
    private final Rasterizer.Mode mode;
    private final int threshold;
    private final Tone tone;

    private PrintSettings(int[] pages, int copies, int density, boolean econo, Rasterizer.Mode mode,
            int threshold, Tone tone) {
        this.pages = pages;
        this.copies = copies;
        this.density = density;
        this.econo = econo;
        this.mode = mode == null ? Rasterizer.Mode.THRESHOLD : mode;
        this.threshold = threshold;
        this.tone = tone == null ? Tone.DEFAULT : tone;
    }

    /**
     * Builds settings from the UI values.
     *
     * @param pagesText page selection such as "1-3,5" (1-based); empty or "все" means the whole document
     * @param pageCount number of pages in the open document, used to validate the selection
     * @throws IllegalArgumentException when any value is out of range or the selection does not fit
     */
    static PrintSettings fromText(String pagesText, int pageCount, int copies, int density, boolean econo,
            Rasterizer.Mode mode, int threshold) {
        return fromText(pagesText, pageCount, copies, density, econo, mode, threshold, Tone.DEFAULT);
    }

    /**
     * Same as {@link #fromText(String, int, int, int, boolean, Rasterizer.Mode, int)} with explicit tone
     * adjustments for the rasterizer.
     */
    static PrintSettings fromText(String pagesText, int pageCount, int copies, int density, boolean econo,
            Rasterizer.Mode mode, int threshold, Tone tone) {
        if (copies < MIN_COPIES || copies > MAX_COPIES) {
            throw new IllegalArgumentException(AppText.fmt(
                    "Копий должно быть %d..%d, получено %d",
                    "Copies must be %d..%d, got %d",
                    MIN_COPIES, MAX_COPIES, copies));
        }
        if (density < MIN_DENSITY || density > MAX_DENSITY) {
            throw new IllegalArgumentException(AppText.fmt(
                    "Плотность должна быть %d..%d, получено %d",
                    "Density must be %d..%d, got %d",
                    MIN_DENSITY, MAX_DENSITY, density));
        }
        if (threshold < MIN_THRESHOLD || threshold > MAX_THRESHOLD) {
            throw new IllegalArgumentException(AppText.fmt(
                    "Порог должен быть %d..%d, получено %d",
                    "Threshold must be %d..%d, got %d",
                    MIN_THRESHOLD, MAX_THRESHOLD, threshold));
        }
        int[] pages = PageRange.parse(pagesText, pageCount);
        return new PrintSettings(pages, copies, density, econo, mode, threshold, tone);
    }

    int pagesSelected() {
        return pages.length;
    }

    /** 0-based index of the n-th selected page. */
    int pageAt(int index) {
        return pages[index];
    }

    int copies() {
        return copies;
    }

    int density() {
        return density;
    }

    boolean econo() {
        return econo;
    }

    Rasterizer.Mode mode() {
        return mode;
    }

    int threshold() {
        return threshold;
    }

    Tone tone() {
        return tone;
    }
}