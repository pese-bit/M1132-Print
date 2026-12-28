package org.m1132print;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Ordered list of importers. The decision is made by the detected content; MIME type and file name only
 * produce warnings when they disagree, because providers report both unreliably.
 *
 * Pure Java on purpose: matching rules are covered by host tests.
 */
final class ImporterCatalog {
    /** PDF through the platform PdfRenderer. */
    static final ImporterDescriptor PDF = new ImporterDescriptor("pdf", "PDF",
            ImporterDescriptor.setOf(DetectedFormat.PDF),
            Collections.singletonList("application/pdf"),
            Collections.singletonList("pdf"));

    /** One raster image decoded by the platform as a single page. */
    static final ImporterDescriptor IMAGE = new ImporterDescriptor("image", "изображение",
            ImporterDescriptor.setOf(DetectedFormat.JPEG, DetectedFormat.PNG, DetectedFormat.GIF,
                    DetectedFormat.WEBP, DetectedFormat.BMP),
            Collections.singletonList("image/*"),
            Arrays.asList("jpg", "jpeg", "png", "gif", "webp", "bmp"));

    /** Plain text through the built-in layout engine (UTF-8/UTF-16 only, no code-page guessing). */
    static final ImporterDescriptor TEXT = new ImporterDescriptor("text", "текст",
            ImporterDescriptor.setOf(DetectedFormat.TEXT),
            Arrays.asList("text/plain", "text/csv", "text/tab-separated-values"),
            Arrays.asList("txt", "text", "log", "csv", "tsv"));

    /** Result of matching content to an importer, with human-readable hint disagreements. */
    static final class Match {
        private final ImporterDescriptor importer;
        private final List<String> warnings;

        Match(ImporterDescriptor importer, List<String> warnings) {
            this.importer = importer;
            this.warnings = Collections.unmodifiableList(new ArrayList<>(warnings));
        }

        ImporterDescriptor importer() {
            return importer;
        }

        List<String> warnings() {
            return warnings;
        }
    }

    private final List<ImporterDescriptor> importers;

    ImporterCatalog(List<ImporterDescriptor> importers) {
        if (importers == null || importers.isEmpty()) {
            throw new IllegalArgumentException(AppText.t("Каталог импортёров пуст", "Importer catalog is empty"));
        }
        Set<String> ids = new LinkedHashSet<>();
        for (ImporterDescriptor d : importers) {
            if (!ids.add(d.id())) {
                throw new IllegalArgumentException(AppText.fmt(
                        "Импортёр %s объявлен дважды", "Importer %s is registered twice", d.id()));
            }
        }
        this.importers = Collections.unmodifiableList(new ArrayList<>(importers));
    }

    static ImporterCatalog withDefaults() {
        return new ImporterCatalog(Arrays.asList(PDF, IMAGE, TEXT));
    }

    List<ImporterDescriptor> importers() {
        return importers;
    }

    /**
     * @return the importer for the detected content, or null when no importer claims that format
     */
    Match resolve(DetectedFormat detected, String mimeHint, String nameHint) {
        if (detected == null || detected == DetectedFormat.UNKNOWN) return null;
        ImporterDescriptor importer = null;
        for (ImporterDescriptor d : importers) {
            if (d.supports(detected)) {
                importer = d;
                break;
            }
        }
        if (importer == null) return null;

        List<String> warnings = new ArrayList<>();
        String mime = normalize(mimeHint);
        if (!mime.isEmpty() && !"application/octet-stream".equals(mime) && !importer.supportsMime(mime)) {
            warnings.add(AppText.fmt(
                    "MIME «%s» не совпадает с содержимым (%s); формат определён по сигнатуре",
                    "MIME “%s” does not match the content (%s); the format was detected from the file itself",
                    mimeHint, detected.displayName()));
        }
        if (!importer.supportsExtension(nameHint)) {
            warnings.add(AppText.fmt(
                    "Расширение файла не совпадает с содержимым (%s)",
                    "The file extension does not match the content (%s)", detected.displayName()));
        }
        return new Match(importer, warnings);
    }

    /** MIME types for the system picker: only what an importer actually claims. */
    String[] safMimeTypes() {
        Set<String> all = new LinkedHashSet<>();
        for (ImporterDescriptor d : importers) all.addAll(d.mimeTypes());
        return all.toArray(new String[0]);
    }

    private static String normalize(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }
}