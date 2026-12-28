package org.m1132print;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import java.io.Closeable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * USB Printer Class (bInterfaceClass 7) access through the Android USB Host API; no root needed.
 *
 * Interface selection: the printer exposes class 7 only after HP Smart Install is disabled; while it is
 * on, the device shows up as a mass-storage "CD drive" (class 8) and there is nothing to print to.
 *
 * This class knows only bytes and endpoints: it never decides which printer may receive XQX - that is
 * {@link PrinterProfile}'s job in {@link org.m1132print.UsbPrinter#find}.
 */
final class UsbPrinter implements Closeable {
    private UsbDeviceConnection conn;
    private UsbInterface intf;
    private UsbEndpoint epOut;
    private UsbEndpoint epIn;

    // ------------------------------------------------------------------ discovery

    private static UsbEndpoint bulk(UsbInterface f, int direction) {
        for (int i = 0; i < f.getEndpointCount(); i++) {
            UsbEndpoint e = f.getEndpoint(i);
            if (e.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK && e.getDirection() == direction) return e;
        }
        return null;
    }

    /** Printer-class interface with a bulk OUT endpoint; prefers the bidirectional one (protocol 2). */
    static UsbInterface findPrinterInterface(UsbDevice d) {
        UsbInterface best = null;
        for (int i = 0; i < d.getInterfaceCount(); i++) {
            UsbInterface f = d.getInterface(i);
            if (f.getInterfaceClass() != UsbConstants.USB_CLASS_PRINTER) continue;
            if (bulk(f, UsbConstants.USB_DIR_OUT) == null) continue;
            if (best == null || (f.getInterfaceProtocol() == 2 && best.getInterfaceProtocol() != 2)) best = f;
        }
        return best;
    }

    /**
     * The single device allowed to receive XQX: it must match the validated {@link PrinterProfile} and
     * expose a Printer Class interface. There is deliberately no fallback to another HP device or to an
     * arbitrary Printer Class device - that would send a foreign print language to an unknown printer.
     */
    static UsbDevice find(UsbManager m) {
        for (UsbDevice d : m.getDeviceList().values()) {
            if (!PrinterProfile.M1132.matches(d.getVendorId(), d.getProductId())) continue;
            if (findPrinterInterface(d) != null) return d;
        }
        return null;
    }

    /** An HP device without a printer interface: almost certainly a printer still in Smart Install mode. */
    static UsbDevice findSmartInstallSuspect(UsbManager m) {
        for (UsbDevice d : m.getDeviceList().values()) {
            if (d.getVendorId() == PrinterProfile.M1132.vendorId && findPrinterInterface(d) == null) return d;
        }
        return null;
    }

    static String describe(UsbDevice d) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT, "%04x:%04x", d.getVendorId(), d.getProductId()));
        for (int i = 0; i < d.getInterfaceCount(); i++) {
            UsbInterface f = d.getInterface(i);
            sb.append(String.format(Locale.ROOT, " [if%d alt%d class=%d sub=%d proto=%d]", f.getId(), f.getAlternateSetting(),
                    f.getInterfaceClass(), f.getInterfaceSubclass(), f.getInterfaceProtocol()));
        }
        return sb.toString();
    }

    /** Every attached USB device, for the diagnostics log when the profile match fails. */
    static String describeAll(UsbManager m) {
        StringBuilder sb = new StringBuilder();
        for (UsbDevice d : m.getDeviceList().values()) {
            String name = d.getDeviceName();
            sb.append(sb.length() == 0 ? "" : "\n").append(name == null ? "?" : name).append(": ").append(describe(d));
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ connection

    void open(UsbManager m, UsbDevice d, PrinterProfile profile) throws IOException {
        if (!profile.matches(d.getVendorId(), d.getProductId())) {
            throw new IOException(AppText.t("Подключённое устройство не подходит: нужен принтер ",
                    "The connected device is not supported: a printer is required: ")
                    + profile.displayName + " ("
                    + String.format(Locale.ROOT, "%04x:%04x", profile.vendorId, profile.productId)
                    + ")" + AppText.t(". Печать не запущена.", ". Printing did not start."));
        }
        intf = findPrinterInterface(d);
        if (intf == null) throw new IOException(AppText.t("У подключённого устройства нет интерфейса принтера.",
                    "The connected device has no printer interface."));
        conn = m.openDevice(d);
        if (conn == null) throw new IOException(AppText.t("Нет доступа к принтеру. Разрешите подключение и повторите.",
                    "No access to the printer. Allow the connection and try again."));
        if (!conn.claimInterface(intf, true)) {
            close();
            throw new IOException(AppText.t("Не удалось занять принтер: возможно, он уже используется другим приложением.",
                    "Could not claim the printer: another app may already be using it."));
        }
        if (intf.getAlternateSetting() != 0 && !conn.setInterface(intf)) {
            close();
            throw new IOException(AppText.t("Не удалось переключить режим USB-интерфейса принтера.",
                    "Could not switch the printer USB interface mode."));
        }
        epOut = bulk(intf, UsbConstants.USB_DIR_OUT);
        epIn = bulk(intf, UsbConstants.USB_DIR_IN);
    }

    boolean hasIn() {
        return epIn != null;
    }

    /**
     * Sends everything, in chunks. A timeout, error or zero-progress result is fatal for the job:
     * bulkTransfer cannot say how many bytes went out before it gave up, so retrying would corrupt the
     * stream. Short writes are continued from where the device stopped.
     *
     * @return bytes accepted by the device (the full {@code len} on success)
     */
    long write(byte[] b, int off, int len, int timeoutMs) throws IOException {
        return write(b, off, len, timeoutMs, null, null);
    }

    /**
     * Same as {@link #write(byte[], int, int, int)}, reporting every accepted chunk so a caller keeps an
     * accurate byte count when the transfer later fails or is cancelled.
     */
    long write(byte[] b, int off, int len, int timeoutMs, BulkTransferWriter.Cancellation cancellation,
            BulkTransferWriter.Progress progress)
            throws IOException {
        final UsbDeviceConnection c = conn;
        final UsbEndpoint out = epOut;
        if (c == null || out == null) throw new IOException(AppText.t("Принтер не подключён.",
                "The printer is not connected."));
        return BulkTransferWriter.write(new BulkTransferWriter.Sink() {
            @Override
            public int transfer(byte[] buffer, int offset, int length, int timeout) {
                return c.bulkTransfer(out, buffer, offset, length, timeout);
            }
        }, b, off, len, timeoutMs, cancellation, progress);
    }

    /** Reads whatever the printer reports on the IN endpoint; returns bytes read, or <= 0 on timeout. */
    int readIn(byte[] buf, int timeoutMs) {
        UsbDeviceConnection c = conn;
        UsbEndpoint in = epIn;
        return c == null || in == null ? -1 : c.bulkTransfer(in, buf, buf.length, timeoutMs);
    }

    /** USB Printer Class GET_PORT_STATUS: bit5 paper empty, bit4 selected, bit3 NOT error. -1 if unsupported. */
    int portStatus() {
        UsbDeviceConnection c = conn;
        if (c == null || intf == null) return -1;
        byte[] b = new byte[1];
        int r = c.controlTransfer(0xA1, 0x01, 0, intf.getId(), b, 1, 2000);
        return r == 1 ? (b[0] & 0xFF) : -1;
    }

    /** IEEE 1284 device ID string (MFG:...;MDL:...;), or null. */
    String deviceId() {
        UsbDeviceConnection c = conn;
        if (c == null || intf == null) return null;
        byte[] b = new byte[1024];
        int r = c.controlTransfer(0xA1, 0x00, 0, (intf.getId() << 8) | intf.getAlternateSetting(), b, b.length, 2000);
        if (r < 3) return null;
        int len = ((b[0] & 0xFF) << 8) | (b[1] & 0xFF);          // big endian per spec ...
        if (len < 2 || len > r) len = ((b[1] & 0xFF) << 8) | (b[0] & 0xFF);   // ... some printers send little endian
        if (len < 2 || len > r) len = r;
        return new String(b, 2, len - 2, StandardCharsets.ISO_8859_1).trim();
    }

    @Override
    public void close() {
        UsbDeviceConnection c = conn;
        conn = null;
        if (c != null) {
            try {
                if (intf != null) c.releaseInterface(intf);
            } finally {
                c.close();
            }
        }
    }
}
