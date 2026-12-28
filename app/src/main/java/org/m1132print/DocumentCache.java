package org.m1132print;

import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/** Private temporary files for imported documents, kept in a dedicated cache subdirectory. */
final class DocumentCache {
    static final String DIRECTORY = "doc-import";
    private static final Pattern OWNED = Pattern.compile("doc[0-9]{1,20}\\.bin");
    private static final Set<String> PREPARED = new HashSet<>();

    private DocumentCache() {}

    /** Removes leftovers of previous processes; runs at most once per cache directory and process. */
    static synchronized void prepare(File cacheDir) throws IOException {
        if (cacheDir == null) throw new IOException(AppText.t(
                "Каталог кэша недоступен", "Cache directory is unavailable"));
        String key = cacheDir.getCanonicalPath();
        File dir = new File(cacheDir, DIRECTORY);
        checkRegularDirectory(cacheDir, dir);
        if (PREPARED.contains(key) && dir.isDirectory()) return;
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException(AppText.t(
                    "Не удалось создать каталог кэша документов", "Could not create the document cache directory"));
        }
        checkRegularDirectory(cacheDir, dir);
        File[] entries = dir.listFiles();
        if (entries == null) throw new IOException(AppText.t(
                "Не удалось прочитать кэш документов", "Could not read the document cache"));
        boolean failed = false;
        for (File entry : entries) {
            if (!OWNED.matcher(entry.getName()).matches()) continue;
            if (!isPlainFile(dir, entry)) continue;
            if (!entry.delete() && entry.exists()) failed = true;
        }
        PREPARED.add(key);
        if (failed) throw new IOException(AppText.t(
                "Не удалось удалить часть временных копий", "Could not delete some temporary copies"));
    }

    static synchronized File create(File cacheDir) throws IOException {
        prepare(cacheDir);
        File file = File.createTempFile("doc", ".bin", new File(cacheDir, DIRECTORY));
        if (!file.setReadable(false, false) || !file.setWritable(false, false)
                || !file.setReadable(true, true) || !file.setWritable(true, true)) {
            file.delete();
            throw new IOException(AppText.t(
                    "Не удалось ограничить доступ к временной копии", "Could not restrict access to the temporary copy"));
        }
        return file;
    }

    private static void checkRegularDirectory(File cacheDir, File dir) throws IOException {
        File resolved = dir.getCanonicalFile();
        if (!new File(cacheDir.getCanonicalFile(), DIRECTORY).equals(resolved)) {
            throw new IOException(AppText.t(
                    "Каталог кэша документов не является каталогом", "The document cache path is not a directory"));
        }
    }

    private static boolean isPlainFile(File dir, File entry) {
        try {
            if (!entry.getCanonicalFile().equals(new File(dir.getCanonicalFile(), entry.getName()))) {
                return false;
            }
            return entry.isFile();
        } catch (IOException e) {
            return false;
        }
    }

}
