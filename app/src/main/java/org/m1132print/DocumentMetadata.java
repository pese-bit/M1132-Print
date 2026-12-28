package org.m1132print;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What the app learned about an imported document: display name, detected format, page count and hints
 * that disagreed with the content.
 *
 * Pure Java on purpose: validation is covered by host tests.
 */
final class DocumentMetadata {
    private final String name;
    private final DetectedFormat format;
    private final String importerId;
    private final int pageCount;
    private final long sizeBytes;
    private final List<String> warnings;
    private final boolean imagesOnly;

    DocumentMetadata(String name, DetectedFormat format, String importerId, int pageCount, long sizeBytes,
            List<String> warnings) {
        this(name, format, importerId, pageCount, sizeBytes, warnings, format.isRasterImage());
    }

    DocumentMetadata(String name, DetectedFormat format, String importerId, int pageCount, long sizeBytes,
            List<String> warnings, boolean imagesOnly) {
        if (format == null) throw new IllegalArgumentException(AppText.t(
                "Формат документа не определён", "Document format is not defined"));
        if (importerId == null || importerId.isEmpty()) {
            throw new IllegalArgumentException(AppText.t(
                    "Импортёр документа не указан", "Document importer is not specified"));
        }
        if (pageCount < 1) throw new IllegalArgumentException(AppText.t(
                "В документе нет страниц", "The document has no pages"));
        if (sizeBytes < 0) throw new IllegalArgumentException(AppText.t(
                "Отрицательный размер документа", "Negative document size"));
        this.name = name == null || name.trim().isEmpty() ? AppText.t("Документ", "Document") : name;
        this.format = format;
        this.importerId = importerId;
        this.pageCount = pageCount;
        this.sizeBytes = sizeBytes;
        this.warnings = Collections.unmodifiableList(warnings == null
                ? Collections.<String>emptyList() : new ArrayList<>(warnings));
        this.imagesOnly = imagesOnly;
    }

    String name() {
        return name;
    }

    DetectedFormat format() {
        return format;
    }

    String mimeType() {
        return format.mimeType();
    }

    String importerId() {
        return importerId;
    }

    int pageCount() {
        return pageCount;
    }

    long sizeBytes() {
        return sizeBytes;
    }

    List<String> warnings() {
        return warnings;
    }

    /**
     * True when every page comes from a raster image, so photo mode (dithering) is the sensible default.
     * For a composite of several images the format is {@link DetectedFormat#MIXED}, which alone would not
     * say this.
     */
    boolean imagesOnly() {
        return imagesOnly;
    }
}