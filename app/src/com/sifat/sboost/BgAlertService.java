package com.sifat.sboost;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import java.util.HashSet;
import java.util.Set;

/**
 * Long-running background app alert (v0.1.4).
 * Polls the root process list once a minute (battery-light); a user app
 * whose process has been alive in the background for over 30 minutes
 * triggers one notification naming the app and its runtime.
 * Excluded: system apps, SBoost itself, the current foreground app,
 * and per-app boost-selected apps (the user chose those).
 */
public class BgAlertService extends Service {

    static final long THRESHOLD_SEC = 30 * 60;
    private static final String CHANNEL = "sboost_bg_alert";
    private volatile boolean running = false;
    private final Set<String> alerted = new HashSet<>();

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (running) return START_STICKY;
        running = true;
        startForegroundWithNotification();
        new Thread(loop, "sboost-bg-alert").start();
        return START_STICKY;
    }

    private void startForegroundWithNotification() {
        NotificationManager nm = (NotificationManager)
                getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null && Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL,
                    Strings.get(this, "bg_alert_channel"),
                    NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(ch);
            NotificationChannel alerts = new NotificationChannel(
                    CHANNEL + "_alerts",
                    Strings.get(this, "bg_alert_channel"),
                    NotificationManager.IMPORTANCE_DEFAULT);
            nm.createNotificationChannel(alerts);
        }
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 1, open,
                PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        Notification n = b.setContentTitle(Strings.get(this, "bg_alert_notif_title"))
                .setContentText(Strings.get(this, "bg_alert_notif_text"))
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1002, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(1002, n);
        }
    }

    private final Runnable loop = new Runnable() {
        @Override
        public void run() {
            while (running) {
                try { checkOnce(); } catch (Exception ignored) {}
                try { Thread.sleep(60_000); }
                catch (InterruptedException e) { return; }
            }
        }
    };

    private void checkOnce() {
        SBoostConfig config = SBoostConfig.loadBlocking();
        if (!config.bgAlert) {
            stopSelf();
            return;
        }
        String foreground = "";
        RootShell.Result st = RootShell.run(
                "grep -m1 '^foreground=' " + SBoostConfig.STATE_PATH
                + " 2>/dev/null | cut -d= -f2", 6000);
        if (st.ok()) foreground = st.output.trim();

        ProcList.Result procs = ProcList.fetchBlocking();
        PackageManager pm = getPackageManager();
        Set<String> stillRunning = new HashSet<>();
        for (ProcList.Entry e : procs.entries) {
            stillRunning.add(e.pkg);
            if (e.runtimeSec < THRESHOLD_SEC) continue;
            if (e.pkg.equals(getPackageName())) continue;
            if (e.pkg.equals(foreground)) continue;
            if (config.apps.containsKey(e.pkg)) continue;
            if (alerted.contains(e.pkg)) continue;
            ApplicationInfo ai;
            try {
                ai = pm.getApplicationInfo(e.pkg, 0);
            } catch (Exception ex) {
                continue; // not an installed user-visible package
            }
            if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
            String label = pm.getApplicationLabel(ai).toString();
            notifyLongRunning(e.pkg, label, e.runtimeSec);
            alerted.add(e.pkg);
        }
        // forget apps that stopped, so a future long run alerts again
        alerted.retainAll(stillRunning);
    }

    private void notifyLongRunning(String pkg, String label, long runtimeSec) {
        NotificationManager nm = (NotificationManager)
                getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, pkg.hashCode(),
                open, PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL + "_alerts")
                : new Notification.Builder(this);
        Notification n = b
                .setContentTitle(Strings.get(this, "bg_alert_title"))
                .setContentText(Strings.get(this, "bg_alert_body",
                        label, ProcList.formatRuntime(runtimeSec)))
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
        try {
            nm.notify(2000 + (pkg.hashCode() & 0x3FF), n);
        } catch (SecurityException ignored) {
            // POST_NOTIFICATIONS not granted - nothing to do
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        super.onDestroy();
    }
}
