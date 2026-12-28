package org.m1132print;

import android.app.PendingIntent;
import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Process-wide USB printer discovery and permission, so the activity is not the owner of the USB state.
 *
 * Only the validated {@link PrinterProfile} is accepted; there is no fallback to another HP device or to an
 * arbitrary Printer Class interface. The manager also watches attach/detach so a running job can be stopped
 * when the cable is pulled.
 */
final class PrinterManager {
    private static final String ACTION_PERMISSION = "org.m1132print.USB_PERMISSION";

    interface Listener {
        void onPrinterChanged();
    }

    private final Context context;
    private final UsbManager usb;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    private UsbDevice device;
    private boolean permissionRequested;
    private boolean deniedOnce;
    private String status = "";

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent intent) {
            String action = intent.getAction();
            if (ACTION_PERMISSION.equals(action)) {
                permissionRequested = false;
                if (!intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                    deniedOnce = true;
                    status = AppText.t(
                            "Нужен доступ к принтеру. Нажмите «Найти принтер» и разрешите подключение.",
                            "Printer access is required. Tap “Find printer” and allow the connection.");
                }
            }
            refresh();
        }
    };

    // The receiver is registered with RECEIVER_NOT_EXPORTED on API 33+; on older releases that flag does not
    // exist yet and the platform has no replacement, so lint's "unspecified flag" does not apply there.
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    PrinterManager(Context appContext) {
        context = appContext;
        usb = (UsbManager) appContext.getSystemService(Context.USB_SERVICE);
        IntentFilter filter = new IntentFilter(ACTION_PERMISSION);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if (Build.VERSION.SDK_INT >= 33) {
            appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            appContext.registerReceiver(receiver, filter);
        }
        refresh();
    }

    void addListener(Listener l) {
        if (l != null) listeners.add(l);
    }

    void removeListener(Listener l) {
        listeners.remove(l);
    }

    /** Re-enumerates USB and recomputes {@link #status()}. Safe to call from any thread. */
    void refresh() {
        final UsbDevice found = UsbPrinter.find(usb);
        final String newStatus;
        if (found == null) {
            UsbDevice suspect = UsbPrinter.findSmartInstallSuspect(usb);
            if (suspect != null) {
                newStatus = AppText.t(
                        "Принтер определился как дисковод HP Smart Install. Один раз отключите "
                                + "Smart Install утилитой HP и подключите кабель снова.",
                        "The printer appeared as an HP Smart Install drive. Run the HP utility once "
                                + "to disable Smart Install, then reconnect the cable.");
            } else {
                newStatus = AppText.t(
                        "Принтер не найден. Проверьте кабель OTG и питание принтера.",
                        "Printer not found. Check the OTG cable and printer power.");
            }
        } else if (!usb.hasPermission(found)) {
            newStatus = permissionRequested
                    ? AppText.t("Ожидаем разрешение на доступ к принтеру…",
                            "Waiting for printer access permission…")
                    : AppText.t("Нужен доступ к принтеру. Нажмите «Найти принтер».",
                            "Printer access is required. Tap “Find printer”.");
        } else {
            newStatus = AppText.t("Принтер подключён по USB.", "Printer connected via USB.");
        }
        device = found;
        status = newStatus;
        notifyChanged();
    }

    /**
     * Asks for USB permission without prompting again after an explicit refusal. The user can still retry
     * with the "find printer" button, which calls {@link #requestPermission()} directly.
     */
    void autoRequestPermission() {
        if (device != null && !usb.hasPermission(device) && !deniedOnce && !permissionRequested) {
            requestPermission();
        }
    }

    /** Asks the system for USB permission for the profile device; the answer arrives via the receiver. */
    void requestPermission() {
        UsbDevice d = device;
        if (d == null) {
            refresh();
            d = device;
        }
        if (d == null) return;
        if (usb.hasPermission(d)) {
            refresh();
            return;
        }
        permissionRequested = true;
        status = AppText.t("Ожидаем разрешение на доступ к принтеру…",
                "Waiting for printer access permission…");
        notifyChanged();
        int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
        Intent intent = new Intent(ACTION_PERMISSION).setPackage(context.getPackageName());
        usb.requestPermission(d, PendingIntent.getBroadcast(context, 0, intent, flags));
    }

    /** The profile device, or null when it is not attached. */
    UsbDevice device() {
        return device;
    }

    boolean ready() {
        return device != null && usb.hasPermission(device);
    }

    String status() {
        return status;
    }

    /** Human-readable USB inventory for the diagnostics log. */
    String describeAttached() {
        UsbDevice d = device;
        if (d != null) return UsbPrinter.describe(d);
        String all = UsbPrinter.describeAll(usb);
        return all.isEmpty() ? "" : all.replace("\n", "; ");
    }

    private void notifyChanged() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            dispatch();
        } else {
            main.post(new Runnable() {
                @Override
                public void run() {
                    dispatch();
                }
            });
        }
    }

    private void dispatch() {
        for (Listener l : listeners) l.onPrinterChanged();
    }
}
