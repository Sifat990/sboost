package com.sifat.sboost;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * SBoost AI companion app.
 * Dashboard (status + master mode), Apps (per-app boost select),
 * Settings (watcher, overlay, updates, log).
 * All privileged work goes through RootShell with fixed commands.
 */
public class MainActivity extends Activity {

    // palette
    private static final int BG = Color.rgb(14, 17, 22);
    private static final int CARD = Color.rgb(23, 28, 36);
    private static final int CARD_EDGE = Color.rgb(38, 45, 58);
    private static final int ACCENT = Color.rgb(245, 181, 68);
    private static final int GOLD = Color.rgb(232, 201, 122);
    private static final int TEXT = Color.rgb(242, 244, 248);
    private static final int MUTED = Color.rgb(154, 164, 178);
    private static final int GREEN = Color.rgb(62, 207, 142);
    private static final int RED = Color.rgb(255, 107, 107);

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    private SBoostConfig config = new SBoostConfig();
    private boolean configLoaded = false;
    private boolean suppressListeners = false;

    // device status (filled by refreshStatus)
    private boolean rootOk = false;
    private boolean modulePresent = false;
    private boolean moduleDisabled = false;
    private String moduleVersion = "";
    private boolean watcherRunning = false;
    private String currentProfile = "balanced";
    private String guardState = "none";
    private boolean safeMode = false;
    private String foregroundPkg = "";
    private int socTempC = -1;
    private int battTempC = -1;

    private LinearLayout content;
    private TextView[] tabViews = new TextView[3];
    private int currentTab = 0;
    private TextView headerStatus;
    private LinearLayout updateBanner;

    private final Runnable dashboardTicker = new Runnable() {
        @Override public void run() {
            if (currentTab == 0) refreshStatus(false);
            ui.postDelayed(this, 4000);
        }
    };

    // ------------------------------------------------------------ lifecycle
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildShell();
        loadConfigThenShow();
        maybeSilentUpdateCheck();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.removeCallbacks(dashboardTicker);
        ui.postDelayed(dashboardTicker, 4000);
        if (configLoaded) refreshStatus(false);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(dashboardTicker);
    }

    // ------------------------------------------------------------ shell UI
    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private GradientDrawable cardBg() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setCornerRadius(dp(16));
        g.setStroke(dp(1), CARD_EDGE);
        return g;
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(cardBg());
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        c.setLayoutParams(lp);
        return c;
    }

    private void buildShell() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        // header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(18), dp(18), dp(18), dp(6));
        TextView bolt = text("⚡", 26, ACCENT, true);
        header.addView(bolt);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(10), 0, 0, 0);
        titles.addView(text("SBoost AI", 22, TEXT, true));
        titles.addView(text("Smart performance · v" + Updater.CURRENT_VERSION_NAME,
                12, MUTED, false));
        header.addView(titles);
        root.addView(header);

        headerStatus = text("Checking device…", 12, MUTED, false);
        headerStatus.setPadding(dp(18), 0, dp(18), dp(10));
        root.addView(headerStatus);

        updateBanner = new LinearLayout(this);
        updateBanner.setOrientation(LinearLayout.VERTICAL);
        updateBanner.setVisibility(View.GONE);
        root.addView(updateBanner);

        // tab bar
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(dp(14), dp(4), dp(14), dp(10));
        String[] names = {"Dashboard", "Apps", "Settings"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView tab = text(names[i], 14, MUTED, true);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(0, dp(10), 0, dp(10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = dp(4); lp.rightMargin = dp(4);
            tab.setLayoutParams(lp);
            tab.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showTab(idx); }
            });
            tabViews[i] = tab;
            tabs.addView(tab);
        }
        root.addView(tabs);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), dp(2), dp(14), dp(24));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        paintTabs();
    }

    private void paintTabs() {
        for (int i = 0; i < 3; i++) {
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(12));
            if (i == currentTab) {
                g.setColor(Color.rgb(43, 36, 20));
                g.setStroke(dp(1), ACCENT);
                tabViews[i].setTextColor(ACCENT);
            } else {
                g.setColor(CARD);
                g.setStroke(dp(1), CARD_EDGE);
                tabViews[i].setTextColor(MUTED);
            }
            tabViews[i].setBackground(g);
        }
    }

    private void showTab(int idx) {
        currentTab = idx;
        paintTabs();
        content.removeAllViews();
        if (!configLoaded) {
            content.addView(text("Loading…", 14, MUTED, false));
            return;
        }
        if (idx == 0) buildDashboard();
        else if (idx == 1) buildAppsTab();
        else buildSettingsTab();
    }

    private void loadConfigThenShow() {
        bg.execute(new Runnable() {
            @Override public void run() {
                final SBoostConfig c = SBoostConfig.loadBlocking();
                ui.post(new Runnable() {
                    @Override public void run() {
                        config = c;
                        configLoaded = true;
                        showTab(currentTab);
                        refreshStatus(true);
                    }
                });
            }
        });
    }

    private void saveConfigAsync(final String toastOnFail) {
        final SBoostConfig snapshot = config;
        bg.execute(new Runnable() {
            @Override public void run() {
                final boolean ok = snapshot.saveBlocking();
                if (!ok && toastOnFail != null) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            Toast.makeText(MainActivity.this, toastOnFail,
                                    Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        });
    }

    // ------------------------------------------------------------ status
    private void refreshStatus(final boolean rebuild) {
        bg.execute(new Runnable() {
            @Override public void run() {
                String cmd =
                        "id -u; echo ---; "
                        + "[ -d " + SBoostConfig.MODULE_DIR + " ] && echo MODULE_PRESENT || echo MODULE_ABSENT; "
                        + "[ -f " + SBoostConfig.MODULE_DIR + "/disable ] && echo MODULE_DISABLED || echo MODULE_ENABLED; "
                        + "grep -E '^version=' " + SBoostConfig.MODULE_DIR + "/module.prop 2>/dev/null; "
                        + "[ -f " + SBoostConfig.SAFE_MODE_PATH + " ] && echo SAFE_MODE_ON || echo SAFE_MODE_OFF; "
                        + "cat " + SBoostConfig.STATE_PATH + " 2>/dev/null; echo ---; "
                        + "sh " + SBoostConfig.MODULE_DIR + "/sboost/watcher_ctl.sh status 2>/dev/null; echo ---; "
                        + "for z in /sys/class/thermal/thermal_zone*; do echo \"TZ $(cat $z/type 2>/dev/null) $(cat $z/temp 2>/dev/null)\"; done; "
                        + "echo BATT_TEMP $(cat /sys/class/power_supply/battery/temp 2>/dev/null)";
                RootShell.Result r = RootShell.run(cmd, 10000);
                parseStatus(r.output);
                ui.post(new Runnable() {
                    @Override public void run() {
                        updateHeaderStatus();
                        if (currentTab == 0 && configLoaded) {
                            if (rebuild) showTab(0);
                            else updateDashboardDynamic();
                        }
                    }
                });
            }
        });
    }

    private void parseStatus(String out) {
        rootOk = false;
        modulePresent = false;
        moduleDisabled = false;
        watcherRunning = false;
        safeMode = false;
        socTempC = -1;
        battTempC = -1;
        if (out == null) return;
        for (String raw : out.split("\n")) {
            String line = raw.trim();
            if (line.equals("0")) rootOk = true;
            else if (line.equals("MODULE_PRESENT")) modulePresent = true;
            else if (line.equals("MODULE_DISABLED")) moduleDisabled = true;
            else if (line.equals("SAFE_MODE_ON")) safeMode = true;
            else if (line.startsWith("version=")) moduleVersion = line.substring(8);
            else if (line.startsWith("current_profile="))
                currentProfile = line.substring(16);
            else if (line.startsWith("guard=")) guardState = line.substring(6);
            else if (line.startsWith("foreground="))
                foregroundPkg = line.substring(11);
            else if (line.startsWith("running")) watcherRunning = true;
            else if (line.startsWith("BATT_TEMP ")) {
                try {
                    long t = Long.parseLong(line.substring(10).trim());
                    battTempC = (t > 200 || t < -200) ? (int) (t / 10) : (int) t;
                } catch (NumberFormatException ignored) {}
            } else if (line.startsWith("TZ ")) {
                String[] f = line.split("\\s+");
                if (f.length < 3) continue;
                String type = f[1].toLowerCase();
                if (!(type.contains("cpu") || type.contains("soc")
                        || type.contains("tsens") || type.contains("cluster")
                        || type.contains("gold") || type.contains("silver"))) continue;
                try {
                    long t = Long.parseLong(f[2]);
                    if (t > 1000) t /= 1000;
                    if (t >= 0 && t <= 130 && t > socTempC) socTempC = (int) t;
                } catch (NumberFormatException ignored) {}
            }
        }
    }

    private void updateHeaderStatus() {
        StringBuilder sb = new StringBuilder();
        sb.append(rootOk ? "● Root OK" : "○ No root");
        sb.append("   ");
        if (!modulePresent) sb.append("○ Module not installed");
        else if (moduleDisabled) sb.append("◐ Module disabled");
        else sb.append("● Module active").append(
                moduleVersion.isEmpty() ? "" : " " + moduleVersion);
        sb.append("   ");
        sb.append(watcherRunning ? "● Watcher running" : "○ Watcher stopped");
        headerStatus.setText(sb.toString());
        headerStatus.setTextColor(rootOk && modulePresent && !moduleDisabled
                ? GREEN : ACCENT);
    }

    // ------------------------------------------------------------ dashboard
    private TextView dynProfile, dynStats, dynGuard;
    private ProgressBar dynRamBar;
    private final Map<String, LinearLayout> modeCards = new HashMap<>();

    private void buildDashboard() {
        content.removeAllViews();

        if (!rootOk || !modulePresent) {
            LinearLayout warn = card();
            warn.addView(text(!rootOk ? "Root access needed" : "Module not installed",
                    16, ACCENT, true));
            warn.addView(text(!rootOk
                    ? "SBoost AI needs root (KernelSU). Grant root permission to this app, then reopen."
                    : "Flash SBoostAI_Module zip in KernelSU → Modules → Install from storage, then reboot. The app alone cannot boost anything.",
                    13, MUTED, false));
            content.addView(warn);
        }

        // live status card
        LinearLayout status = card();
        status.addView(text("NOW RUNNING", 11, GOLD, true));
        dynProfile = text("", 24, TEXT, true);
        status.addView(dynProfile);
        dynGuard = text("", 12, ACCENT, false);
        status.addView(dynGuard);
        dynRamBar = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        dynRamBar.setMax(100);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(10));
        barLp.topMargin = dp(10); barLp.bottomMargin = dp(8);
        dynRamBar.setLayoutParams(barLp);
        status.addView(dynRamBar);
        dynStats = text("", 13, MUTED, false);
        status.addView(dynStats);
        content.addView(status);

        // master mode selector
        content.addView(sectionTitle("Master mode"));
        addModeCard("smart", "Smart (per-app)",
                "তুমি যেসব app select করবে, সেগুলোতে ঢুকলেই Performance — বাইরে battery-friendly। Recommended.");
        addModeCard("always_performance", "Always Performance",
                "সবসময় max responsiveness। Battery বেশি খাবে, গরম হলে নিজে থেকে একটু কমবে (thermal guard)।");
        addModeCard("balanced", "Balanced",
                "Fixed balanced profile — প্রতিদিনের ব্যবহারের জন্য।");
        addModeCard("battery", "Battery Saver",
                "Fixed battery profile — CPU সীমিত, doze active। Backup সবচেয়ে বেশি।");

        // guard toggles
        content.addView(sectionTitle("Safety guards (Always Performance)"));
        LinearLayout guards = card();
        guards.addView(guardRow("Pause when screen off",
                "Screen বন্ধ থাকলে Balanced — অকারণে battery খাবে না।",
                config.pauseScreenOff, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        config.pauseScreenOff = v;
                        saveConfigAsync("Could not save config (root?)");
                    }
                }));
        guards.addView(guardRow("Pause below 20% battery",
                "Charge না থাকলে 20%-এর নিচে Balanced-এ নেমে যাবে।",
                config.pauseLowBattery, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        config.pauseLowBattery = v;
                        saveConfigAsync("Could not save config (root?)");
                    }
                }));
        TextView honest = text(
                "সত্যি কথা: Always Performance responsiveness বাড়ায়, কিন্তু battery বেশি খায় "
                + "আর লম্বা render-এ ফোন গরম হলে chip নিজেই throttle করবে — "
                + "4GB RAM আর entry-level chip-এর সীমা কোনো module-ই মুছতে পারে না।",
                12, MUTED, false);
        honest.setPadding(0, dp(8), 0, 0);
        guards.addView(honest);
        content.addView(guards);

        // advanced opt-ins (default OFF since v0.1.2 freeze hotfix)
        content.addView(sectionTitle("Advanced (opt-in, default off)"));
        LinearLayout adv = card();
        if (safeMode) {
            adv.addView(text("🛡 Safe mode is ON",
                    14, ACCENT, true));
            adv.addView(text(
                    "আগের boot stable হয়নি বা watcher crash-loop করেছে বলে "
                    + "Balanced forced আছে। ফোন এখন ঠিকঠাক চললে clear করো — "
                    + "পরের boot থেকে normal mode ফিরবে।",
                    12, MUTED, false));
            Button clearSafe = actionButton("Clear safe mode");
            clearSafe.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    bg.execute(new Runnable() {
                        @Override public void run() {
                            RootShell.run("rm -f " + SBoostConfig.SAFE_MODE_PATH);
                            ui.post(new Runnable() {
                                @Override public void run() {
                                    Toast.makeText(MainActivity.this,
                                            "Safe mode cleared",
                                            Toast.LENGTH_SHORT).show();
                                    refreshStatus(true);
                                }
                            });
                        }
                    });
                }
            });
            adv.addView(clearSafe);
        }
        adv.addView(guardRow("ZRAM resize (experimental)",
                "Boot-এর পর ZRAM বড় করার চেষ্টা। v0.1.1-এ এটাই freeze-এর "
                + "প্রধান সন্দেহ — দরকার না হলে OFF রাখো। পরের reboot থেকে কার্যকর।",
                config.zramResize, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        config.zramResize = v;
                        saveConfigAsync("Could not save config (root?)");
                    }
                }));
        adv.addView(guardRow("Background cleanup on boost",
                "Boosted app-এ ঢুকলে background app kill করে RAM খালি করা "
                + "(সর্বোচ্চ ৫ মিনিটে একবার)। Relaunch storm হতে পারে — default OFF।",
                config.bgCleanup, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        config.bgCleanup = v;
                        saveConfigAsync("Could not save config (root?)");
                    }
                }));
        content.addView(adv);

        paintModeCards();
        updateDashboardDynamic();
    }

    private TextView sectionTitle(String s) {
        TextView t = text(s.toUpperCase(), 12, GOLD, true);
        t.setPadding(dp(4), dp(10), 0, dp(8));
        return t;
    }

    private void addModeCard(final String mode, String title, String desc) {
        LinearLayout c = card();
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setGravity(Gravity.CENTER_VERTICAL);
        final TextView dot = text("○", 20, MUTED, true);
        dot.setTag("dot");
        c.addView(dot);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(12), 0, 0, 0);
        texts.addView(text(title, 16, TEXT, true));
        texts.addView(text(desc, 12, MUTED, false));
        c.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        c.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setMasterMode(mode); }
        });
        modeCards.put(mode, c);
        content.addView(c);
    }

    private void paintModeCards() {
        for (Map.Entry<String, LinearLayout> e : modeCards.entrySet()) {
            boolean selected = e.getKey().equals(config.masterMode);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(16));
            g.setColor(selected ? Color.rgb(43, 36, 20) : CARD);
            g.setStroke(dp(selected ? 2 : 1), selected ? ACCENT : CARD_EDGE);
            e.getValue().setBackground(g);
            TextView dot = (TextView) e.getValue().findViewWithTag("dot");
            if (dot != null) {
                dot.setText(selected ? "●" : "○");
                dot.setTextColor(selected ? ACCENT : MUTED);
            }
        }
    }

    private LinearLayout guardRow(String title, String desc, boolean value,
            CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(title, 14, TEXT, true));
        texts.addView(text(desc, 12, MUTED, false));
        row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        suppressListeners = true;
        sw.setChecked(value);
        suppressListeners = false;
        sw.setOnCheckedChangeListener(listener);
        row.addView(sw);
        return row;
    }

    private void setMasterMode(final String mode) {
        config.masterMode = mode;
        paintModeCards();
        final String applyNow;
        switch (mode) {
            case "always_performance": applyNow = "performance"; break;
            case "balanced": applyNow = "balanced"; break;
            case "battery": applyNow = "battery"; break;
            default: applyNow = null; // smart: watcher decides within ~3s
        }
        bg.execute(new Runnable() {
            @Override public void run() {
                boolean ok = config.saveBlocking();
                if (ok && applyNow != null) {
                    RootShell.run("sh " + SBoostConfig.MODULE_DIR
                            + "/sboost/profiles.sh apply " + applyNow);
                }
                ui.post(new Runnable() {
                    @Override public void run() {
                        Toast.makeText(MainActivity.this,
                                ok ? "Mode: " + prettyMode(mode)
                                   : "Could not save (root permission?)",
                                Toast.LENGTH_SHORT).show();
                        refreshStatus(false);
                    }
                });
            }
        });
    }

    private String prettyMode(String mode) {
        switch (mode) {
            case "always_performance": return "Always Performance";
            case "balanced": return "Balanced";
            case "battery": return "Battery Saver";
            default: return "Smart";
        }
    }

    private void updateDashboardDynamic() {
        if (dynProfile == null) return;
        dynProfile.setText(OverlayService.prettyProfile(currentProfile)
                + "  ·  " + prettyMode(config.masterMode));
        String guardText = "";
        if (safeMode) {
            guardText = "🛡 SAFE MODE — Balanced forced, heavy tunings off. "
                    + "নিচের Advanced card থেকে clear করতে পারো।";
        }
        switch (guardState) {
            case "safe_mode":
                break; // keep safe-mode text above
            case "thermal":
                guardText = "🌡 Thermal guard active — ফোন ঠান্ডা হলে Performance ফিরবে";
                break;
            case "screen_off":
                guardText = "Paused (screen off)";
                break;
            case "low_battery":
                guardText = "Paused (battery below 20%)";
                break;
            default:
                if (!safeMode && "smart".equals(config.masterMode) && !foregroundPkg.isEmpty()) {
                    guardText = "Foreground: " + foregroundPkg;
                }
        }
        dynGuard.setText(guardText);
        dynGuard.setVisibility(guardText.isEmpty() ? View.GONE : View.VISIBLE);

        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        long usedMb = (mi.totalMem - mi.availMem) / (1024 * 1024);
        long totalMb = mi.totalMem / (1024 * 1024);
        int pct = totalMb > 0 ? (int) (usedMb * 100 / totalMb) : 0;
        dynRamBar.setProgress(pct);

        Intent batt = registerReceiver(null,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int level = -1;
        if (batt != null) {
            int l = batt.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int s = batt.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (l >= 0 && s > 0) level = l * 100 / s;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("RAM ").append(usedMb).append(" / ").append(totalMb)
          .append(" MB (").append(pct).append("%)");
        if (socTempC >= 0) sb.append("   ·   CPU ").append(socTempC).append("°C");
        if (battTempC >= 0) sb.append("   ·   Battery ").append(battTempC).append("°C");
        if (level >= 0) sb.append("   ·   ").append(level).append("%");
        dynStats.setText(sb.toString());
    }

    // ------------------------------------------------------------ apps tab
    private static final class AppEntry {
        String pkg;
        String label;
        Drawable icon;
    }

    private List<AppEntry> allApps = null;
    private LinearLayout appsList;
    private String appsQuery = "";

    private void buildAppsTab() {
        content.removeAllViews();
        content.addView(sectionTitle("Per-app boost (Smart mode)"));
        TextView hint = text(
                "যেসব app select করবে, Smart mode-এ সেগুলো foreground-এ এলেই "
                + "profile apply হবে। AntiGem আগে থেকেই select করা আছে।",
                12, MUTED, false);
        hint.setPadding(dp(4), 0, dp(4), dp(10));
        content.addView(hint);

        EditText search = new EditText(this);
        search.setHint("Search apps…");
        search.setTextColor(TEXT);
        search.setHintTextColor(MUTED);
        search.setSingleLine(true);
        GradientDrawable sg = new GradientDrawable();
        sg.setColor(CARD);
        sg.setCornerRadius(dp(12));
        sg.setStroke(dp(1), CARD_EDGE);
        search.setBackground(sg);
        search.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.bottomMargin = dp(12);
        search.setLayoutParams(slp);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                appsQuery = s.toString().trim().toLowerCase();
                renderAppsList();
            }
        });
        content.addView(search);

        appsList = new LinearLayout(this);
        appsList.setOrientation(LinearLayout.VERTICAL);
        content.addView(appsList);

        if (allApps == null) {
            appsList.addView(text("Loading apps…", 13, MUTED, false));
            bg.execute(new Runnable() {
                @Override public void run() {
                    final List<AppEntry> loaded = loadInstalledApps();
                    ui.post(new Runnable() {
                        @Override public void run() {
                            allApps = loaded;
                            renderAppsList();
                        }
                    });
                }
            });
        } else {
            renderAppsList();
        }
    }

    private List<AppEntry> loadInstalledApps() {
        PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolved = pm.queryIntentActivities(main, 0);
        Map<String, AppEntry> byPkg = new HashMap<>();
        for (ResolveInfo ri : resolved) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || byPkg.containsKey(pkg)) continue;
            AppEntry e = new AppEntry();
            e.pkg = pkg;
            e.label = ri.loadLabel(pm).toString();
            try { e.icon = ri.loadIcon(pm); } catch (Exception ignored) {}
            byPkg.put(pkg, e);
        }
        // also include selected packages even if they have no launcher entry
        for (String pkg : config.apps.keySet()) {
            if (byPkg.containsKey(pkg)) continue;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                AppEntry e = new AppEntry();
                e.pkg = pkg;
                e.label = pm.getApplicationLabel(ai).toString();
                e.icon = pm.getApplicationIcon(ai);
                byPkg.put(pkg, e);
            } catch (Exception ignored) {
                // not installed - keep it in config, just not listed
            }
        }
        List<AppEntry> list = new ArrayList<>(byPkg.values());
        Collections.sort(list, new Comparator<AppEntry>() {
            @Override public int compare(AppEntry a, AppEntry b) {
                boolean as = config.apps.containsKey(a.pkg);
                boolean bs = config.apps.containsKey(b.pkg);
                if (as != bs) return as ? -1 : 1;
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        return list;
    }

    private void renderAppsList() {
        if (appsList == null || allApps == null) return;
        appsList.removeAllViews();
        int shown = 0;
        for (final AppEntry e : allApps) {
            if (!appsQuery.isEmpty()
                    && !e.label.toLowerCase().contains(appsQuery)
                    && !e.pkg.toLowerCase().contains(appsQuery)) {
                continue;
            }
            shown++;
            LinearLayout row = card();
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);

            ImageView icon = new ImageView(this);
            if (e.icon != null) icon.setImageDrawable(e.icon);
            row.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(12), 0, dp(8), 0);
            texts.addView(text(e.label, 15, TEXT, true));
            texts.addView(text(e.pkg, 11, MUTED, false));
            row.addView(texts, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            final boolean selected = config.apps.containsKey(e.pkg);
            final Button profileBtn = new Button(this);
            profileBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            profileBtn.setText("performance".equals(config.apps.get(e.pkg))
                    ? "PERF" : "BAL");
            profileBtn.setTextColor(ACCENT);
            profileBtn.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
            profileBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    String cur = config.apps.get(e.pkg);
                    String next = "performance".equals(cur) ? "balanced" : "performance";
                    config.apps.put(e.pkg, next);
                    profileBtn.setText("performance".equals(next) ? "PERF" : "BAL");
                    saveConfigAsync("Could not save config (root?)");
                }
            });
            row.addView(profileBtn);

            CheckBox cb = new CheckBox(this);
            suppressListeners = true;
            cb.setChecked(selected);
            suppressListeners = false;
            cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                    if (suppressListeners) return;
                    if (v) {
                        if (!SBoostConfig.isValidPackage(e.pkg)) return;
                        config.apps.put(e.pkg, "performance");
                        profileBtn.setText("PERF");
                        profileBtn.setVisibility(View.VISIBLE);
                    } else {
                        config.apps.remove(e.pkg);
                        profileBtn.setVisibility(View.INVISIBLE);
                    }
                    saveConfigAsync("Could not save config (root?)");
                }
            });
            row.addView(cb);
            appsList.addView(row);
        }
        if (shown == 0) {
            appsList.addView(text("No apps match.", 13, MUTED, false));
        }
    }

    // ------------------------------------------------------------ settings
    private void buildSettingsTab() {
        content.removeAllViews();
        content.addView(sectionTitle("Module & watcher"));
        LinearLayout mod = card();
        mod.addView(text("Module: " + (modulePresent
                ? (moduleDisabled ? "installed (disabled)" : "active " + moduleVersion)
                : "not installed"), 14, TEXT, true));
        mod.addView(text("Watcher: " + (watcherRunning ? "running" : "stopped"),
                13, MUTED, false));
        Button restart = actionButton("Restart watcher");
        restart.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                bg.execute(new Runnable() {
                    @Override public void run() {
                        final RootShell.Result r = RootShell.run(
                                "sh " + SBoostConfig.MODULE_DIR
                                + "/sboost/watcher_ctl.sh restart");
                        ui.post(new Runnable() {
                            @Override public void run() {
                                Toast.makeText(MainActivity.this,
                                        r.output.trim().isEmpty()
                                                ? "Watcher restart sent"
                                                : r.output.trim(),
                                        Toast.LENGTH_SHORT).show();
                                refreshStatus(false);
                            }
                        });
                    }
                });
            }
        });
        mod.addView(restart);
        Button logBtn = actionButton("View log");
        logBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showLog(); }
        });
        mod.addView(logBtn);
        content.addView(mod);

        content.addView(sectionTitle("Overlay"));
        LinearLayout ov = card();
        final boolean overlayOn = isOverlayRunning();
        ov.addView(guardRow("Floating overlay",
                "RAM / temperature / mode pill on top of other apps. Drag to move.",
                overlayOn, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        if (v) startOverlay(b);
                        else stopService(new Intent(MainActivity.this,
                                OverlayService.class));
                    }
                }));
        content.addView(ov);

        content.addView(sectionTitle("Updates"));
        LinearLayout up = card();
        final TextView upStatus = text("SBoost AI v" + Updater.CURRENT_VERSION_NAME,
                14, TEXT, true);
        up.addView(upStatus);
        Button check = actionButton("Check for updates");
        check.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                upStatus.setText("Checking…");
                bg.execute(new Runnable() {
                    @Override public void run() {
                        final Updater.UpdateInfo info = Updater.checkBlocking();
                        ui.post(new Runnable() {
                            @Override public void run() {
                                showUpdateResult(info, upStatus);
                            }
                        });
                    }
                });
            }
        });
        up.addView(check);
        content.addView(up);

        content.addView(sectionTitle("About & safety"));
        LinearLayout about = card();
        about.addView(text(
                "SBoost AI v" + Updater.CURRENT_VERSION_NAME + " by Sifat\n\n"
                + "• Thermal protection is never disabled.\n"
                + "• Performance governor is never locked; schedutil stays in charge.\n"
                + "• Everything is reversible: disable the module in KernelSU "
                + "and reboot to return fully to stock.\n"
                + "• Config lives in /data/adb/sboost/config.conf and can be "
                + "edited by hand.\n\n"
                + "Honest limit: on a 4GB RAM entry-level phone this removes "
                + "avoidable lag (app kills, slow ramp-up, background clutter) "
                + "and protects battery when idle. It cannot create RAM or "
                + "remove heat throttling during long renders.",
                13, MUTED, false));
        content.addView(about);
    }

    private Button actionButton(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(ACCENT);
        b.setAllCaps(false);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.rgb(43, 36, 20));
        g.setCornerRadius(dp(12));
        g.setStroke(dp(1), ACCENT);
        b.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    private void showLog() {
        bg.execute(new Runnable() {
            @Override public void run() {
                final RootShell.Result r = RootShell.run(
                        "tail -n 120 " + SBoostConfig.LOG_PATH + " 2>/dev/null");
                ui.post(new Runnable() {
                    @Override public void run() {
                        ScrollView sv = new ScrollView(MainActivity.this);
                        TextView tv = text(r.output.trim().isEmpty()
                                ? "(log is empty)" : r.output, 11, TEXT, false);
                        tv.setTypeface(Typeface.MONOSPACE);
                        tv.setPadding(dp(16), dp(12), dp(16), dp(12));
                        sv.addView(tv);
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle("SBoost log")
                                .setView(sv)
                                .setPositiveButton("Close", null)
                                .show();
                    }
                });
            }
        });
    }

    // ------------------------------------------------------------ overlay
    private boolean isOverlayRunning() {
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        for (ActivityManager.RunningServiceInfo s
                : am.getRunningServices(Integer.MAX_VALUE)) {
            if (OverlayService.class.getName().equals(s.service.getClassName())) {
                return true;
            }
        }
        return false;
    }

    private void startOverlay(final CompoundButton toggle) {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this,
                    "Allow \"display over other apps\", then turn the overlay on again",
                    Toast.LENGTH_LONG).show();
            suppressListeners = true;
            toggle.setChecked(false);
            suppressListeners = false;
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{
                    android.Manifest.permission.POST_NOTIFICATIONS}, 7);
        }
        Intent svc = new Intent(this, OverlayService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
        else startService(svc);
    }

    // ------------------------------------------------------------ updates
    private void maybeSilentUpdateCheck() {
        SharedPreferences prefs = getSharedPreferences("sboost", MODE_PRIVATE);
        long last = prefs.getLong("last_update_check", 0);
        if (System.currentTimeMillis() - last < 24L * 3600 * 1000) return;
        prefs.edit().putLong("last_update_check",
                System.currentTimeMillis()).apply();
        bg.execute(new Runnable() {
            @Override public void run() {
                final Updater.UpdateInfo info = Updater.checkBlocking();
                if (info.checked && info.updateAvailable) {
                    ui.post(new Runnable() {
                        @Override public void run() { showUpdateBanner(info); }
                    });
                }
            }
        });
    }

    private void showUpdateBanner(final Updater.UpdateInfo info) {
        updateBanner.removeAllViews();
        LinearLayout c = card();
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) c.getLayoutParams();
        lp.leftMargin = dp(14); lp.rightMargin = dp(14);
        c.addView(text("Update available: v" + info.latestVersionName, 15, ACCENT, true));
        if (!info.notes.isEmpty()) c.addView(text(info.notes, 12, MUTED, false));
        Button dl = actionButton("Download update");
        dl.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openUrl(info.apkUrl); }
        });
        c.addView(dl);
        updateBanner.addView(c);
        updateBanner.setVisibility(View.VISIBLE);
    }

    private void showUpdateResult(Updater.UpdateInfo info, TextView status) {
        if (!info.checked) {
            status.setText("Could not check (no connection?). "
                    + "Current: v" + Updater.CURRENT_VERSION_NAME);
            return;
        }
        if (info.updateAvailable) {
            status.setText("Update available: v" + info.latestVersionName
                    + (info.notes.isEmpty() ? "" : "\n" + info.notes));
            showUpdateBanner(info);
        } else {
            status.setText("You are up to date (v"
                    + Updater.CURRENT_VERSION_NAME + ")");
        }
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(this, url, Toast.LENGTH_LONG).show();
        }
    }
}
