package org.m1132print;

/**
 * A document type recognised by content, not by file name or MIME type.
 *
 * Pure Java on purpose: signature rules are covered by host tests.
 */
enum DetectedFormat {
    PDF("application/pdf"),
    JPEG("image/jpeg"),
    PNG("image/png"),
    GIF("image/gif"),
    TEXT("text/plain"),
    /** Only used in metadata: a text file rendered as a table. Never produced by a probe. */
    CSV("text/csv"),
    WEBP("image/webp"),
    BMP("image/bmp"),
    HEIF("image/heif"),
    AVIF("image/avif"),
    UNKNOWN("application/octet-stream"),
    /** Synthetic page from the diagnostics screen; never produced by a probe or an importer. */
    TEST("application/octet-stream"),
    /** Only used in metadata for a composite document with several formats. Never produced by a probe. */
    MIXED("application/octet-stream");

    private final String mimeType;

    DetectedFormat(String mimeType) {
        this.mimeType = mimeType;
    }

    String mimeType() {
        return mimeType;
    }

    String displayName() {
        switch (this) {
            case TEXT:
                return AppText.t("текст", "text");
            case CSV:
                return AppText.t("таблица", "table");
            case UNKNOWN:
                return AppText.t("неизвестный формат", "unknown format");
            case TEST:
                return AppText.t("тестовая страница", "test page");
            case MIXED:
                return AppText.t("несколько файлов", "multiple files");
            default:
                return name();
        }
    }

    boolean isRasterImage() {
        return this == JPEG || this == PNG || this == GIF || this == WEBP || this == BMP;
    }
}