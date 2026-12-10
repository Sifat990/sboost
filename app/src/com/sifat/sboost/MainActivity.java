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
import java.util.Locale;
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

    private String s(String key) { return Strings.get(this, key); }
    private String s(String key, Object... args) { return Strings.get(this, key, args); }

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
        root.setLayoutDirection(Strings.isRtl(Strings.lang(this))
                ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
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
        titles.addView(text(s("subtitle", Updater.CURRENT_VERSION_NAME),
                12, MUTED, false));
        header.addView(titles);
        root.addView(header);

        headerStatus = text(s("checking_device"), 12, MUTED, false);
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
        String[] names = {s("tab_dashboard"), s("tab_apps"), s("tab_settings")};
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
            content.addView(text(s("loading"), 14, MUTED, false));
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
        sb.append(rootOk ? s("root_ok") : s("no_root"));
        sb.append("   ");
        if (!modulePresent) sb.append(s("module_not_installed_status"));
        else if (moduleDisabled) sb.append(s("module_disabled_status"));
        else sb.append(s("module_active_status")).append(
                moduleVersion.isEmpty() ? "" : " " + moduleVersion);
        sb.append("   ");
        sb.append(watcherRunning ? s("watcher_running_status") : s("watcher_stopped_status"));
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
            warn.addView(text(!rootOk ? s("root_needed_title") : s("module_missing_title"),
                    16, ACCENT, true));
            warn.addView(text(!rootOk
                    ? s("root_needed_body")
                    : s("module_missing_body"),
                    13, MUTED, false));
            content.addView(warn);
        }

        // live status card
        LinearLayout status = card();
        status.addView(text(s("now_running"), 11, GOLD, true));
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
        content.addView(sectionTitle(s("master_mode")));
        addModeCard("smart", s("mode_smart"), s("mode_smart_desc"));
        addModeCard("always_performance", s("mode_always"), s("mode_always_desc"));
        addModeCard("balanced", s("mode_balanced"), s("mode_balanced_desc"));
        addModeCard("battery", s("mode_battery"), s("mode_battery_desc"));

        // guard toggles
        content.addView(sectionTitle(s("safety_guards")));
        LinearLayout guards = card();
        guards.addView(guardRow(s("pause_screen"), s("pause_screen_desc"),
                config.pauseScreenOff, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        config.pauseScreenOff = v;
                        saveConfigAsync(s("save_failed"));
                    }
                }));
        guards.addView(guardRow(s("pause_low"), s("pause_low_desc"),
                config.pauseLowBattery, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        config.pauseLowBattery = v;
                        saveConfigAsync(s("save_failed"));
                    }
                }));
        TextView honest = text(s("honest_note"), 12, MUTED, false);
        honest.setPadding(0, dp(8), 0, 0);
        guards.addView(honest);
        content.addView(guards);

        // advanced opt-ins (default OFF since v0.1.2 freeze hotfix)
        content.addView(sectionTitle(s("advanced")));
        LinearLayout adv = card();
        if (safeMode) {
            adv.addView(text(s("safe_mode_on"),
                    14, ACCENT, true));
            adv.addView(text(s("safe_mode_desc"), 12, MUTED, false));
            Button clearSafe = actionButton(s("clear_safe_mode"));
            clearSafe.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    bg.execute(new Runnable() {
                        @Override public void run() {
                            RootShell.run("rm -f " + SBoostConfig.SAFE_MODE_PATH);
                            ui.post(new Runnable() {
                                @Override public void run() {
                                    Toast.makeText(MainActivity.this,
                                            s("safe_mode_cleared"),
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
        adv.addView(guardRow(s("zram_title"), s("zram_desc"),
                config.zramResize, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        config.zramResize = v;
                        saveConfigAsync(s("save_failed"));
                    }
                }));
        adv.addView(guardRow(s("bg_title"), s("bg_desc"),
                config.bgCleanup, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        config.bgCleanup = v;
                        saveConfigAsync(s("save_failed"));
                    }
                }));
        content.addView(adv);

        paintModeCards();
        updateDashboardDynamic();
    }

    private TextView sectionTitle(String s) {
        TextView t = text(s.toUpperCase(Locale.ROOT), 12, GOLD, true);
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
                                ok ? s("mode_toast", prettyMode(mode))
                                   : s("save_failed_root"),
                                Toast.LENGTH_SHORT).show();
                        refreshStatus(false);
                    }
                });
            }
        });
    }

    private String prettyMode(String mode) {
        switch (mode) {
            case "always_performance": return s("mode_always");
            case "balanced": return s("mode_balanced");
            case "battery": return s("mode_battery");
            default: return s("mode_smart");
        }
    }

    private void updateDashboardDynamic() {
        if (dynProfile == null) return;
        dynProfile.setText(OverlayService.prettyProfile(this, currentProfile)
                + "  ·  " + prettyMode(config.masterMode));
        String guardText = "";
        if (safeMode) {
            guardText = s("guard_safe");
        }
        switch (guardState) {
            case "safe_mode":
                break; // keep safe-mode text above
            case "thermal":
                guardText = s("guard_thermal");
                break;
            case "screen_off":
                guardText = s("guard_screen");
                break;
            case "low_battery":
                guardText = s("guard_low");
                break;
            default:
                if (!safeMode && "smart".equals(config.masterMode) && !foregroundPkg.isEmpty()) {
                    guardText = s("foreground", foregroundPkg);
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
        sb.append(s("ram_label")).append(" ").append(usedMb).append(" / ").append(totalMb)
          .append(" MB (").append(pct).append("%)");
        if (socTempC >= 0) sb.append("   ·   ").append(s("cpu_label")).append(" ").append(socTempC).append("°C");
        if (battTempC >= 0) sb.append("   ·   ").append(s("battery_label")).append(" ").append(battTempC).append("°C");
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
        content.addView(sectionTitle(s("apps_title")));
        TextView hint = text(s("apps_hint"), 12, MUTED, false);
        hint.setPadding(dp(4), 0, dp(4), dp(10));
        content.addView(hint);

        EditText search = new EditText(this);
        search.setHint(s("search_apps"));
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
            appsList.addView(text(s("loading_apps"), 13, MUTED, false));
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
                    ? s("perf_abbr") : s("bal_abbr"));
            profileBtn.setTextColor(ACCENT);
            profileBtn.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
            profileBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    String cur = config.apps.get(e.pkg);
                    String next = "performance".equals(cur) ? "balanced" : "performance";
                    config.apps.put(e.pkg, next);
                    profileBtn.setText("performance".equals(next) ? s("perf_abbr") : s("bal_abbr"));
                    saveConfigAsync(s("save_failed"));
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
                        profileBtn.setText(s("perf_abbr"));
                        profileBtn.setVisibility(View.VISIBLE);
                    } else {
                        config.apps.remove(e.pkg);
                        profileBtn.setVisibility(View.INVISIBLE);
                    }
                    saveConfigAsync(s("save_failed"));
                }
            });
            row.addView(cb);
            appsList.addView(row);
        }
        if (shown == 0) {
            appsList.addView(text(s("no_apps"), 13, MUTED, false));
        }
    }

    // ------------------------------------------------------------ settings
    private void buildSettingsTab() {
        content.removeAllViews();
        content.addView(sectionTitle(s("settings_module_watcher")));
        LinearLayout mod = card();
        mod.addView(text(s("module_label", modulePresent
                ? (moduleDisabled ? s("module_state_disabled")
                                  : s("module_state_active", moduleVersion))
                : s("module_state_missing")), 14, TEXT, true));
        mod.addView(text(s("watcher_label",
                watcherRunning ? s("watcher_state_running")
                               : s("watcher_state_stopped")),
                13, MUTED, false));
        Button restart = actionButton(s("restart_watcher"));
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
                                                ? s("watcher_restart_sent")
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
        Button logBtn = actionButton(s("view_log"));
        logBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showLog(); }
        });
        mod.addView(logBtn);
        content.addView(mod);

        content.addView(sectionTitle(s("overlay_section")));
        LinearLayout ov = card();
        final boolean overlayOn = isOverlayRunning();
        ov.addView(guardRow(s("overlay_title"), s("overlay_desc"),
                overlayOn, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        if (v) startOverlay(b);
                        else stopService(new Intent(MainActivity.this,
                                OverlayService.class));
                    }
                }));
        content.addView(ov);

        content.addView(sectionTitle(s("updates_section")));
        LinearLayout up = card();
        final TextView upStatus = text(s("version_label", Updater.CURRENT_VERSION_NAME),
                14, TEXT, true);
        up.addView(upStatus);
        Button check = actionButton(s("check_updates"));
        check.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                upStatus.setText(s("checking_updates"));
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

        content.addView(sectionTitle(s("language_section")));
        content.addView(buildLanguageCard());

        content.addView(sectionTitle(s("about_section")));
        LinearLayout about = card();
        about.addView(text(s("about_body", Updater.CURRENT_VERSION_NAME),
                13, MUTED, false));
        content.addView(about);
    }

    private LinearLayout buildLanguageCard() {
        LinearLayout c = card();
        TextView desc = text(s("language_desc"), 12, MUTED, false);
        desc.setPadding(0, 0, 0, dp(8));
        c.addView(desc);
        final String current = Strings.lang(this);
        for (int i = 0; i < Strings.CODES.length; i++) {
            final String code = Strings.CODES[i];
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(6), dp(10), dp(6), dp(10));
            boolean selected = code.equals(current);
            TextView mark = text(selected ? "●" : "○", 16,
                    selected ? ACCENT : MUTED, true);
            row.addView(mark);
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(12), 0, 0, 0);
            texts.addView(text(Strings.NATIVE_NAMES[i], 15,
                    selected ? ACCENT : TEXT, selected));
            texts.addView(text(Strings.ENGLISH_NAMES[i], 11, MUTED, false));
            row.addView(texts, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (selected) {
                GradientDrawable g = new GradientDrawable();
                g.setColor(Color.rgb(43, 36, 20));
                g.setCornerRadius(dp(12));
                g.setStroke(dp(1), ACCENT);
                row.setBackground(g);
            }
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (code.equals(Strings.lang(MainActivity.this))) return;
                    Strings.setLang(MainActivity.this, code);
                    // rebuild whole shell so every string + direction applies
                    buildShell();
                    showTab(currentTab);
                    updateHeaderStatus();
                    refreshStatus(false);
                }
            });
            c.addView(row);
        }
        return c;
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
                                ? s("log_empty") : r.output, 11, TEXT, false);
                        tv.setTypeface(Typeface.MONOSPACE);
                        tv.setPadding(dp(16), dp(12), dp(16), dp(12));
                        sv.addView(tv);
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle(s("log_title"))
                                .setView(sv)
                                .setPositiveButton(s("close"), null)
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
            Toast.makeText(this, s("overlay_permission_toast"),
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
        c.addView(text(s("update_available", info.latestVersionName), 15, ACCENT, true));
        if (!info.notes.isEmpty()) c.addView(text(info.notes, 12, MUTED, false));
        Button dl = actionButton(s("download_update"));
        dl.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openUrl(info.apkUrl); }
        });
        c.addView(dl);
        updateBanner.addView(c);
        updateBanner.setVisibility(View.VISIBLE);
    }

    private void showUpdateResult(Updater.UpdateInfo info, TextView status) {
        if (!info.checked) {
            status.setText(s("update_check_failed", Updater.CURRENT_VERSION_NAME));
            return;
        }
        if (info.updateAvailable) {
            status.setText(s("update_available", info.latestVersionName)
                    + (info.notes.isEmpty() ? "" : "\n" + info.notes));
            showUpdateBanner(info);
        } else {
            status.setText(s("up_to_date", Updater.CURRENT_VERSION_NAME));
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
