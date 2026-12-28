package org.m1132print;

import java.io.File;
import java.io.IOException;
import java.util.regex.Pattern;

/** Old versions wrote imports directly into the private cache. New imports never use that namespace. */
final class LegacyDocumentCache {
    // Restrict migration to the numeric suffix lengths observed on the device. Leave ambiguous names alone.
    private static final Pattern OLD_COPY = Pattern.compile("doc[0-9]{18,19}\\.bin");

    private LegacyDocumentCache() {}

    static void clean(File cacheDir) throws IOException {
        File root = cacheDir.getCanonicalFile();
        File[] files = root.listFiles();
        if (files == null) throw new IOException(AppText.t(
                "Не удалось прочитать каталог кэша", "Could not read the cache directory"));
        boolean failed = false;
        for (File file : files) {
            if (!OLD_COPY.matcher(file.getName()).matches()) continue;
            if (!file.equals(file.getCanonicalFile()) || !file.isFile()) continue;
            if (!file.delete() && file.exists()) failed = true;
        }
        if (failed) throw new IOException(AppText.t(
                "Не удалось удалить часть старых копий документов", "Could not delete some old document copies"));
    }
}
