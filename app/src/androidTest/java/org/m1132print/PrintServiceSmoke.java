package org.m1132print;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Instrumentation;
import android.app.NotificationManager;
import android.content.Intent;
import android.hardware.usb.UsbManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Opt-in device test. Run only on an idle phone with USB permission already granted. */
public final class PrintServiceSmoke extends Instrumentation {
    private boolean enabled;
    private boolean inspectPending;
    private boolean stopAfterTransfer;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        enabled = args != null && "yes".equals(args.getString("cancelBeforeService"));
        inspectPending = args != null && "yes".equals(args.getString("inspectPending"));
        stopAfterTransfer = args != null && "yes".equals(args.getString("stopAfterTransfer"));
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        int code = Activity.RESULT_CANCELED;
        try {
            check((enabled ? 1 : 0) + (inspectPending ? 1 : 0) + (stopAfterTransfer ? 1 : 0) == 1,
                    "Choose exactly one: cancelBeforeService, inspectPending or stopAfterTransfer");
            Activity activity = startActivitySync(new Intent(getTargetContext(), MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            PrintApp app = (PrintApp) activity.getApplication();
            PrintJobManager jobs = app.jobs();
            if (inspectPending) {
                result.putString("stream", inspectPending(app, jobs));
            } else if (stopAfterTransfer) {
                result.putString("stream", testServiceLoss(app, jobs));
            } else {
                testCancellation(app, jobs);
                result.putString("stream", "PASS cancelled before transfer, 0 bytes, service stopped\n");
            }
            code = Activity.RESULT_OK;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            result.putString("stream", "FAIL interrupted\n");
        } catch (IOException | RuntimeException | AssertionError failure) {
            result.putString("stream", "FAIL " + failure + "\n");
        }
        finish(code, result);
    }

    // Consumes pending replies. Never write to Bulk OUT or log the printer's raw text.
    private static String inspectPending(PrintApp app, PrintJobManager jobs) throws IOException {
        check(jobs.beginExternalAccess(), "Printer busy");
        try (UsbPrinter usb = new UsbPrinter()) {
            check(app.printers().ready(), "Printer unavailable");
            PrinterProfile profile = PrinterProfile.M1132;
            usb.open(app.getSystemService(UsbManager.class), app.printers().device(), profile);
            check(profile.deviceIdAccepted(usb.deviceId()) && usb.hasIn(), "Unexpected printer or no IN");
            PjlStatus status = new PjlStatus();
            byte[] buffer = new byte[4096];
            int total = 0;
            for (int i = 0; i < 16; i++) {
                int n = usb.readIn(buffer, 500);
                if (n <= 0) break;
                total += n;
                status.feed(buffer, n);
            }
            return "Pending IN bytes=" + total + " end=" + status.jobEnded()
                    + " rejected=" + status.jobRejected() + " code=" + status.lastCode() + "\n";
        } finally {
            jobs.endExternalAccess();
        }
    }

    private void testCancellation(PrintApp app, PrintJobManager jobs) {
        runOnMainSync(() -> startAndCancel(app, jobs));
        checkCancelled(jobs);
        // Let the pending service start, shutdown and any asynchronous system error arrive.
        SystemClock.sleep(PrintJobManager.SERVICE_START_TIMEOUT_MS + 2000);
        waitForIdleSync();
        checkCancelled(jobs);
        checkStopped(app);
    }

    // Sends one real page. Stop only the service; the production onDestroy must cancel the job.
    private String testServiceLoss(PrintApp app, PrintJobManager jobs) throws InterruptedException {
        CountDownLatch terminal = new CountDownLatch(1);
        class Probe implements PrintJobManager.Listener {
            boolean requested;
            boolean stopped;
            long bytes;
            @Override public void onProgress(PrintProgress p) {
                if (p.isTerminal()) {
                    jobs.removeListener(this);
                    terminal.countDown();
                    return;
                }
                if (!requested && p.state() == PrintJobState.AWAITING_DEVICE && p.bytesSent() > 0) {
                    requested = true;
                    bytes = p.bytesSent();
                    stopped = app.stopService(new Intent(app, PrintJobService.class));
                }
            }
        }
        Probe probe = new Probe();
        try {
            runOnMainSync(() -> {
                startPage(app, jobs, "SERVICE STOP");
                jobs.addListener(probe);
            });
            if (!terminal.await(45, TimeUnit.SECONDS)) {
                runOnMainSync(() -> {
                    if (terminal.getCount() != 0) jobs.cancel();
                });
                boolean ended = terminal.await(35, TimeUnit.SECONDS);
                throw new IllegalStateException("Service loss timeout; cleanup completed=" + ended);
            }
            waitForIdleSync();
            PrintProgress p = jobs.current();
            check(probe.stopped && !jobs.isBusy() && p.bytesSent() == probe.bytes
                    && p.outcome() == JobOutcome.CANCELLED_WITH_DEVICE_STATE_UNKNOWN,
                    "Unexpected terminal: " + p.outcome() + ", bytes=" + p.bytesSent());
            checkStopped(app);
            check(jobs.beginExternalAccess(), "Printer reservation leaked");
            jobs.endExternalAccess();
            return "PASS service stopped after " + p.bytesSent() + " bytes, " + p.outcome() + "\n";
        } finally {
            runOnMainSync(() -> jobs.removeListener(probe));
        }
    }

    private static void checkStopped(PrintApp app) {
        ActivityManager am = app.getSystemService(ActivityManager.class);
        for (ActivityManager.RunningServiceInfo info : am.getRunningServices(Integer.MAX_VALUE)) {
            check(!PrintJobService.class.getName().equals(info.service.getClassName()),
                    "Print service still running");
        }
        NotificationManager nm = app.getSystemService(NotificationManager.class);
        for (StatusBarNotification notification : nm.getActiveNotifications()) {
            check(notification.getId() != PrintJobService.NOTIFICATION_ID,
                    "Print notification still active after service shutdown");
        }
    }

    private static void startAndCancel(PrintApp app, PrintJobManager jobs) {
        // onStartCommand runs on this same looper and cannot run between these calls.
        startPage(app, jobs, "Cancel test");
        jobs.cancel();
    }

    private static void startPage(PrintApp app, PrintJobManager jobs, String label) {
        check(app.printers().ready() && !jobs.isBusy(), "Printer unavailable or job busy");
        PrinterProfile profile = PrinterProfile.M1132;
        TestPageSource source = new TestPageSource(profile.geometry(), new String[]{label}, "");
        PrintSettings settings = PrintSettings.fromText("", 1, 1, 3, false,
                Rasterizer.Mode.THRESHOLD, 128);
        jobs.start(new PrintJobRequest(null, source, settings, profile, DetectedFormat.TEST));
    }

    private static void checkCancelled(PrintJobManager jobs) {
        PrintProgress p = jobs.current();
        check(!jobs.isBusy() && p.outcome() == JobOutcome.CANCELLED_BEFORE_TRANSFER
                && p.bytesSent() == 0, "Unexpected result: " + p.outcome() + ", " + p.bytesSent());
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new IllegalStateException(message);
    }
}
