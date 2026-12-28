package org.m1132print;

import java.util.Locale;

/**
 * The one USB printer this app is allowed to send XQX to.
 *
 * XQX is a raster language of the HP LaserJet M1120/M1132 family. Matching vendor/product ID alone does not
 * prove the printer understands it, so the allowlist is a single explicit profile that must be confirmed by
 * hardware evidence (see docs/PRINTING_AND_USB.md). Never widen this by falling back to "any HP device" or
 * "any USB Printer Class interface".
 *
 * Pure Java on purpose: the matching rules are covered by host tests.
 */
final class PrinterProfile {
    /** HP LaserJet Pro M1132 MFP; the M1132s of the same family is listed by upstream OpenPrinting. */
    static final PrinterProfile M1132 =
            new PrinterProfile(0x03F0, 0x042A, "HP LaserJet Pro M1132", "M1132", PageGeometry.A4_600);

    final int vendorId;
    final int productId;
    final String displayName;
    /** Case-insensitive model fragment expected in the IEEE 1284 Device ID. */
    private final String modelToken;
    private final PageGeometry geometry;

    private PrinterProfile(int vendorId, int productId, String displayName, String modelToken,
            PageGeometry geometry) {
        this.vendorId = vendorId;
        this.productId = productId;
        this.displayName = displayName;
        this.modelToken = modelToken;
        this.geometry = geometry;
    }

    PageGeometry geometry() {
        return geometry;
    }

    boolean matches(int vendorId, int productId) {
        return this.vendorId == vendorId && this.productId == productId;
    }

    /**
     * Checks the IEEE 1284 Device ID (MFG/MDL/CMD fields) against the profile.
     *
     * A missing or empty Device ID is not evidence of a different model: the USB Printer Class says the
     * request is optional, so it passes. A present ID that does not mention the model is a hard mismatch -
     * the profile has not been confirmed for that device and XQX must not be sent.
     */
    boolean deviceIdAccepted(String deviceId) {
        if (deviceId == null) return true;
        String normalized = deviceId.trim().toUpperCase(Locale.ROOT);
        if (normalized.isEmpty()) return true;
        return normalized.contains(modelToken);
    }
}
