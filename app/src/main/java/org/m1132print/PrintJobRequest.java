package org.m1132print;

import java.util.UUID;

/**
 * Immutable description of one print job: which document, which pages, which printer profile.
 *
 * Built once by the UI, validated once, then handed to {@link PrintJobManager}. The job does not read
 * settings from the activity afterwards, so a UI change mid-print cannot alter the running job.
 */
final class PrintJobRequest {
    private final String id;
    private final PageSource source;
    private final PrintSettings settings;
    private final PrinterProfile profile;
    private final DetectedFormat format;

    /**
     * @param id            job identifier; a random one is generated when null or empty
     * @throws IllegalArgumentException when the document is missing or the page selection does not fit it
     */
    PrintJobRequest(String id, PageSource source, PrintSettings settings, PrinterProfile profile) {
        this(id, source, settings, profile, DetectedFormat.UNKNOWN);
    }

    /**
     * @param format document format for the diagnostics history; only the type is stored, never the name
     */
    PrintJobRequest(String id, PageSource source, PrintSettings settings, PrinterProfile profile,
            DetectedFormat format) {
        if (source == null) {
            throw new IllegalArgumentException(AppText.t("Документ не открыт",
                    "No document is open"));
        }
        if (settings == null) {
            throw new IllegalArgumentException(AppText.t("Параметры печати не заданы",
                    "Print settings are not set"));
        }
        if (profile == null) {
            throw new IllegalArgumentException(AppText.t("Профиль принтера не задан",
                    "Printer profile is not set"));
        }
        source.requireComplete();
        int pageCount = source.pageCount();
        for (int i = 0; i < settings.pagesSelected(); i++) {
            int page = settings.pageAt(i);
            if (page < 0 || page >= pageCount) {
                throw new IllegalArgumentException(AppText.fmt(
                        "Страница %d не входит в документ из %d страниц.",
                        "Page %d is outside the %d-page document.",
                        page + 1, pageCount));
            }
        }
        this.id = id == null || id.isEmpty() ? UUID.randomUUID().toString() : id;
        this.source = source;
        this.settings = settings;
        this.profile = profile;
        this.format = format == null ? DetectedFormat.UNKNOWN : format;
    }

    String id() {
        return id;
    }

    PageSource source() {
        return source;
    }

    PrintSettings settings() {
        return settings;
    }

    PrinterProfile profile() {
        return profile;
    }

    DetectedFormat format() {
        return format;
    }

    /** Upper bound of sheets the job will produce, including copies. */
    int totalPages() {
        return settings.pagesSelected() * settings.copies();
    }
}
