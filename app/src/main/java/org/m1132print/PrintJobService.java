package org.m1132print;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

/**
 * Foreground service of type {@code connectedDevice} that keeps the process alive while a job talks to the
 * USB printer, and exposes a cancel action in the notification.
 *
 * The job lives in {@link PrintJobManager}. Losing the foreground service requests cancellation of
 * its own session. Started only from the visible UI (the print button), which satisfies the background
 * start restrictions.
 */
public final class PrintJobService extends Service {
    private static final String TAG = "M1132Print";
    private static final String ACTION_CANCEL = "org.m1132print.action.CANCEL";
    private static final String EXTRA_SESSION_ID = "org.m1132print.extra.SESSION_ID";
    private static final long NO_SESSION = -1L;
    private static final String CHANNEL_ID = "print-job";
    static final int NOTIFICATION_ID = 1;
    // Lifecycle and progress callbacks run on the main thread. Retain no Service or Context.
    private static Object notificationOwner;
    private final Object notificationToken = new Object();

    private PrintJobManager manager;
    private long activeId = NO_SESSION;
    private PrintJobManager.Listener listener;
    private boolean foreground;

    static void start(Context c, long sessionId) {
        Intent i = new Intent(c, PrintJobService.class);
        i.putExtra(EXTRA_SESSION_ID, sessionId);
        // Called from the visible UI. startService avoids the fatal startForegroundService contract when
        // startForeground is refused; the service still promotes itself before any USB work starts.
        c.startService(i);
    }

    static void stop(Context c) {
        c.stopService(new Intent(c, PrintJobService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        manager = ((PrintApp) getApplication()).jobs();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        long sessionId = intent == null ? NO_SESSION : intent.getLongExtra(EXTRA_SESSION_ID, NO_SESSION);
        if (intent != null && intent.getAction() != null) {
            if (cancelAction(sessionId).equals(intent.getAction())) manager.cancel(sessionId);
            if (!manager.isBusy()) stopInForeground(startId);
            return START_NOT_STICKY;
        }
        if (!manager.owns(sessionId)) {
            if (!manager.isBusy()) stopInForeground(startId);
            return START_NOT_STICKY;
        }
        activeId = sessionId;
        foreground = startInForeground(manager.current());
        if (!foreground) {
            manager.serviceFailed(sessionId);
            stopInForeground(startId);
            return START_NOT_STICKY;
        }
        if (manager.serviceReady(sessionId) && manager.owns(sessionId)) subscribe();
        else if (!manager.isBusy()) stopInForeground(startId);
        return START_NOT_STICKY;
    }

    private void stopInForeground(int startId) {
        if (foreground) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            foreground = false;
        }
        stopSelf(startId);
    }

    private void subscribe() {
        if (listener != null) return;
        listener = new PrintJobManager.Listener() {
            @Override
            public void onProgress(PrintProgress p) {
                if (notificationOwner == notificationToken && !p.isTerminal() && manager.owns(activeId)) {
                    NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                    try {
                        if (nm != null) nm.notify(NOTIFICATION_ID, buildNotification(p));
                    } catch (RuntimeException e) {
                        Log.w(TAG, "Не удалось обновить уведомление", e);
                    }
                }
            }
        };
        manager.addListener(listener);
    }

    private void unsubscribe() {
        if (manager != null && listener != null) manager.removeListener(listener);
        listener = null;
    }

    @Override
    public void onDestroy() {
        unsubscribe();
        // A final notify() can race the system's removal between stopService and onDestroy.
        // A newer service may already have taken over the same notification ID.
        if (notificationOwner == notificationToken) {
            notificationOwner = null;
            try {
                getSystemService(NotificationManager.class).cancel(NOTIFICATION_ID);
            } catch (RuntimeException e) {
                Log.w(TAG, "Не удалось убрать уведомление печати", e);
            }
        }
        // A normal stop has already marked the session terminal. A late stop must not touch its successor.
        if (activeId != NO_SESSION) manager.cancel(activeId);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private boolean startInForeground(PrintProgress progress) {
        try {
            createChannel();
            Notification n = buildNotification(progress);
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            } else {
                startForeground(NOTIFICATION_ID, n);
            }
            notificationOwner = notificationToken;
            return true;
        } catch (RuntimeException e) {
            // Missing type permission on a misconfigured build, or a disallowed background start.
            Log.w(TAG, "startForeground не удался", e);
            return false;
        }
    }

    private static String cancelAction(long sessionId) {
        // Extras are not part of PendingIntent identity; include the entire id in the action.
        return ACTION_CANCEL + "." + sessionId;
    }

    private Notification buildNotification(PrintProgress progress) {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent cancel = PendingIntent.getService(this, (int) activeId,
                new Intent(this, PrintJobService.class).setAction(cancelAction(activeId))
                        .putExtra(EXTRA_SESSION_ID, activeId), PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle(progress.pagesTotal() == 0
                        ? AppText.t("Печать", "Printing")
                        : AppText.fmt("Печать: %d из %d", "Printing: %d of %d",
                                progress.pagesDone(),
                                Math.max(progress.pagesTotal(), progress.pagesDone())))
                .setContentText(progress.message())
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setProgress(0, 0, true);
        Notification.Action action = new Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                AppText.t("Остановить", "Stop"), cancel).build();
        b.addAction(action);
        return b.build();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                AppText.t("Печать", "Printing"), NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(AppText.t(
                "Прогресс и отмена печати на подключённом принтере",
                "Progress and cancellation of printing on the connected printer"));
        nm.createNotificationChannel(channel);
    }
}
