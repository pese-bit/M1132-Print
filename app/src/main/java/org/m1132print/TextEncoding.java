package org.m1132print;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * Decodes a plain-text document without guessing a legacy code page.
 *
 * Supported: UTF-8 (with or without BOM), UTF-16LE and UTF-16BE with BOM. Anything that is not valid in one
 * of those is rejected with a readable message instead of being decoded as windows-1251 "just in case":
 * a silently mis-decoded Cyrillic document would print as garbage.
 *
 * Pure Java on purpose: covered by host tests.
 */
final class TextEncoding {
    static final class Decoded {
        private final String text;
        private final Charset charset;
        private final boolean bom;

        Decoded(String text, Charset charset, boolean bom) {
            this.text = text;
            this.charset = charset;
            this.bom = bom;
        }

        String text() {
            return text;
        }

        Charset charset() {
            return charset;
        }

        boolean hadBom() {
            return bom;
        }
    }

    private TextEncoding() {}

    static String read(File file, ImportLimits limits) throws IOException {
        long length = file.length();
        int max = limits.maxTextChars();
        // UTF-8 needs at most three bytes per UTF-16 code unit plus an optional three-byte BOM.
        // UTF-16 with BOM fits the same bound. Reject before allocating the input buffer.
        if (length > limits.maxInputBytes() || length > Integer.MAX_VALUE)
            throw new IOException(AppText.t("Файл превышает лимит размера", "The file exceeds the size limit"));
        if (length > 3L * max + 3) throw tooLong(max);
        byte[] bytes = new byte[(int) length];
        try (FileInputStream in = new FileInputStream(file)) {
            for (int offset = 0; offset < bytes.length;) {
                int n = in.read(bytes, offset, bytes.length - offset);
                if (n <= 0) throw new IOException(AppText.t(
                        "Не удалось полностью прочитать текст", "Could not read the whole text"));
                offset += n;
            }
            if (in.read() != -1) throw new IOException(AppText.t(
                    "Размер файла изменился при чтении", "The file size changed while reading"));
        }
        try {
            String value = decode(bytes).text();
            if (value.length() > max) throw tooLong(max);
            if (value.indexOf('\0') >= 0) throw new IOException(AppText.t(
                    "Текст содержит нулевой символ", "The text contains a NUL character"));
            return value;
        } catch (IllegalArgumentException e) {
            throw new IOException(e.getMessage(), e);
        }
    }

    private static IOException tooLong(int max) {
        return new IOException(AppText.fmt(
                "Текст больше лимита %d символов", "The text exceeds the limit of %d characters", max));
    }

    /** @throws IllegalArgumentException when the bytes are not valid UTF-8/UTF-16 text */
    static Decoded decode(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return new Decoded("", StandardCharsets.UTF_8, false);

        if (startsWith(bytes, 0xEF, 0xBB, 0xBF)) {
            return new Decoded(strict(bytes, 3, StandardCharsets.UTF_8), StandardCharsets.UTF_8, true);
        }
        if (startsWith(bytes, 0xFF, 0xFE)) {
            return new Decoded(strict(bytes, 2, StandardCharsets.UTF_16LE), StandardCharsets.UTF_16LE, true);
        }
        if (startsWith(bytes, 0xFE, 0xFF)) {
            return new Decoded(strict(bytes, 2, StandardCharsets.UTF_16BE), StandardCharsets.UTF_16BE, true);
        }
        return new Decoded(strict(bytes, 0, StandardCharsets.UTF_8), StandardCharsets.UTF_8, false);
    }

    /** Quick content check used by the importer registry: valid UTF-8 and no NUL bytes. */
    static boolean looksLikeText(byte[] bytes) {
        return looksLikeText(bytes, bytes == null ? 0 : bytes.length);
    }

    static boolean looksLikeText(byte[] bytes, int length) {
        if (bytes == null || length <= 0) return false;
        if (startsWith(bytes, 0xEF, 0xBB, 0xBF) || startsWith(bytes, 0xFF, 0xFE)
                || startsWith(bytes, 0xFE, 0xFF)) {
            return true;
        }
        for (int i = 0; i < length; i++) {
            if (bytes[i] == 0) return false;
        }
        // The head may end in the middle of a multi-byte character; drop up to three trailing bytes.
        for (int trim = 0; trim <= 3 && trim < length; trim++) {
            try {
                strict(bytes, 0, StandardCharsets.UTF_8, length - trim);
                return true;
            } catch (IllegalArgumentException notUtf8) {
                // try a shorter head
            }
        }
        return false;
    }

    private static String strict(byte[] bytes, int offset, Charset charset) {
        return strict(bytes, offset, charset, bytes.length);
    }

    private static String strict(byte[] bytes, int offset, Charset charset, int end) {
        try {
            return charset.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes, offset, end - offset))
                    .toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException(AppText.t(
                    "Текст не в UTF-8/UTF-16. Пересохраните файл в UTF-8 — "
                            + "кодировка не угадывается, чтобы не напечатать мусор.",
                    "The text is not UTF-8/UTF-16. Save the file again as UTF-8 — "
                            + "the encoding is not guessed to avoid printing garbage."), e);
        }
    }

    private static boolean startsWith(byte[] bytes, int... prefix) {
        if (bytes.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) {
            if ((bytes[i] & 0xFF) != prefix[i]) return false;
        }
        return true;
    }
}
