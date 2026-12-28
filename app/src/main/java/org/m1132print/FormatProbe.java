package org.m1132print;

/**
 * Identifies a document by its first bytes. The MIME type and file name a provider reports are hints only:
 * a PDF renamed to .jpg still has to be treated as a PDF, and an unknown byte stream must not be trusted
 * because its MIME type says "application/pdf".
 *
 * Pure Java on purpose: the signature rules are covered by host tests.
 */
final class FormatProbe {
    /** How far into the stream a PDF header may appear (the format allows leading junk). */
    static final int PDF_SEARCH_LIMIT = 1024;

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};

    private FormatProbe() {}

    /** @param head first bytes of the document; only the first {@code length} bytes are read */
    static DetectedFormat detect(byte[] head, int length) {
        if (head == null || length <= 0) return DetectedFormat.UNKNOWN;
        int n = Math.min(length, head.length);

        if (startsWith(head, n, PNG)) return DetectedFormat.PNG;
        if (n >= 3 && (head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xD8 && (head[2] & 0xFF) == 0xFF) {
            return DetectedFormat.JPEG;
        }
        if (startsWith(head, n, ascii("GIF87a")) || startsWith(head, n, ascii("GIF89a"))) {
            return DetectedFormat.GIF;
        }
        if (n >= 2 && head[0] == 'B' && head[1] == 'M') return DetectedFormat.BMP;
        if (n >= 12 && startsWith(head, n, ascii("RIFF"))
                && head[8] == 'W' && head[9] == 'E' && head[10] == 'B' && head[11] == 'P') {
            return DetectedFormat.WEBP;
        }
        if (indexOfPdfHeader(head, n) >= 0) return DetectedFormat.PDF;
        if (n >= 12 && head[4] == 'f' && head[5] == 't' && head[6] == 'y' && head[7] == 'p') {
            String brand = new String(head, 8, 4, java.nio.charset.StandardCharsets.US_ASCII);
            if ("avif".equals(brand) || "avis".equals(brand)) return DetectedFormat.AVIF;
            if ("heic".equals(brand) || "heix".equals(brand) || "hevc".equals(brand)
                    || "hevx".equals(brand) || "mif1".equals(brand) || "msf1".equals(brand)) {
                return DetectedFormat.HEIF;
            }
        }
        if (TextEncoding.looksLikeText(head, n)) return DetectedFormat.TEXT;
        return DetectedFormat.UNKNOWN;
    }

    private static int indexOfPdfHeader(byte[] b, int n) {
        int limit = Math.min(n, PDF_SEARCH_LIMIT) - 5;
        for (int i = 0; i <= limit; i++) {
            if (b[i] == '%' && b[i + 1] == 'P' && b[i + 2] == 'D' && b[i + 3] == 'F' && b[i + 4] == '-') {
                return i;
            }
        }
        return -1;
    }

    private static boolean startsWith(byte[] b, int n, byte[] prefix) {
        if (n < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) {
            if (b[i] != prefix[i]) return false;
        }
        return true;
    }

    private static byte[] ascii(String s) {
        return s.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    }

    /** Best-effort MIME type for a detected format, used in error messages and metadata. */
    static String mimeType(DetectedFormat format) {
        return format == null ? DetectedFormat.UNKNOWN.mimeType() : format.mimeType();
    }
}