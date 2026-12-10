package com.sifat.sboost;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

/**
 * Floating overlay pill: RAM usage + SoC temperature + current profile.
 * FPS is best-effort via root SurfaceFlinger latency parsing; on builds
 * where that returns nothing useful the FPS field is simply not shown
 * (documented in README).
 */
public class OverlayService extends Service {

    private WindowManager wm;
    private TextView pill;
    private Handler handler;
    private boolean running = false;

    private volatile String tempText = "--°C";
    private volatile String modeText = "…";
    private volatile String fpsText = null; // null = unavailable, hidden

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (running) return START_STICKY;
        running = true;
        startForegroundWithNotification();
        showPill();
        handler = new Handler(Looper.getMainLooper());
        handler.post(uiTick);
        new Thread(rootLoop, "sboost-overlay-root").start();
        return START_STICKY;
    }

    private void startForegroundWithNotification() {
        String channelId = "sboost_overlay";
        NotificationManager nm = (NotificationManager)
                getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null && Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(channelId,
                    Strings.get(this, "overlay_channel"), NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, channelId)
                : new Notification.Builder(this);
        Notification n = b.setContentTitle(Strings.get(this, "overlay_notif_title"))
                .setContentText(Strings.get(this, "overlay_notif_text"))
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1001, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(1001, n);
        }
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private void showPill() {
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        pill = new TextView(this);
        pill.setLayoutDirection(Strings.isRtl(Strings.lang(this))
                ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        pill.setTextColor(Color.rgb(242, 244, 248));
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        pill.setPadding(dp(12), dp(7), dp(12), dp(7));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(215, 14, 17, 22));
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), Color.argb(160, 245, 181, 68));
        pill.setBackground(bg);
        pill.setText("SBoost …");

        final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = dp(12);
        lp.y = dp(90);

        // drag to move
        pill.setOnTouchListener(new View.OnTouchListener() {
            private int startX, startY;
            private float touchX, touchY;
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = lp.x; startY = lp.y;
                        touchX = e.getRawX(); touchY = e.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        lp.x = startX + (int) (e.getRawX() - touchX);
                        lp.y = startY + (int) (e.getRawY() - touchY);
                        try { wm.updateViewLayout(pill, lp); } catch (Exception ignored) {}
                        return true;
                }
                return false;
            }
        });

        try {
            wm.addView(pill, lp);
        } catch (Exception e) {
            stopSelf();
        }
    }

    private final Runnable uiTick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            ActivityManager am = (ActivityManager)
                    getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            long usedMb = (mi.totalMem - mi.availMem) / (1024 * 1024);
            long totalMb = mi.totalMem / (1024 * 1024);
            StringBuilder sb = new StringBuilder();
            sb.append("⚡ ").append(modeText)
              .append("  ·  ").append(Strings.get(OverlayService.this, "ram_label")).append(" ").append(usedMb).append('/').append(totalMb).append(" MB")
              .append("  ·  ").append(tempText);
            if (fpsText != null) sb.append("  ·  ").append(fpsText);
            pill.setText(sb.toString());
            handler.postDelayed(this, 1000);
        }
    };

    /** Root reads every 3s: SoC temp, current profile, best-effort FPS. */
    private final Runnable rootLoop = new Runnable() {
        @Override
        public void run() {
            while (running) {
                try {
                    String cmd =
                            "cat " + SBoostConfig.STATE_PATH + " 2>/dev/null; "
                            + "echo ---TEMP---; "
                            + "for z in /sys/class/thermal/thermal_zone*; do "
                            + "echo \"$(cat $z/type 2>/dev/null) $(cat $z/temp 2>/dev/null)\"; done; "
                            + "echo ---FPS---; "
                            + "dumpsys SurfaceFlinger --latency 2>/dev/null | head -40";
                    RootShell.Result r = RootShell.run(cmd, 8000);
                    if (r.ok()) parseRootOutput(r.output);
                } catch (Exception ignored) {
                }
                try { Thread.sleep(3000); } catch (InterruptedException e) { return; }
            }
        }
    };

    private void parseRootOutput(String out) {
        String[] parts = out.split("---TEMP---|---FPS---");
        if (parts.length >= 1) {
            for (String line : parts[0].split("\n")) {
                if (line.startsWith("current_profile=")) {
                    modeText = prettyProfile(this, line.substring(16).trim());
                }
            }
        }
        if (parts.length >= 2) {
            int best = -1;
            for (String line : parts[1].split("\n")) {
                String[] f = line.trim().split("\\s+");
                if (f.length < 2) continue;
                String type = f[0].toLowerCase();
                if (!(type.contains("cpu") || type.contains("soc")
                        || type.contains("tsens") || type.contains("cluster")
                        || type.contains("gold") || type.contains("silver"))) continue;
                try {
                    long t = Long.parseLong(f[1]);
                    if (t > 1000) t /= 1000;
                    if (t >= 0 && t <= 130 && t > best) best = (int) t;
                } catch (NumberFormatException ignored) {
                }
            }
            if (best >= 0) tempText = best + "°C";
        }
        if (parts.length >= 3) {
            fpsText = parseFps(parts[2]);
        }
    }

    /** SurfaceFlinger latency rows: three ns timestamps per frame. */
    private String parseFps(String block) {
        long prev = -1;
        double totalMs = 0;
        int frames = 0;
        for (String line : block.split("\n")) {
            String[] f = line.trim().split("\\s+");
            if (f.length < 3) continue;
            try {
                long present = Long.parseLong(f[1]);
                if (present <= 0) continue;
                if (prev > 0) {
                    double ms = (present - prev) / 1_000_000.0;
                    if (ms > 1 && ms < 200) {
                        totalMs += ms;
                        frames++;
                    }
                }
                prev = present;
            } catch (NumberFormatException ignored) {
            }
        }
        if (frames >= 5 && totalMs > 0) {
            int fps = (int) Math.round(1000.0 / (totalMs / frames));
            if (fps >= 5 && fps <= 240) return fps + " FPS";
        }
        return null; // unavailable on this build - hidden, see README
    }

    static String prettyProfile(Context ctx, String p) {
        switch (p) {
            case "performance": return Strings.get(ctx, "profile_performance");
            case "battery": return Strings.get(ctx, "profile_battery");
            default: return Strings.get(ctx, "profile_balanced");
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        if (handler != null) handler.removeCallbacks(uiTick);
        if (wm != null && pill != null) {
            try { wm.removeView(pill); } catch (Exception ignored) {}
        }
        super.onDestroy();
    }
}
