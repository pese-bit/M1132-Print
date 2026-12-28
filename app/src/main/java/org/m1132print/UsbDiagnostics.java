package org.m1132print;

import android.content.Context;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Read-only USB inventory for the diagnostics screen.
 *
 * Descriptors are always available; the IEEE 1284 Device ID and GET_PORT_STATUS need the connection open, so
 * they are read only when permission is granted and no print job is running. The printer is opened, queried
 * and closed in one place, and any error is reported as text instead of failing the whole screen.
 *
 * Not covered by host tests: it talks to the Android USB stack. The report text it feeds is covered.
 */
final class UsbDiagnostics {
    private UsbDiagnostics() {}

    static final class Snapshot {
        final boolean attached;
        final boolean permitted;
        final String devicePath;
        final int vendorId;
        final int productId;
        final List<String> lines;
        final String deviceId;
        final int portStatus;

        Snapshot(boolean attached, boolean permitted, String devicePath, int vendorId, int productId,
                List<String> lines, String deviceId, int portStatus) {
            this.attached = attached;
            this.permitted = permitted;
            this.devicePath = devicePath;
            this.vendorId = vendorId;
            this.productId = productId;
            this.lines = lines;
            this.deviceId = deviceId;
            this.portStatus = portStatus;
        }

        static Snapshot absent() {
            return new Snapshot(false, false, null, 0, 0, Collections.<String>emptyList(), null, -1);
        }
    }

    /**
     * @param readIdentity open the device to read the Device ID and port status; the caller sets this false
     *                     while a job is running, because the job already owns the connection
     */
    static Snapshot collect(Context context, boolean readIdentity) {
        UsbManager usb = (UsbManager) context.getSystemService(Context.USB_SERVICE);
        if (usb == null) return Snapshot.absent();
        UsbDevice d = UsbPrinter.find(usb);
        if (d == null) return Snapshot.absent();

        boolean permitted = usb.hasPermission(d);
        List<String> lines = new ArrayList<>();
        String manufacturer = d.getManufacturerName();
        String product = d.getProductName();
        if (manufacturer != null || product != null) {
            lines.add(AppText.t("Производитель/модель: ", "Manufacturer/model: ")
                    + nonNull(manufacturer) + " / " + nonNull(product));
        }
        for (int i = 0; i < d.getInterfaceCount(); i++) {
            UsbInterface f = d.getInterface(i);
            lines.add(String.format(java.util.Locale.ROOT,
                    "if%d alt%d class=%d sub=%d proto=%d, endpoints=%d",
                    f.getId(), f.getAlternateSetting(), f.getInterfaceClass(), f.getInterfaceSubclass(),
                    f.getInterfaceProtocol(), f.getEndpointCount()));
            for (int e = 0; e < f.getEndpointCount(); e++) {
                UsbEndpoint endpoint = f.getEndpoint(e);
                lines.add(String.format(java.util.Locale.ROOT,
                        "  ep 0x%02x %s %s max=%d interval=%d", endpoint.getAddress(),
                        direction(endpoint.getDirection()), transferType(endpoint.getType()),
                        endpoint.getMaxPacketSize(), endpoint.getInterval()));
            }
        }

        String deviceId = null;
        int portStatus = -1;
        if (permitted && readIdentity) {
            UsbPrinter printer = new UsbPrinter();
            try {
                printer.open(usb, d, PrinterProfile.M1132);
                deviceId = printer.deviceId();
                portStatus = printer.portStatus();
            } catch (Exception e) {
                lines.add(AppText.t(
                        "Не удалось прочитать идентификатор и состояние принтера: ",
                        "Could not read the printer ID and status: ")
                        + (e.getMessage() == null ? e.toString() : e.getMessage()));
            } finally {
                printer.close();
            }
        } else if (!permitted) {
            lines.add(AppText.t(
                    "Нет доступа к принтеру: идентификатор и состояние не читаются.",
                    "No printer access: ID and status are not read."));
        } else {
            lines.add(AppText.t(
                    "Идёт печать: идентификатор и состояние не читаются, чтобы не мешать заданию.",
                    "Printing is in progress: ID and status are not read so the job is not disturbed."));
        }
        return new Snapshot(true, permitted, d.getDeviceName(), d.getVendorId(), d.getProductId(), lines,
                deviceId, portStatus);
    }

    private static String nonNull(String s) {
        return s == null ? "?" : s;
    }

    private static String direction(int direction) {
        return direction == UsbConstants.USB_DIR_IN ? "IN" : "OUT";
    }

    private static String transferType(int type) {
        switch (type) {
            case UsbConstants.USB_ENDPOINT_XFER_BULK:
                return "bulk";
            case UsbConstants.USB_ENDPOINT_XFER_INT:
                return "interrupt";
            case UsbConstants.USB_ENDPOINT_XFER_ISOC:
                return "iso";
            default:
                return "control";
        }
    }
}
