package org.m1132print;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.os.storage.StorageManager;
import android.provider.OpenableColumns;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Turns a user-selected content Uri into a {@link PageSource} plus {@link DocumentMetadata}.
 *
 * The pipeline is fixed and format-agnostic:
 *
 *   bounded copy to cache -> signature probe -> ImporterCatalog match -> importer opener
 *
 * MIME type and file name are hints for warnings only; the signature decides. Every path deletes the cache
 * file on failure, and the returned source owns it on success.
 */
final class PageSources {
    private static final ImporterCatalog CATALOG = ImporterCatalog.withDefaults();
    private static final long CACHE_MARGIN_BYTES = 1024L * 1024;

    /** Lets the caller abandon a long import (for example when the activity is gone). */
    interface Cancellation {
        boolean isCancelled();
    }

    private static final Cancellation NEVER = new Cancellation() {
        @Override
        public boolean isCancelled() {
            return false;
        }
    };

    /** Imported document: the printable source and what the UI should show about it. */
    static final class Imported implements Closeable {
        private final PageSource source;
        private final DocumentMetadata metadata;

        Imported(PageSource source, DocumentMetadata metadata) {
            this.source = source;
            this.metadata = metadata;
        }

        PageSource source() {
            return source;
        }

        DocumentMetadata metadata() {
            return metadata;
        }

        @Override
        public void close() {
            try {
                source.close();
            } catch (Exception ignored) {
                // the caller is discarding the document
            }
        }
    }

    private PageSources() {}

    /** MIME filters for the system picker: exactly what the registered importers claim. */
    static String[] safMimeTypes() {
        return CATALOG.safMimeTypes();
    }

    static Imported open(Context c, Uri uri) throws IOException {
        return open(c, uri, ImportLimits.defaults(), NEVER);
    }

    /**
     * Copies the document into the app cache (PdfRenderer needs a seekable file, and a shared Uri grant may
     * not outlive the activity), then picks the importer by content.
     */
    static Imported open(Context c, Uri uri, ImportLimits limits) throws IOException {
        return open(c, uri, limits, NEVER);
    }

    /** Imports several user-selected files as one composite document, in the given order. */
    static Imported openMany(Context c, List<Uri> uris) throws IOException {
        return openMany(c, uris, ImportLimits.defaults(), NEVER);
    }

    static Imported openMany(Context c, List<Uri> uris, ImportLimits limits, Cancellation cancellation)
            throws IOException {
        if (uris == null || uris.isEmpty()) throw new IOException(AppText.t("Документ не выбран",
                "No document selected"));
        if (uris.size() > limits.maxDocuments()) {
            throw new IOException(AppText.t("Выбрано слишком много файлов: ", "Too many files selected: ")
                    + uris.size()
                    + AppText.t(". Максимум — ", ". Maximum is ") + limits.maxDocuments() + ".");
        }
        Cancellation cancel = cancellation == null ? NEVER : cancellation;
        ImportLimits perFile = limits.forSelection(uris.size());
        List<PageSource> sources = new ArrayList<>(uris.size());
        List<DocumentMetadata> metas = new ArrayList<>();
        long totalSize = 0;
        int totalPages = 0;
        boolean handedOver = false;
        try {
            for (Uri uri : uris) {
                if (cancel.isCancelled()) throw new IOException(AppText.t("Импорт отменён", "Import cancelled"));
                Imported one = open(c, uri, perFile.remainingAfter(totalSize), cancel);
                sources.add(one.source());
                metas.add(one.metadata());
                totalSize += one.metadata().sizeBytes(); // bounded by remainingAfter before each copy
                int pages = one.metadata().pageCount();
                if (pages > limits.maxPages() - totalPages) {
                    throw new IOException(AppText.t("В наборе слишком много страниц. Максимум — ",
                        "Too many pages in the selection. Maximum is ") + limits.maxPages() + ".");
                }
                totalPages += pages;
            }
            if (cancel.isCancelled()) throw new IOException(AppText.t("Импорт отменён", "Import cancelled"));
            Imported result = sources.size() == 1 ? new Imported(sources.get(0), metas.get(0))
                    : new Imported(new CompositeDocumentSource(sources),
                            compositeMetadata(metas, totalPages, totalSize));
            if (cancel.isCancelled()) throw new IOException(AppText.t("Импорт отменён", "Import cancelled"));
            handedOver = true;
            return result;
        } catch (IOException | RuntimeException e) {
            throw asIOException(e);
        } finally {
            if (!handedOver) for (PageSource source : sources) closeQuietly(source);
        }
    }

    private static DocumentMetadata compositeMetadata(List<DocumentMetadata> metas, int pages, long size) {
        Set<DetectedFormat> formats = new LinkedHashSet<>();
        List<String> warnings = new ArrayList<>();
        boolean imagesOnly = true;
        for (DocumentMetadata m : metas) {
            formats.add(m.format());
            imagesOnly &= m.imagesOnly();
            for (String warning : m.warnings()) warnings.add(m.name() + ": " + warning);
        }
        DetectedFormat format = formats.size() == 1 ? metas.get(0).format() : DetectedFormat.MIXED;
        return new DocumentMetadata(filesLabel(metas.size()) + " (" + sampleName(metas) + ")", format,
                "composite", pages, size, warnings, imagesOnly);
    }

    private static String filesLabel(int count) {
        return AppText.count(count, "файл", "файла", "файлов", "file", "files");
    }

    private static String sampleName(List<DocumentMetadata> metas) {
        String first = metas.get(0).name();
        return metas.size() == 1 ? first
                : first + AppText.t(" и ещё ", " and ") + (metas.size() - 1) + AppText.t("", " more");
    }

    static Imported open(Context c, Uri uri, ImportLimits limits, Cancellation cancellation)
            throws IOException {
        if (uri == null) throw new IOException(AppText.t("Документ не выбран", "No document selected"));
        Cancellation cancel = cancellation == null ? NEVER : cancellation;
        String name = displayName(c, uri);
        String mimeHint = mimeType(c, uri);
        long declared = declaredSize(c, uri);
        if (declared > limits.maxInputBytes()) {
            throw new IOException(AppText.t("Файл ", "File ") + humanBytes(declared)
                    + AppText.t(" больше допустимого размера ", " exceeds the allowed size ")
                    + humanBytes(limits.maxInputBytes()));
        }
        long usable = allocatableSpace(c, c.getCacheDir());
        if (declared > 0 && declared > usable - CACHE_MARGIN_BYTES) {
            throw new IOException(AppText.t("Не хватает места для открытия файла: нужно ",
                        "Not enough space to open the file: need ") + humanBytes(declared)
                    + AppText.t(", свободно ", ", available ") + humanBytes(usable));
        }

        File cacheFile = DocumentCache.create(c.getCacheDir());
        boolean handedOver = false;
        try {
            long size = copy(c, uri, cacheFile, limits, cancel);
            if (cancel.isCancelled()) throw new IOException(AppText.t("Импорт отменён", "Import cancelled"));
            DetectedFormat format = probe(cacheFile);
            if (format == DetectedFormat.UNKNOWN) {
                throw new IOException(AppText.t("Не удалось распознать формат файла",
                        "Could not recognize the file format")
                        + describeHints(name, mimeHint) + AppText.t(". Поддерживаются PDF, изображения"
                        + " (JPEG, PNG, GIF, WebP, BMP), текст UTF-8/UTF-16 и таблицы CSV/TSV.",
                        ". Supported: PDF, images (JPEG, PNG, GIF, WebP, BMP), "
                        + "UTF-8/UTF-16 text and CSV/TSV tables."));
            }
            ImporterCatalog.Match match = CATALOG.resolve(format, mimeHint, name);
            if (match == null) {
                throw new IOException(AppText.t("Формат «", "Format \"") + format.displayName()
                        + AppText.t("» пока нельзя напечатать", "\" cannot be printed yet")
                        + describeHints(name, mimeHint));
            }
            boolean table = format == DetectedFormat.TEXT && isTable(name, mimeHint, cacheFile);
            PageSource source = openWith(match.importer(), cacheFile, limits, table);
            try {
                source.requireComplete();
                int pages = source.pageCount();
                if (pages < 1) throw new IOException(AppText.t("В документе нет страниц.",
                            "The document has no pages."));
                if (pages > limits.maxPages()) {
                    throw new IOException(AppText.t("В документе слишком много страниц: ",
                            "The document has too many pages: ") + pages
                            + AppText.t(". Максимум — ", ". Maximum is ") + limits.maxPages() + ".");
                }
                DocumentMetadata metadata = new DocumentMetadata(name,
                        table ? DetectedFormat.CSV : format, match.importer().id(), pages, size,
                        match.warnings());
                Imported result = new Imported(source, metadata);
                if (cancel.isCancelled()) throw new IOException(AppText.t("Импорт отменён", "Import cancelled"));
                handedOver = true;
                return result;
            } finally {
                if (!handedOver) closeQuietly(source);
            }
        } catch (IOException | RuntimeException e) {
            throw asIOException(e);
        } finally {
            if (!handedOver) cacheFile.delete();
        }
    }

    private static PageSource openWith(ImporterDescriptor importer, File file, ImportLimits limits,
            boolean table) throws IOException {
        PageGeometry geometry = PrinterProfile.M1132.geometry();
        if ("pdf".equals(importer.id())) return new PdfSource(file, geometry);
        if ("image".equals(importer.id())) return new ImageSource(file, limits, geometry);
        if ("text".equals(importer.id())) {
            return table ? new CsvSource(file, limits, geometry) : new TextSource(file, limits, geometry);
        }
        throw new IOException(AppText.t("Этот формат пока нельзя напечатать: ",
                "This format cannot be printed yet: ") + importer.displayName() + ".");
    }

    /** CSV/TSV is chosen by hint first, then by a conservative look at the first line. */
    private static boolean isTable(String name, String mime, File file) {
        String m = mime == null ? "" : mime.toLowerCase(java.util.Locale.ROOT).trim();
        if (m.equals("text/csv") || m.equals("text/tab-separated-values")) return true;
        if (name != null) {
            String lower = name.toLowerCase(java.util.Locale.ROOT);
            if (lower.endsWith(".csv") || lower.endsWith(".tsv")) return true;
        }
        return CsvParser.looksLikeTable(head(file));
    }

    /** First 4 KiB decoded as UTF-8, tolerating a cut multi-byte character; empty when unreadable. */
    private static String head(File file) {
        byte[] buffer = new byte[4096];
        int read = 0;
        try (FileInputStream in = new FileInputStream(file)) {
            int n;
            while (read < buffer.length && (n = in.read(buffer, read, buffer.length - read)) > 0) read += n;
        } catch (IOException e) {
            return "";
        }
        for (int trim = 0; trim <= 3 && trim < read; trim++) {
            try {
                return TextEncoding.decode(java.util.Arrays.copyOf(buffer, read - trim)).text();
            } catch (IllegalArgumentException notUtf8) {
                // try a shorter head
            }
        }
        return "";
    }

    private static long allocatableSpace(Context c, File dir) {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                StorageManager storage = (StorageManager) c.getSystemService(Context.STORAGE_SERVICE);
                if (storage != null) {
                    UUID volume = storage.getUuidForPath(dir);
                    return storage.getAllocatableBytes(volume);
                }
            } catch (IOException | RuntimeException ignored) {
                // fall back to the filesystem's free space
            }
        }
        return dir.getUsableSpace();
    }

    private static InputStream openStream(Context c, Uri uri) throws IOException {
        try {
            InputStream in = c.getContentResolver().openInputStream(uri);
            if (in == null) throw new IOException(AppText.t("Не удалось открыть файл", "Could not open the file"));
            return in;
        } catch (SecurityException e) {
            throw new IOException(AppText.t("Нет доступа к файлу. Разрешите доступ заново и выберите его ещё раз.",
                    "No access to the file. Grant access again and select it once more."), e);
        } catch (FileNotFoundException e) {
            throw new IOException(AppText.t("Не удалось открыть файл для чтения.",
                    "Could not open the file for reading."), e);
        }
    }

    private static long copy(Context c, Uri uri, File target, ImportLimits limits, Cancellation cancel)
            throws IOException {
        long total = 0;
        try (InputStream input = openStream(c, uri); OutputStream out = new FileOutputStream(target)) {
            long started = SystemClock.elapsedRealtime();
            byte[] buffer = new byte[1 << 16];
            while (true) {
                if (cancel.isCancelled()) throw new IOException(AppText.t("Импорт отменён", "Import cancelled"));
                int n = input.read(buffer);
                if (cancel.isCancelled()) throw new IOException(AppText.t("Импорт отменён", "Import cancelled"));
                if (SystemClock.elapsedRealtime() - started > limits.maxCopyMillis()) {
                    throw new IOException(AppText.t("Не удалось открыть файл за ", "Could not open the file within ")
                            + limits.maxCopyMillis() / 1000
                            + AppText.t(" с. Источник файла отвечает слишком медленно.",
                                    " s. The file source is responding too slowly."));
                }
                if (n < 0) break;
                if (n == 0) throw new IOException(AppText.t("Источник файла перестал отвечать: нет прогресса при чтении.",
                        "The file source stopped responding: no read progress."));
                if (n > limits.maxInputBytes() - total) {
                    throw new IOException(AppText.t("Суммарный размер файлов больше оставшегося лимита ",
                            "The total size of the files exceeds the remaining limit ")
                            + humanBytes(limits.maxInputBytes()) + ".");
                }
                total += n;
                out.write(buffer, 0, n);
            }
        } catch (IOException e) {
            throw new IOException(e.getMessage() == null
                    ? AppText.t("Не удалось подготовить файл к печати",
                            "Could not prepare the file for printing")
                    : AppText.t("Не удалось сохранить документ: ", "Could not save the document: ")
                            + e.getMessage(), e);
        }
        if (total == 0) throw new IOException(AppText.t("Файл пуст.", "The file is empty."));
        return total;
    }

    private static DetectedFormat probe(File f) throws IOException {
        byte[] head = new byte[FormatProbe.PDF_SEARCH_LIMIT];
        int got = 0;
        try (FileInputStream in = new FileInputStream(f)) {
            int n;
            while (got < head.length && (n = in.read(head, got, head.length - got)) > 0) {
                got += n;
            }
        }
        return FormatProbe.detect(head, got);
    }

    private static String displayName(Context c, Uri uri) {
        try (Cursor cursor = c.getContentResolver().query(uri, new String[] {OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) return cursor.getString(index);
            }
        } catch (RuntimeException ignored) {
            // a provider that does not implement queries is not fatal: the name is only a hint
        }
        return null;
    }

    private static long declaredSize(Context c, Uri uri) {
        try (Cursor cursor = c.getContentResolver().query(uri, new String[] {OpenableColumns.SIZE},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (index >= 0 && !cursor.isNull(index)) return cursor.getLong(index);
            }
        } catch (RuntimeException ignored) {
            // unknown size is normal for cloud providers
        }
        return -1;
    }

    private static String mimeType(Context c, Uri uri) {
        try {
            return c.getContentResolver().getType(uri);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String describeHints(String name, String mime) {
        StringBuilder sb = new StringBuilder();
        if (name != null && !name.isEmpty()) sb.append(" «").append(name).append('»');
        if (mime != null && !mime.isEmpty()) {
            sb.append(sb.length() == 0 ? " MIME " : ", MIME ").append(mime);
        }
        return sb.toString();
    }

    static String humanBytes(long bytes) {
        if (bytes < 1024) return bytes + AppText.t(" Б", " B");
        if (bytes < 1024 * 1024) return (bytes / 1024) + AppText.t(" КБ", " KB");
        return (bytes / (1024 * 1024)) + AppText.t(" МБ", " MB");
    }

    private static IOException asIOException(Throwable t) {
        if (t instanceof IOException) return (IOException) t;
        return new IOException(t.getMessage() != null ? t.getMessage() : t.toString(), t);
    }

    private static void closeQuietly(PageSource s) {
        try {
            s.close();
        } catch (Exception ignored) {
            // already failing
        }
    }
}
