package org.m1132print;

import java.io.IOException;

/**
 * Resource bounds for importing one document. Every limit is validated when the object is created, so a
 * bad configuration fails fast instead of producing an unbounded copy or a huge raster.
 *
 * Pure Java on purpose: the bounds are covered by host tests.
 */
final class ImportLimits {
    /** Cache copies larger than this are refused before decoding. */
    static final long DEFAULT_MAX_INPUT_BYTES = 256L * 1024 * 1024;
    /** More pages than this cannot be reviewed and printed by this UI. */
    static final int DEFAULT_MAX_PAGES = 500;
    /** A cloud provider that stalls longer than this is treated as failed. */
    static final long DEFAULT_MAX_COPY_MILLIS = 120_000L;
    /** Total decoded image area per selection, divided before opening the first stream. */
    static final long DEFAULT_MAX_DECODED_PIXELS = 16_000_000L;
    /** Beyond this the picker result is treated as a mistake, not as a job. */
    static final int DEFAULT_MAX_DOCUMENTS = 20;
    /** A text file is laid out in memory; two million characters is already a very large document. */
    static final int DEFAULT_MAX_TEXT_CHARS = 2_000_000;

    private final long maxInputBytes;
    private final int maxPages;
    private final long maxCopyMillis;
    private final long maxDecodedPixels;
    private final int maxDocuments;
    private final int maxTextChars;

    ImportLimits(long maxInputBytes, int maxPages, long maxCopyMillis, long maxDecodedPixels) {
        this(maxInputBytes, maxPages, maxCopyMillis, maxDecodedPixels, DEFAULT_MAX_DOCUMENTS);
    }

    ImportLimits(long maxInputBytes, int maxPages, long maxCopyMillis, long maxDecodedPixels,
            int maxDocuments) {
        this(maxInputBytes, maxPages, maxCopyMillis, maxDecodedPixels, maxDocuments,
                DEFAULT_MAX_TEXT_CHARS);
    }

    ImportLimits(long maxInputBytes, int maxPages, long maxCopyMillis, long maxDecodedPixels,
            int maxDocuments, int maxTextChars) {
        if (maxInputBytes <= 0) throw new IllegalArgumentException(AppText.t(
                "Лимит размера файла должен быть > 0", "File size limit must be > 0"));
        if (maxPages <= 0) throw new IllegalArgumentException(AppText.t(
                "Лимит страниц должен быть > 0", "Page limit must be > 0"));
        if (maxCopyMillis <= 0) throw new IllegalArgumentException(AppText.t(
                "Лимит времени импорта должен быть > 0", "Import time limit must be > 0"));
        if (maxDecodedPixels <= 0) throw new IllegalArgumentException(AppText.t(
                "Лимит пикселей должен быть > 0", "Pixel limit must be > 0"));
        if (maxDocuments <= 0) throw new IllegalArgumentException(AppText.t(
                "Лимит документов должен быть > 0", "Document limit must be > 0"));
        if (maxTextChars <= 0) throw new IllegalArgumentException(AppText.t(
                "Лимит символов текста должен быть > 0", "Text character limit must be > 0"));
        this.maxInputBytes = maxInputBytes;
        this.maxPages = maxPages;
        this.maxCopyMillis = maxCopyMillis;
        this.maxDecodedPixels = maxDecodedPixels;
        this.maxDocuments = maxDocuments;
        this.maxTextChars = maxTextChars;
    }

    static ImportLimits defaults() {
        return new ImportLimits(DEFAULT_MAX_INPUT_BYTES, DEFAULT_MAX_PAGES, DEFAULT_MAX_COPY_MILLIS,
                DEFAULT_MAX_DECODED_PIXELS, DEFAULT_MAX_DOCUMENTS);
    }

    long maxInputBytes() {
        return maxInputBytes;
    }

    int maxPages() {
        return maxPages;
    }

    long maxCopyMillis() {
        return maxCopyMillis;
    }

    long maxDecodedPixels() {
        return maxDecodedPixels;
    }

    // File types are unknown until copied. Reserve an equal share even for mixed selections.
    ImportLimits forSelection(int count) throws IOException {
        if (count <= 0 || count > maxDocuments || count > maxDecodedPixels) {
            throw new IOException(AppText.t("Слишком много файлов для импорта", "Too many files to import"));
        }
        return count == 1 ? this : new ImportLimits(maxInputBytes, maxPages, maxCopyMillis,
                maxDecodedPixels / count, maxDocuments, maxTextChars);
    }

    int imageSample(int width, int height) throws IOException {
        if (width <= 0 || height <= 0) throw new IOException(AppText.t(
                "Неверный размер изображения", "Invalid image size"));
        int sample = 1;
        while ((1L + (width - 1) / sample) * (1L + (height - 1) / sample) > maxDecodedPixels) {
            if (sample > Integer.MAX_VALUE / 2) throw new IOException(AppText.t(
                    "Изображение слишком велико", "The image is too large"));
            sample *= 2;
        }
        return sample;
    }

    int maxDocuments() {
        return maxDocuments;
    }

    int maxTextChars() {
        return maxTextChars;
    }

    /**
     * Limits for the next file of a multi-file import: only the bytes left by the files already
     * accepted may be copied. Pages and text limits still apply per file; the caller checks the
     * running page total after each import.
     */
    ImportLimits remainingAfter(long usedBytes) throws IOException {
        if (usedBytes < 0) throw new IllegalArgumentException(AppText.t(
                "Отрицательный объём данных", "Negative data size"));
        if (usedBytes >= maxInputBytes) {
            throw new IOException(AppText.fmt(
                    "Суммарный размер файлов достиг лимита %d байт",
                    "The total file size reached the limit of %d bytes", maxInputBytes));
        }
        if (usedBytes == 0) return this;
        return new ImportLimits(maxInputBytes - usedBytes, maxPages, maxCopyMillis, maxDecodedPixels,
                maxDocuments, maxTextChars);
    }
}
