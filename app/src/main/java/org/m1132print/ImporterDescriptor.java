package org.m1132print;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * What one importer can accept. Descriptors contain no decoding code, so the catalog that matches content
 * to an importer can be tested on a host JVM; the opener lives in the Android layer.
 */
final class ImporterDescriptor {
    private final String id;
    private final String displayName;
    private final Set<DetectedFormat> formats;
    private final List<String> mimeTypes;
    private final List<String> extensions;

    ImporterDescriptor(String id, String displayName, Set<DetectedFormat> formats, List<String> mimeTypes,
            List<String> extensions) {
        if (id == null || id.isEmpty()) {
            throw new IllegalArgumentException(AppText.t("Импортёр без идентификатора", "Importer has no id"));
        }
        if (formats == null || formats.isEmpty()) {
            throw new IllegalArgumentException(AppText.fmt(
                    "Импортёр %s не объявляет форматы", "Importer %s declares no formats", id));
        }
        this.id = id;
        this.displayName = displayName == null ? id : displayName;
        this.formats = Collections.unmodifiableSet(EnumSet.copyOf(formats));
        this.mimeTypes = Collections.unmodifiableList(mimeTypes == null
                ? Collections.<String>emptyList() : mimeTypes);
        this.extensions = Collections.unmodifiableList(extensions == null
                ? Collections.<String>emptyList() : extensions);
    }

    String id() {
        return id;
    }

    String displayName() {
        if ("image".equals(id)) return AppText.t("изображение", "image");
        if ("text".equals(id)) return AppText.t("текст", "text");
        return displayName;
    }

    Set<DetectedFormat> formats() {
        return formats;
    }

    List<String> mimeTypes() {
        return mimeTypes;
    }

    List<String> extensions() {
        return extensions;
    }

    boolean supports(DetectedFormat format) {
        return format != null && formats.contains(format);
    }

    boolean supportsMime(String mime) {
        if (mime == null || mime.isEmpty()) return true;
        String m = mime.toLowerCase(java.util.Locale.ROOT);
        for (String declared : mimeTypes) {
            if (declared.equalsIgnoreCase(m)) return true;
            if (declared.endsWith("/*") && m.startsWith(declared.substring(0, declared.length() - 1))) {
                return true;
            }
        }
        return false;
    }

    boolean supportsExtension(String name) {
        if (name == null || name.isEmpty()) return true;
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) return true;    // no extension is not a mismatch
        String ext = name.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
        return extensions.contains(ext);
    }

    static Set<DetectedFormat> setOf(DetectedFormat... formats) {
        return EnumSet.copyOf(Arrays.asList(formats));
    }
}