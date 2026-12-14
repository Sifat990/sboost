package com.sifat.sboost;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.provider.OpenableColumns;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.net.TrafficStats;
import android.view.Choreographer;
import android.os.Environment;
import android.os.StatFs;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import java.io.File;
import java.util.LinkedHashMap;
import android.telephony.TelephonyManager;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.widget.FrameLayout;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.WindowManager;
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

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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
    private static final int BG = Color.rgb(10, 13, 18);
    private static final int CARD = Color.rgb(22, 27, 37);
    private static final int CARD_TOP = Color.rgb(30, 37, 50);
    private static final int CARD_EDGE = Color.rgb(45, 54, 70);
    private static final int ACCENT_DARK = Color.rgb(43, 34, 16);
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
    private int gpuTempC = -1;
    private int battTempC = -1;
    private String gpuModel = "";
    private boolean gameActive = false;
    private String gamePkg = "";
    private long zramDisksizeBytes = -1;
    private String chargeStatus = "";
    private long chargeCurrentRaw = 0;
    private long chargeVoltageRaw = 0;
    private int chargeCapacity = -1;
    private long chargeCounterUah = -1;
    private long chargeFullUah = -1;
    private String chargeType = "";
    private String chargeNode = "";
    private String chargeState = "";
    private String lastFpsSourceLogged = "";

    private LinearLayout content;
    private TextView[] tabViews = new TextView[6];
    private int currentTab = 0;
    private TextView headerStatus;
    private final TextView[] statusChips = new TextView[3];
    private final ImageView[] tabIcons = new ImageView[6];
    private final LinearLayout[] tabCells = new LinearLayout[6];
    private TextView romBadgeInitial;
    private TextView romBadgeName;
    private RomInfo.Rom romInfo;
    private volatile long choreoFrames = 0;
    private long choreoLastCount = 0;
    private long choreoLastAtMs = 0;
    private boolean choreoRunning = false;
    private final Choreographer.FrameCallback choreoCallback =
            new Choreographer.FrameCallback() {
        @Override public void doFrame(long frameTimeNanos) {
            choreoFrames++;
            if (choreoRunning) {
                Choreographer.getInstance().postFrameCallback(this);
            }
        }
    };
    private long netLastRx = -1;
    private long netLastTx = -1;
    private long netLastAtMs = 0;
    private String netSpeedText = "";
    private double netSmoothDown = -1, netSmoothUp = -1;
    private LinearLayout updateBanner;
    // announcements bell (v0.3.8)
    private TextView bellBadge;
    private List<Announcements.Item> announcements = new ArrayList<>();
    private Updater.UpdateInfo pendingUpdate;
    private boolean showingNotifications = false;
    private boolean watcherKnown = false;

    private final Runnable dashboardTicker = new Runnable() {
        @Override public void run() {
            if (currentTab == 0) refreshStatus(false);
            if (currentTab == 3) refreshBackgroundList();
            maybeFetchAnnouncements(false);
            ui.postDelayed(this, 2000);
        }
    };

    private final Runnable fpsTicker = new Runnable() {
        @Override public void run() {
            if (currentTab == 0 && configLoaded) {
                refreshFps();
                updateInfoDynamic();
            }
            ui.postDelayed(this, 1000);
        }
    };

    // ------------------------------------------------------------ lifecycle
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildShell();
        loadConfigThenShow();
        loadAnnouncementsFromCache();
        maybeFetchAnnouncements(false);
        maybeSilentUpdateCheck();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.removeCallbacks(dashboardTicker);
        ui.postDelayed(dashboardTicker, 2000);
        ui.removeCallbacks(fpsTicker);
        ui.postDelayed(fpsTicker, 1000);
        if (configLoaded) refreshStatus(false);
        choreoRunning = true;
        choreoLastCount = choreoFrames;
        choreoLastAtMs = System.currentTimeMillis();
        Choreographer.getInstance().postFrameCallback(choreoCallback);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(dashboardTicker);
        ui.removeCallbacks(fpsTicker);
        choreoRunning = false;
        Choreographer.getInstance().removeFrameCallback(choreoCallback);
    }

    // ------------------------------------------------------------ shell UI
    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private String s(String key) { return Strings.get(this, key); }
    private String s(String key, Object... args) { return Strings.get(this, key, args); }

    private GradientDrawable cardBg() {
        // glassmorphism: translucent layered gradient + bright edge
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.argb(235, 38, 47, 64),
                        Color.argb(225, 20, 26, 37),
                        Color.argb(235, 16, 20, 29)});
        g.setCornerRadius(dp(22));
        g.setStroke(dp(1), Color.argb(170, 120, 135, 160));
        return g;
    }

    private GradientDrawable accentBg(boolean selected) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                selected ? new int[]{Color.rgb(58, 45, 20), ACCENT_DARK}
                         : new int[]{CARD_TOP, CARD});
        g.setCornerRadius(dp(20));
        g.setStroke(dp(selected ? 2 : 1), selected ? ACCENT : CARD_EDGE);
        return g;
    }

    /** Custom premium switch: gold track + white thumb when on. */
    private void styleSwitch(Switch sw) {
        GradientDrawable thumbOn = new GradientDrawable();
        thumbOn.setShape(GradientDrawable.OVAL);
        thumbOn.setColor(Color.WHITE);
        thumbOn.setSize(dp(22), dp(22));
        GradientDrawable thumbOff = new GradientDrawable();
        thumbOff.setShape(GradientDrawable.OVAL);
        thumbOff.setColor(Color.rgb(190, 198, 210));
        thumbOff.setSize(dp(22), dp(22));
        StateListDrawable thumb = new StateListDrawable();
        thumb.addState(new int[]{android.R.attr.state_checked}, thumbOn);
        thumb.addState(new int[]{}, thumbOff);
        GradientDrawable trackOn = new GradientDrawable();
        trackOn.setColor(ACCENT);
        trackOn.setCornerRadius(dp(14));
        trackOn.setSize(dp(52), dp(28));
        GradientDrawable trackOff = new GradientDrawable();
        trackOff.setColor(Color.rgb(52, 60, 74));
        trackOff.setCornerRadius(dp(14));
        trackOff.setSize(dp(52), dp(28));
        StateListDrawable track = new StateListDrawable();
        track.addState(new int[]{android.R.attr.state_checked}, trackOn);
        track.addState(new int[]{}, trackOff);
        sw.setThumbDrawable(thumb);
        sw.setTrackDrawable(track);
        sw.setShowText(false);
        sw.setSwitchMinWidth(dp(52));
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
        c.setElevation(dp(6));
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        c.setLayoutParams(lp);
        return c;
    }

    private void buildShell() {
        LinearLayout root = new LinearLayout(this);
        root.setLayoutDirection(Strings.isRtl(Strings.lang(this))
                ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        // hero header: gradient card, bolt badge, status chips
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable heroBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(46, 36, 18), Color.rgb(20, 24, 33),
                        Color.rgb(14, 18, 25)});
        heroBg.setCornerRadius(dp(24));
        heroBg.setStroke(dp(1), Color.rgb(92, 72, 32));
        hero.setBackground(heroBg);
        hero.setElevation(dp(4));
        hero.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams heroLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        heroLp.setMargins(dp(14), dp(14), dp(14), dp(10));
        hero.setLayoutParams(heroLp);

        LinearLayout heroTop = new LinearLayout(this);
        heroTop.setOrientation(LinearLayout.HORIZONTAL);
        heroTop.setGravity(Gravity.CENTER_VERTICAL);
        FxViews.AnimatedIcon bolt =
                new FxViews.AnimatedIcon(this, "bolt");
        GradientDrawable badge = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.rgb(64, 49, 20), Color.rgb(38, 29, 12)});
        badge.setCornerRadius(dp(14));
        badge.setStroke(dp(1), Color.rgb(120, 92, 36));
        bolt.setBackground(badge);
        bolt.setPadding(dp(9), dp(9), dp(9), dp(9));
        heroTop.addView(bolt, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(14), 0, 0, 0);
        TextView appName = text("SBoost AI", 24, TEXT, true);
        appName.setLetterSpacing(0.01f);
        titles.addView(appName);
        titles.addView(text(s("subtitle", Updater.CURRENT_VERSION_NAME),
                12, GOLD, false));
        heroTop.addView(titles, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // notification bell with unread badge (v0.3.8)
        FrameLayout bellFrame = new FrameLayout(this);
        GradientDrawable bellBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.rgb(64, 49, 20), Color.rgb(38, 29, 12)});
        bellBg.setCornerRadius(dp(14));
        bellBg.setStroke(dp(1), Color.rgb(120, 92, 36));
        bellFrame.setBackground(bellBg);
        ImageView bell = new ImageView(this);
        bell.setImageResource(R.drawable.ic_bell);
        bell.setColorFilter(GOLD);
        bell.setPadding(dp(10), dp(10), dp(10), dp(10));
        bell.setContentDescription(s("notif_title"));
        bellFrame.addView(bell, new FrameLayout.LayoutParams(
                dp(44), dp(44)));
        bellBadge = text("", 10, Color.WHITE, true);
        bellBadge.setGravity(Gravity.CENTER);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        badgeBg.setColor(Color.rgb(224, 49, 49));
        bellBadge.setBackground(badgeBg);
        bellBadge.setVisibility(View.GONE);
        FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(
                dp(18), dp(18), Gravity.TOP | Gravity.END);
        badgeLp.topMargin = dp(2);
        badgeLp.rightMargin = dp(2);
        bellFrame.addView(bellBadge, badgeLp);
        bellFrame.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showNotifications(); }
        });
        LinearLayout.LayoutParams bellLp = new LinearLayout.LayoutParams(
                dp(44), dp(44));
        bellLp.rightMargin = dp(10);
        heroTop.addView(bellFrame, bellLp);
        LinearLayout romBadge = new LinearLayout(this);
        romBadge.setOrientation(LinearLayout.HORIZONTAL);
        romBadge.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable romBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.rgb(24, 34, 44), Color.rgb(16, 22, 30)});
        romBg.setCornerRadius(dp(16));
        romBg.setStroke(dp(1), Color.rgb(70, 90, 110));
        romBadge.setBackground(romBg);
        romBadge.setPadding(dp(8), dp(6), dp(10), dp(6));
        romBadgeInitial = text("A", 15, TEXT, true);
        romBadgeInitial.setGravity(Gravity.CENTER);
        GradientDrawable romDot = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(62, 207, 142), Color.rgb(24, 120, 90)});
        romDot.setCornerRadius(dp(10));
        romBadgeInitial.setBackground(romDot);
        romBadge.addView(romBadgeInitial,
                new LinearLayout.LayoutParams(dp(30), dp(30)));
        romBadgeName = text("Android", 12, GOLD, true);
        romBadgeName.setPadding(dp(8), 0, 0, 0);
        romBadgeName.setMaxLines(2);
        romBadge.addView(romBadgeName);
        heroTop.addView(romBadge);
        hero.addView(heroTop);

        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setPadding(0, dp(14), 0, 0);
        for (int i = 0; i < 3; i++) {
            TextView chip = text(s("checking_device"), 11, MUTED, true);
            chip.setPadding(dp(10), dp(5), dp(10), dp(5));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.rightMargin = dp(8);
            chip.setLayoutParams(clp);
            statusChips[i] = chip;
            chips.addView(chip);
        }
        hero.addView(chips);
        headerStatus = text("", 1, BG, false);
        headerStatus.setVisibility(View.GONE);
        hero.addView(headerStatus);
        FrameLayout heroFrame = new FrameLayout(this);
        heroFrame.setLayoutParams(heroLp);
        hero.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        heroFrame.addView(hero);
        FxViews.ShineView shine = new FxViews.ShineView(this);
        heroFrame.addView(shine, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(heroFrame);
        // pulsing status chips
        for (TextView chip : statusChips) {
            ObjectAnimator pulse = ObjectAnimator.ofFloat(
                    chip, "alpha", 1f, 0.72f);
            pulse.setDuration(1500);
            pulse.setRepeatCount(ValueAnimator.INFINITE);
            pulse.setRepeatMode(ValueAnimator.REVERSE);
            pulse.start();
        }

        updateBanner = new LinearLayout(this);
        updateBanner.setOrientation(LinearLayout.VERTICAL);
        updateBanner.setVisibility(View.GONE);
        root.addView(updateBanner);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), dp(4), dp(14), dp(96));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // bottom navigation with icons
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable navBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.rgb(24, 30, 41), Color.rgb(15, 19, 26)});
        navBg.setStroke(dp(1), CARD_EDGE);
        nav.setBackground(navBg);
        nav.setElevation(dp(8));
        nav.setPadding(dp(10), dp(8), dp(10), dp(10));
        String[] names = {s("tab_dashboard"), s("tab_apps"),
                s("tab_system"), s("tab_background"),
                s("tab_rom"), s("tab_settings")};
        int[] icons = {R.drawable.ic_gauge, R.drawable.ic_grid,
                R.drawable.ic_layers, R.drawable.ic_layers,
                R.drawable.ic_rom, R.drawable.ic_sliders};
        for (int i = 0; i < 6; i++) {
            final int idx = i;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(0, dp(7), 0, dp(7));
            ImageView icon = new ImageView(this);
            icon.setImageResource(icons[i]);
            cell.addView(icon, new LinearLayout.LayoutParams(dp(24), dp(24)));
            TextView label = text(names[i], 10, MUTED, true);
            label.setMaxLines(1);
            label.setGravity(Gravity.CENTER);
            label.setPadding(0, dp(3), 0, 0);
            cell.addView(label);
            cell.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showTab(idx); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = dp(3); lp.rightMargin = dp(3);
            cell.setLayoutParams(lp);
            tabCells[i] = cell;
            tabIcons[i] = icon;
            tabViews[i] = label;
            nav.addView(cell);
        }
        root.addView(nav);

        setContentView(root);
        paintTabs();
    }

    private void paintTabs() {
        for (int i = 0; i < 6; i++) {
            if (tabCells[i] == null) continue;
            boolean selected = i == currentTab;
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(16));
            if (selected) {
                g.setColor(Color.rgb(52, 40, 17));
                g.setStroke(dp(1), Color.rgb(120, 92, 36));
            } else {
                g.setColor(Color.TRANSPARENT);
            }
            tabCells[i].setBackground(g);
            tabIcons[i].setColorFilter(selected ? ACCENT : MUTED);
            tabViews[i].setTextColor(selected ? ACCENT : MUTED);
            tabIcons[i].animate().cancel();
            tabIcons[i].setScaleX(selected ? 1.18f : 1f);
            tabIcons[i].setScaleY(selected ? 1.18f : 1f);
        }
    }

    private void showTab(int idx) {
        showingNotifications = false;
        currentTab = idx;
        paintTabs();
        content.removeAllViews();
        if (!configLoaded) {
            content.addView(text(s("loading"), 14, MUTED, false));
            return;
        }
        try {
            if (idx == 0) buildDashboard();
            else if (idx == 1) buildAppsTab();
            else if (idx == 2) buildSystemTab();
            else if (idx == 3) buildBackgroundTab();
            else if (idx == 4) buildRomTab();
            else buildSettingsTab();
        } catch (Throwable t) {
            // Never leave a blank screen: log and show a simple fallback.
            android.util.Log.e("SBoost", "tab build failed idx=" + idx, t);
            content.removeAllViews();
            content.setAlpha(1f);
            content.setTranslationY(0f);
            LinearLayout warn = card();
            warn.addView(text(s("loading"), 15, ACCENT, true));
            warn.addView(text(String.valueOf(t), 12, MUTED, false));
            content.addView(warn);
            return;
        }
        // motion: fade/slide in, cards stagger. Reliability first
        // (hotfix v0.1.8): content is visible by default; animation is
        // pure enhancement with a guaranteed end state, and a safety
        // restore forces alpha/translation back even if an animator is
        // cancelled, disabled, or never runs.
        content.setAlpha(1f);
        content.setTranslationY(0f);
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        content.setAlpha(0f);
        content.setTranslationY(dp(14));
        content.animate().alpha(1f).translationY(0f)
                .setDuration(280)
                .withEndAction(new Runnable() {
                    @Override public void run() { forceContentVisible(); }
                }).start();
        int n = Math.min(content.getChildCount(), 14);
        for (int i = 0; i < n; i++) {
            final View child = content.getChildAt(i);
            child.setAlpha(0f);
            child.setTranslationY(dp(18));
            child.animate().alpha(1f).translationY(0f)
                    .setStartDelay(i * 45L).setDuration(340)
                    .withEndAction(new Runnable() {
                        @Override public void run() {
                            child.setAlpha(1f);
                            child.setTranslationY(0f);
                        }
                    }).start();
        }
        ui.postDelayed(new Runnable() {
            @Override public void run() { forceContentVisible(); }
        }, 1000);
    }

    /** Safety net: tab content must never stay invisible. */
    private void forceContentVisible() {
        if (content == null) return;
        content.setAlpha(1f);
        content.setTranslationY(0f);
        for (int i = 0; i < content.getChildCount(); i++) {
            View child = content.getChildAt(i);
            child.setAlpha(1f);
            child.setTranslationY(0f);
        }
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
                        applyPeakRefreshAsync();
                        syncBgAlertService();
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
                        + "echo BATT_TEMP $(cat /sys/class/power_supply/battery/temp 2>/dev/null); "
                        + "echo ZRAM_DISKSIZE $(cat /sys/block/zram0/disksize 2>/dev/null); "
                        + "echo CHG_STATUS $(cat /sys/class/power_supply/battery/status 2>/dev/null); "
                        + "echo CHG_CURRENT $(cat /sys/class/power_supply/battery/current_now 2>/dev/null); "
                        + "echo CHG_VOLTAGE $(cat /sys/class/power_supply/battery/voltage_now 2>/dev/null); "
                        + "echo CHG_CAPACITY $(cat /sys/class/power_supply/battery/capacity 2>/dev/null); "
                        + "echo CHG_COUNTER $(cat /sys/class/power_supply/battery/charge_counter 2>/dev/null); "
                        + "echo CHG_FULL $(cat /sys/class/power_supply/battery/charge_full 2>/dev/null); "
                        + "echo CHG_TYPE $(cat /sys/class/power_supply/battery/charge_type 2>/dev/null) $(cat /sys/class/power_supply/usb/usb_type 2>/dev/null); "
                        + "for n in /sys/class/power_supply/battery/input_suspend /sys/class/power_supply/battery/charging_enabled /sys/class/power_supply/battery/battery_charging_enabled /sys/class/power_supply/usb/input_suspend /sys/class/power_supply/battery/charge_control_limit /sys/class/power_supply/battery/charge_control_end_threshold /sys/class/qcom-battery/input_suspend /sys/class/qcom-battery/charging_enabled; do if [ -w \"$n\" ]; then echo CHG_NODE $n; break; fi; done; "
                        + "cat /data/adb/sboost/charge_state.conf 2>/dev/null; echo ---; "
                        + "dumpsys SurfaceFlinger 2>/dev/null | grep -m1 'GLES:'; "
                        + "echo SOC_MODEL $(getprop ro.soc.model 2>/dev/null) $(getprop ro.board.platform 2>/dev/null); "
                        + "for p in ro.modversion ro.mist.version ro.mistos.version ro.lineage.version ro.evolution.version ro.crdroid.version ro.pixelexperience.version ro.arrow.version ro.derpfest.version ro.rising.version ro.build.display.id ro.build.version.release; do echo \"ROMPROP $p=$(getprop $p 2>/dev/null)\"; done";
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

    private final java.util.Map<String, String> romProps =
            new HashMap<>();

    private void parseStatus(String out) {
        rootOk = false;
        modulePresent = false;
        moduleDisabled = false;
        watcherRunning = false;
        safeMode = false;
        socTempC = -1;
        gpuTempC = -1;
        battTempC = -1;
        zramDisksizeBytes = -1;
        chargeNode = "";
        chargeState = "";
        if (out == null) return;
        watcherKnown = true;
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
            else if (line.startsWith("game_active="))
                gameActive = "1".equals(line.substring(12).trim());
            else if (line.startsWith("game_pkg="))
                gamePkg = line.substring(9).trim();
            else if (line.contains("GLES:")) {
                String g = DeviceInfo.parseGpuRenderer(line);
                if (!g.isEmpty()) gpuModel = g;
            } else if (line.startsWith("ROMPROP ")) {
                String kv = line.substring(8);
                int eq = kv.indexOf('=');
                if (eq > 0) {
                    romProps.put(kv.substring(0, eq),
                            kv.substring(eq + 1).trim());
                    romInfo = RomInfo.detect(romProps);
                }
            } else if (line.startsWith("SOC_MODEL ")) {
                if (gpuModel.isEmpty())
                    gpuModel = line.substring(10).trim();
            }
            else if (line.startsWith("running")) watcherRunning = true;
            else if (line.startsWith("ZRAM_DISKSIZE ")) {
                try {
                    zramDisksizeBytes = Long.parseLong(line.substring(14).trim());
                } catch (NumberFormatException ignored) {}
            } else if (line.startsWith("CHG_STATUS ")) {
                chargeStatus = line.substring(11).trim();
            } else if (line.startsWith("CHG_CURRENT ")) {
                try { chargeCurrentRaw = Long.parseLong(line.substring(12).trim()); }
                catch (NumberFormatException ignored) {}
            } else if (line.startsWith("CHG_VOLTAGE ")) {
                try { chargeVoltageRaw = Long.parseLong(line.substring(12).trim()); }
                catch (NumberFormatException ignored) {}
            } else if (line.startsWith("CHG_CAPACITY ")) {
                try { chargeCapacity = Integer.parseInt(line.substring(13).trim()); }
                catch (NumberFormatException ignored) {}
            } else if (line.startsWith("CHG_COUNTER ")) {
                try { chargeCounterUah = Long.parseLong(line.substring(12).trim()); }
                catch (NumberFormatException ignored) {}
            } else if (line.startsWith("CHG_FULL ")) {
                try { chargeFullUah = Long.parseLong(line.substring(9).trim()); }
                catch (NumberFormatException ignored) {}
            } else if (line.startsWith("CHG_TYPE ")) {
                chargeType = line.substring(9).trim();
            } else if (line.startsWith("CHG_NODE ")) {
                chargeNode = line.substring(9).trim();
            } else if (line.startsWith("charge_state=")) {
                chargeState = line.substring(13).trim();
            } else if (line.startsWith("charge_node=")) {
                if (chargeNode.isEmpty())
                    chargeNode = line.substring(12).trim();
            } else if (line.startsWith("BATT_TEMP ")) {
                try {
                    long t = Long.parseLong(line.substring(10).trim());
                    battTempC = (t > 200 || t < -200) ? (int) (t / 10) : (int) t;
                } catch (NumberFormatException ignored) {}
            } else if (line.startsWith("TZ ")) {
                String[] f = line.split("\\s+");
                if (f.length < 3) continue;
                String type = f[1];
                try {
                    int tc = DeviceInfo.zoneTempC(Long.parseLong(f[2]));
                    if (tc < 0) continue;
                    if (DeviceInfo.isGpuZone(type)) {
                        if (tc > gpuTempC) gpuTempC = tc;
                    } else if (DeviceInfo.isCpuZone(type)) {
                        if (tc > socTempC) socTempC = tc;
                    }
                } catch (NumberFormatException ignored) {}
            }
        }
    }

    private void updateHeaderStatus() {
        if (romInfo != null && romBadgeName != null) {
            romBadgeName.setText(romInfo.display());
            romBadgeInitial.setText(romInfo.initial);
            GradientDrawable dot = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{romInfo.color, Color.rgb(20, 26, 36)});
            dot.setCornerRadius(dp(10));
            romBadgeInitial.setBackground(dot);
        }
        String[] labels = {
            rootOk ? s("root_ok") : s("no_root"),
            !modulePresent ? s("module_not_installed_status")
                : moduleDisabled ? s("module_disabled_status")
                : s("module_active_status")
                    + (moduleVersion.isEmpty() ? "" : " " + moduleVersion),
            watcherRunning ? s("watcher_running_status")
                           : s("watcher_stopped_status")
        };
        boolean[] good = {
            rootOk,
            modulePresent && !moduleDisabled,
            watcherRunning
        };
        for (int i = 0; i < 3; i++) {
            if (statusChips[i] == null) continue;
            statusChips[i].setText(labels[i]);
            statusChips[i].setTextColor(good[i] ? GREEN : ACCENT);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(20));
            g.setColor(good[i] ? Color.rgb(16, 42, 32)
                               : Color.rgb(48, 38, 16));
            g.setStroke(dp(1), good[i] ? Color.rgb(30, 92, 64)
                                       : Color.rgb(110, 84, 32));
            statusChips[i].setBackground(g);
        }
        updateBellBadge();
    }

    // ------------------------------------------------------------ dashboard
    private TextView dynProfile, dynStats, dynGuard;
    private TextView dynFps, dynDisplay, dynCharge, dynChargeState;
    private LinearLayout hzChips;
    private FxViews.BatteryWave dynBattBar;
    private ProgressBar dynRamBar;
    private FxViews.FpsGauge dynFpsGauge;
    private FxViews.HistoryGraph graphFps, graphTemp, graphRam;
    private TextView dynGameStatus;
    private TextView infoBattery, infoNetwork, infoThermal, infoDisplay;
    private TextView infoRamText, infoStorageText;
    private FxViews.RingGauge infoRamRing, infoStorageRing;
    private LinearLayout infoVolumes;
    private String volumeSignature = "";
    private final Map<String, Float> volumeSmoothPct = new HashMap<>();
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
        dynProfile = text("", 28, TEXT, true);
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
        dynRamBar.setProgressTintList(ColorStateList.valueOf(ACCENT));
        dynRamBar.setProgressBackgroundTintList(
                ColorStateList.valueOf(Color.rgb(42, 50, 64)));
        status.addView(dynRamBar);
        dynStats = text("", 13, MUTED, false);
        status.addView(dynStats);
        content.addView(status);

        buildInfoGrid();
        buildGameCard();
        buildGraphsCard();

        // FPS + display card
        content.addView(sectionTitle(s("fps_display_section")));
        LinearLayout disp = card();
        dynFpsGauge = new FxViews.FpsGauge(this);
        LinearLayout.LayoutParams gaugeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(150));
        dynFpsGauge.setLayoutParams(gaugeLp);
        disp.addView(dynFpsGauge);
        dynFps = text(s("fps_label") + "  —", 15, GOLD, true);
        dynFps.setGravity(Gravity.CENTER);
        disp.addView(dynFps);
        dynDisplay = text("", 13, MUTED, false);
        disp.addView(dynDisplay);
        hzChips = new LinearLayout(this);
        hzChips.setOrientation(LinearLayout.HORIZONTAL);
        hzChips.setPadding(0, dp(10), 0, dp(2));
        disp.addView(hzChips);
        disp.addView(guardRow(s("peak_title"), s("peak_desc"),
                config.peakRefresh, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        config.peakRefresh = v;
                        saveConfigAsync(s("save_failed"));
                        applyPeakRefreshAsync();
                    }
                }));
        disp.addView(guardRow(s("fps_lock"), s("fps_lock_desc"),
                config.fpsLock,
                new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(
                            CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        config.fpsLock = v;
                        if (v && config.fpsLockHz <= 0) {
                            config.fpsLockHz = DisplayModes.maxRate(
                                    displayRates());
                        }
                        saveConfigAsync(s("save_failed"));
                        applyPeakRefreshAsync();
                    }
                }));
        content.addView(disp);

        buildCpuCard();

        // prominent overlay toggle (also in Settings)
        LinearLayout ovCard = card();
        ovCard.addView(guardRow(s("overlay_title"), s("overlay_desc"),
                isOverlayRunning(), new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        if (v) startOverlay(b);
                        else stopService(new Intent(MainActivity.this,
                                OverlayService.class));
                    }
                }));
        content.addView(ovCard);

        // charging monitor + safe drain-reduction boost
        content.addView(sectionTitle(s("charging_section")));
        LinearLayout chg = card();
        dynCharge = text("—", 15, TEXT, true);
        chg.addView(dynCharge);
        dynBattBar = new FxViews.BatteryWave(this);
        LinearLayout.LayoutParams battLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(22));
        battLp.topMargin = dp(10); battLp.bottomMargin = dp(6);
        dynBattBar.setLayoutParams(battLp);
        chg.addView(dynBattBar);
        chg.addView(guardRow(s("charge_boost"), s("charge_boost_desc"),
                config.chargeBoost, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        config.chargeBoost = v;
                        saveConfigAsync(s("save_failed"));
                    }
                }));
        dynChargeState = text("", 13, ACCENT, true);
        chg.addView(dynChargeState);
        if (chargeNode.isEmpty() && rootOk && modulePresent) {
            TextView unsup = text("⚠ " + s("charge_unsupported"),
                    12, ACCENT, false);
            unsup.setPadding(0, dp(6), 0, dp(6));
            chg.addView(unsup);
        }
        chg.addView(guardRow(s("charge_bypass"), s("charge_bypass_desc"),
                config.chargeBypass, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        config.chargeBypass = v;
                        saveConfigAsync(s("save_failed"));
                        refreshStatus(false);
                    }
                }));
        TextView bypassHonest = text(s("charge_bypass_honest"), 12, MUTED, false);
        bypassHonest.setPadding(0, dp(2), 0, dp(6));
        chg.addView(bypassHonest);
        chg.addView(buildChargeLimitSelector());
        if (!chargeNode.isEmpty()) {
            TextView nodeText = text(s("charge_node", chargeNode),
                    11, MUTED, false);
            nodeText.setPadding(0, dp(4), 0, dp(4));
            chg.addView(nodeText);
        }
        chg.addView(guardRow(s("charge_priority"),
                s("charge_priority_desc"), config.chargePriority,
                new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        config.chargePriority = v;
                        saveConfigAsync(s("save_failed"));
                    }
                }));
        TextView cpWarn = text("⚠ " + s("charge_priority_warn"), 12, ACCENT, false);
        chg.addView(cpWarn);
        int assigned = 0;
        for (String tier : config.chargeApps.values()) {
            if (!"keep".equals(tier)) assigned++;
        }
        chg.addView(text(assigned == 0 ? s("charge_priority_none")
                : s("charge_priority") + ": " + assigned, 12, MUTED, false));
        Button cpPick = actionButton(s("charge_priority_pick"));
        cpPick.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showChargePriorityPicker(); }
        });
        chg.addView(cpPick);
        TextView chgHonest = text(s("charging_honest"), 12, MUTED, false);
        chgHonest.setPadding(0, dp(8), 0, 0);
        chg.addView(chgHonest);
        content.addView(chg);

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
        adv.addView(buildZramSelector());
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

    // ------------------------------------------------- device info grid
    private LinearLayout infoCard(String title, String iconType) {
        LinearLayout c = card();
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        FxViews.AnimatedIcon icon =
                new FxViews.AnimatedIcon(this, iconType);
        GradientDrawable badge = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.rgb(64, 49, 20), Color.rgb(38, 29, 12)});
        badge.setCornerRadius(dp(10));
        badge.setStroke(dp(1), Color.rgb(120, 92, 36));
        icon.setBackground(badge);
        icon.setPadding(dp(6), dp(6), dp(6), dp(6));
        head.addView(icon, new LinearLayout.LayoutParams(dp(32), dp(32)));
        TextView tt = text(title, 13, GOLD, true);
        tt.setPadding(dp(10), 0, 0, 0);
        tt.setLetterSpacing(0.08f);
        tt.setLines(1);
        tt.setEllipsize(android.text.TextUtils.TruncateAt.END);
        head.addView(tt);
        c.addView(head);
        return c;
    }

    private void addInfoRow(LinearLayout a, LinearLayout b) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        // MATCH_PARENT height: both cards in a row always exactly
        // equal height, never taller/shorter than the partner.
        LinearLayout.LayoutParams lpA = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lpA.rightMargin = dp(6);
        a.setLayoutParams(lpA);
        LinearLayout.LayoutParams lpB = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lpB.leftMargin = dp(6);
        b.setLayoutParams(lpB);
        row.addView(a);
        row.addView(b);
        content.addView(row);
    }


    /** Fixed line count so live-updating info cards never resize /
     *  push neighbouring cards around (network jitter fix v0.3.3). */
    private void stabilizeInfoText(TextView tv, int lines) {
        tv.setLines(lines);
        tv.setMinLines(lines);
        tv.setMaxLines(lines);
        tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
    }

    private void buildInfoGrid() {
        content.addView(sectionTitle(s("info_section")));
        LinearLayout batt = infoCard(s("info_battery"), "bolt");
        infoBattery = text("—", 15, TEXT, true);
        infoBattery.setPadding(0, dp(8), 0, 0);
        stabilizeInfoText(infoBattery, 3);
        batt.addView(infoBattery);
        LinearLayout net = infoCard(s("info_network"), "network");
        infoNetwork = text("—", 15, TEXT, true);
        infoNetwork.setPadding(0, dp(8), 0, 0);
        stabilizeInfoText(infoNetwork, 3);
        net.addView(infoNetwork);
        addInfoRow(batt, net);

        LinearLayout therm = infoCard(s("info_thermal"), "thermal");
        infoThermal = text("—", 15, TEXT, true);
        infoThermal.setPadding(0, dp(8), 0, 0);
        stabilizeInfoText(infoThermal, 3);
        therm.addView(infoThermal);
        LinearLayout dispC = infoCard(s("info_display"), "display");
        infoDisplay = text("—", 15, TEXT, true);
        infoDisplay.setPadding(0, dp(8), 0, 0);
        stabilizeInfoText(infoDisplay, 3);
        dispC.addView(infoDisplay);
        addInfoRow(therm, dispC);

        LinearLayout ramC = infoCard(s("info_ram"), "ram");
        infoRamRing = new FxViews.RingGauge(this);
        infoRamRing.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(104)));
        ramC.addView(infoRamRing);
        infoRamText = text("—", 12, MUTED, false);
        infoRamText.setGravity(Gravity.CENTER);
        ramC.addView(infoRamText);
        Button boostBtn = actionButton(s("ram_boost_now"));
        boostBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        boostBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { runRamBoost(); }
        });
        ramC.addView(boostBtn);
        ramC.addView(guardRow(s("ram_boost_auto"),
                s("ram_boost_auto_desc"), config.ramBoostAuto,
                new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(
                            CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        config.ramBoostAuto = v;
                        saveConfigAsync(s("save_failed"));
                    }
                }));
        TextView intervalLabel = text(s("ram_boost_interval"),
                11, GOLD, true);
        ramC.addView(intervalLabel);
        LinearLayout intervalRow = new LinearLayout(this);
        intervalRow.setOrientation(LinearLayout.HORIZONTAL);
        intervalRow.setPadding(0, dp(6), 0, 0);
        for (final int mins : new int[]{5, 10, 15, 30}) {
            boolean selected = config.ramBoostIntervalMin == mins;
            TextView chip = text(s("minutes_label",
                    String.valueOf(mins)), 11,
                    selected ? ACCENT : MUTED, selected);
            chip.setPadding(dp(9), dp(6), dp(9), dp(6));
            GradientDrawable g = new GradientDrawable();
            g.setColor(selected ? Color.rgb(52, 40, 17)
                                : Color.rgb(30, 37, 50));
            g.setCornerRadius(dp(14));
            g.setStroke(dp(1), selected ? ACCENT : CARD_EDGE);
            chip.setBackground(g);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.rightMargin = dp(6);
            chip.setLayoutParams(clp);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    config.ramBoostIntervalMin = mins;
                    saveConfigAsync(s("save_failed"));
                    showTab(0);
                }
            });
            intervalRow.addView(chip);
        }
        ramC.addView(intervalRow);
        LinearLayout storC = infoCard(s("info_storage"), "storage");
        infoStorageRing = new FxViews.RingGauge(this);
        infoStorageRing.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(104)));
        storC.addView(infoStorageRing);
        infoStorageText = text("—", 12, MUTED, false);
        infoStorageText.setGravity(Gravity.CENTER);
        stabilizeInfoText(infoStorageText, 2);
        storC.addView(infoStorageText);
        infoVolumes = new LinearLayout(this);
        infoVolumes.setOrientation(LinearLayout.VERTICAL);
        storC.addView(infoVolumes);
        volumeSignature = "";
        addInfoRow(ramC, storC);
        updateInfoDynamic();
    }

    private void updateInfoDynamic() {
        if (infoBattery == null) return;
        Intent batt = registerReceiver(null,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int level = -1;
        boolean charging = "Charging".equals(chargeStatus)
                || "Full".equals(chargeStatus);
        if (batt != null) {
            int l = batt.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int sc = batt.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (l >= 0 && sc > 0) level = l * 100 / sc;
            int st = batt.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            charging = st == BatteryManager.BATTERY_STATUS_CHARGING
                    || st == BatteryManager.BATTERY_STATUS_FULL;
        }
        int pct = chargeCapacity >= 0 ? chargeCapacity : level;
        StringBuilder bb = new StringBuilder();
        bb.append(pct >= 0 ? pct + "%" : "—");
        if (battTempC >= 0) bb.append("   ").append(battTempC).append("°C");
        bb.append("\n").append(charging ? s("charge_charging")
                : s("charge_discharging"));
        infoBattery.setText(bb.toString());

        // network (v0.1.9): all-networks scan + Wi-Fi/telephone
        // fallbacks + live TrafficStats speed. Never claim Offline
        // while traffic is flowing (MistOS active-network quirk).
        String netText = s("net_offline");
        try {
            long nowMs = System.currentTimeMillis();
            long rx = TrafficStats.getTotalRxBytes();
            long tx = TrafficStats.getTotalTxBytes();
            if (rx >= 0 && tx >= 0 && netLastRx >= 0) {
                long down = DeviceInfo.speedBytesPerSec(
                        netLastRx, rx, nowMs - netLastAtMs);
                long up = DeviceInfo.speedBytesPerSec(
                        netLastTx, tx, nowMs - netLastAtMs);
                if (down >= 0 && up >= 0) {
                    // EMA smoothing so numbers don't flicker wildly
                    netSmoothDown = netSmoothDown < 0 ? down
                            : netSmoothDown * 0.6 + down * 0.4;
                    netSmoothUp = netSmoothUp < 0 ? up
                            : netSmoothUp * 0.6 + up * 0.4;
                    netSpeedText = s("net_live_speed",
                            DeviceInfo.formatSpeed(
                                    Math.round(netSmoothDown)),
                            DeviceInfo.formatSpeed(
                                    Math.round(netSmoothUp)));
                }
            }
            if (rx >= 0 && tx >= 0) {
                netLastRx = rx; netLastTx = tx; netLastAtMs = nowMs;
            }
            ConnectivityManager cm = (ConnectivityManager)
                    getSystemService(Context.CONNECTIVITY_SERVICE);
            boolean wifi = false, cellular = false, ethernet = false;
            if (cm != null) {
                try {
                    for (Network n : cm.getAllNetworks()) {
                        NetworkCapabilities caps =
                                cm.getNetworkCapabilities(n);
                        if (caps == null) continue;
                        if (caps.hasTransport(
                                NetworkCapabilities.TRANSPORT_WIFI)) {
                            wifi = true;
                        }
                        if (caps.hasTransport(
                                NetworkCapabilities.TRANSPORT_CELLULAR)) {
                            cellular = true;
                        }
                        if (caps.hasTransport(
                                NetworkCapabilities.TRANSPORT_ETHERNET)) {
                            ethernet = true;
                        }
                    }
                } catch (Exception ignored) {}
                if (!wifi && !cellular && !ethernet) {
                    try {
                        Network active = cm.getActiveNetwork();
                        NetworkCapabilities caps = active != null
                                ? cm.getNetworkCapabilities(active) : null;
                        if (caps != null) {
                            wifi = caps.hasTransport(
                                    NetworkCapabilities.TRANSPORT_WIFI);
                            cellular = caps.hasTransport(
                                    NetworkCapabilities.TRANSPORT_CELLULAR);
                            ethernet = caps.hasTransport(
                                    NetworkCapabilities.TRANSPORT_ETHERNET);
                        }
                    } catch (Exception ignored) {}
                }
            }
            WifiManager wm = (WifiManager) getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            WifiInfo wi = wm != null ? wm.getConnectionInfo() : null;
            int wifiSpeed = wi != null ? wi.getLinkSpeed() : -1;
            int wifiRssi = wi != null ? wi.getRssi() : Integer.MIN_VALUE;
            if (!wifi && wi != null && wifiRssi > -127 && wifiRssi < 0
                    && wi.getIpAddress() != 0) {
                wifi = true;
            }
            TelephonyManager tm = (TelephonyManager)
                    getSystemService(Context.TELEPHONY_SERVICE);
            String mobileType = "";
            int mobileDbm = Integer.MIN_VALUE;
            if (tm != null) {
                try {
                    mobileType = DeviceInfo.networkTypeLabel(
                            tm.getDataNetworkType());
                } catch (Exception ignored) {}
                try {
                    if (Build.VERSION.SDK_INT >= 28
                            && tm.getSignalStrength() != null) {
                        for (android.telephony.CellSignalStrength css
                                : tm.getSignalStrength()
                                        .getCellSignalStrengths()) {
                            int d = css.getDbm();
                            if (d < 0 && d > mobileDbm) mobileDbm = d;
                        }
                    }
                } catch (Exception ignored) {}
                if (!cellular && !mobileType.isEmpty()
                        && tm.getDataState()
                                == TelephonyManager.DATA_CONNECTED) {
                    cellular = true;
                }
            }
            // Exactly 3 lines always (type / detail / live speed)
            // so the card height never jumps as traffic changes.
            String typeLine;
            String detailLine = "—";
            if (wifi) {
                typeLine = s("net_wifi");
                StringBuilder d = new StringBuilder();
                if (wifiSpeed > 0) {
                    d.append(s("net_speed",
                            String.valueOf(wifiSpeed)));
                }
                if (wifiRssi > -127 && wifiRssi < 0) {
                    if (d.length() > 0) d.append(" · ");
                    d.append(s("net_signal",
                            String.valueOf(wifiRssi),
                            String.valueOf(
                                    DeviceInfo.rssiPercent(wifiRssi))));
                }
                if (d.length() > 0) detailLine = d.toString();
            } else if (cellular) {
                typeLine = s("net_mobile")
                        + (mobileType.isEmpty() ? ""
                                : "  " + mobileType);
                if (mobileDbm != Integer.MIN_VALUE) {
                    detailLine = s("net_signal",
                            String.valueOf(mobileDbm),
                            String.valueOf(
                                    DeviceInfo.mobilePercent(mobileDbm)));
                }
            } else if (ethernet || netSmoothDown > 1024
                    || netSmoothUp > 1024) {
                typeLine = s("net_online");
            } else {
                typeLine = s("net_offline");
            }
            if (netSpeedText.isEmpty()) {
                netSpeedText = s("net_live_speed",
                        DeviceInfo.formatSpeed(0),
                        DeviceInfo.formatSpeed(0));
            }
            netText = typeLine + "\n" + detailLine + "\n"
                    + netSpeedText;
        } catch (Exception ignored) {}
        infoNetwork.setText(netText);

        StringBuilder tb = new StringBuilder();
        tb.append(s("cpu_label")).append(": ")
          .append(socTempC >= 0 ? socTempC + "°C" : "—");
        tb.append("\n").append(s("gpu_label")).append(": ")
          .append(gpuTempC >= 0 ? gpuTempC + "°C" : "—");
        tb.append("\n").append(s(thermalStateKeySafe()));
        infoThermal.setText(tb.toString());

        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        StringBuilder db = new StringBuilder();
        db.append(gpuModel.isEmpty() ? "—" : gpuModel);
        db.append("\n").append(s("display_resolution",
                String.valueOf(dm.widthPixels),
                String.valueOf(dm.heightPixels)));
        db.append("  ").append(currentHz()).append(" Hz");
        infoDisplay.setText(db.toString());

        ActivityManager am = (ActivityManager)
                getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        long ramUsed = mi.totalMem - mi.availMem;
        int ramPct = DeviceInfo.percent(ramUsed, mi.totalMem);
        infoRamRing.setPercent(ramPct, ramPct >= 85 ? RED : ACCENT);
        infoRamText.setText(s("used_of", DeviceInfo.formatGb(ramUsed),
                DeviceInfo.formatGb(mi.totalMem)));

        try {
            StatFs fs = new StatFs(
                    Environment.getDataDirectory().getAbsolutePath());
            long total = fs.getTotalBytes();
            long used = total - fs.getAvailableBytes();
            int storPct = DeviceInfo.percent(used, total);
            infoStorageRing.setPercent(storPct,
                    storPct >= 90 ? RED : GREEN);
            infoStorageText.setText(s("storage_internal") + "\n"
                    + s("used_of", DeviceInfo.formatGb(used),
                    DeviceInfo.formatGb(total)));
        } catch (Exception ignored) {}
        updateStorageVolumes();
    }


    // ---- storage volumes: internal ring above + SD / USB rows below.
    // Enumerated every dashboard refresh so plug/unplug appears live;
    // rows are rebuilt only when the volume set changes (no jitter).
    private void updateStorageVolumes() {
        if (infoVolumes == null) return;
        try {
            LinkedHashMap<String, String[]> vols =
                    new LinkedHashMap<>(); // path -> [label, state]
            StorageManager sm = (StorageManager)
                    getSystemService(Context.STORAGE_SERVICE);
            if (sm != null) {
                for (StorageVolume v : sm.getStorageVolumes()) {
                    if (v.isPrimary() || v.isEmulated()) continue;
                    String path = null;
                    try {
                        if (Build.VERSION.SDK_INT >= 30
                                && v.getDirectory() != null) {
                            path = v.getDirectory().getAbsolutePath();
                        }
                    } catch (Exception ignored) {}
                    if (path == null) {
                        // pre-Android-11 path via reflection
                        // (getPath removed from newer SDK stubs)
                        try {
                            Object r = StorageVolume.class
                                    .getMethod("getPath").invoke(v);
                            if (r != null) path = r.toString();
                        } catch (Exception ignored) {}
                    }
                    String desc = null;
                    try { desc = v.getDescription(this); }
                    catch (Exception ignored) {}
                    int kind = StorageVolumes.classify(v.isPrimary(),
                            v.isEmulated(), v.isRemovable(), desc, path);
                    String label = kind == StorageVolumes.USB
                            ? s("storage_usb")
                            : kind == StorageVolumes.SD_CARD
                            ? s("storage_sd") : s("storage_other");
                    if (desc != null && !desc.trim().isEmpty()
                            && !desc.equalsIgnoreCase(label)) {
                        label = label + " · " + desc.trim();
                    }
                    String key = path != null ? path : label;
                    vols.put(key, new String[]{label, v.getState(),
                            path == null ? "" : path});
                }
            }
            // Fallback: app-specific dirs reveal removable volumes even
            // when StorageManager hides them.
            File[] ext = getExternalFilesDirs(null);
            if (ext != null) {
                for (File f : ext) {
                    if (f == null) continue;
                    String fp = f.getAbsolutePath();
                    int idx = fp.indexOf("/Android/");
                    String root = idx > 0 ? fp.substring(0, idx) : fp;
                    if (root.contains("emulated")
                            || vols.containsKey(root)) continue;
                    int kind = StorageVolumes.classify(false, false,
                            true, null, root);
                    vols.put(root, new String[]{
                            kind == StorageVolumes.USB
                                    ? s("storage_usb")
                                    : s("storage_sd"),
                            Environment.MEDIA_MOUNTED, root});
                }
            }
            List<String> keys = new ArrayList<>();
            for (Map.Entry<String, String[]> e : vols.entrySet()) {
                keys.add(e.getKey() + ":" + e.getValue()[1]);
            }
            String sig = StorageVolumes.signature(
                    keys.toArray(new String[0]));
            if (!sig.equals(volumeSignature)) {
                volumeSignature = sig;
                infoVolumes.removeAllViews();
                for (Map.Entry<String, String[]> e : vols.entrySet()) {
                    infoVolumes.addView(buildVolumeRow(e.getKey(),
                            e.getValue()[0],
                            Environment.MEDIA_MOUNTED.equals(
                                    e.getValue()[1])
                            || Environment.MEDIA_MOUNTED_READ_ONLY
                                    .equals(e.getValue()[1])));
                }
            }
            // Update values in place (fixed-height rows, smoothed %).
            int i = 0;
            for (Map.Entry<String, String[]> e : vols.entrySet()) {
                if (i >= infoVolumes.getChildCount()) break;
                View row = infoVolumes.getChildAt(i++);
                TextView detail = (TextView) row.getTag();
                ProgressBar bar = (ProgressBar)
                        ((LinearLayout) row).getChildAt(1);
                String path = e.getValue()[2];
                boolean mounted = Environment.MEDIA_MOUNTED.equals(
                        e.getValue()[1])
                        || Environment.MEDIA_MOUNTED_READ_ONLY.equals(
                                e.getValue()[1]);
                if (!mounted || path.isEmpty()) {
                    detail.setText(s("storage_not_mounted"));
                    bar.setProgress(0);
                    continue;
                }
                try {
                    StatFs fs = new StatFs(path);
                    long total = fs.getTotalBytes();
                    long free = fs.getAvailableBytes();
                    long used = total - free;
                    int pct = DeviceInfo.percent(used, total);
                    Float prev = volumeSmoothPct.get(e.getKey());
                    float smooth = StorageVolumes.smoothPercent(
                            prev == null ? -1f : prev, pct);
                    volumeSmoothPct.put(e.getKey(), smooth);
                    bar.setProgress(Math.round(smooth));
                    bar.setProgressTintList(ColorStateList.valueOf(
                            pct >= 90 ? RED : GREEN));
                    detail.setText(s("storage_volume_detail",
                            String.valueOf(pct),
                            DeviceInfo.formatGb(used),
                            DeviceInfo.formatGb(total),
                            DeviceInfo.formatGb(free)));
                } catch (Exception ex) {
                    detail.setText(s("storage_not_mounted"));
                    bar.setProgress(0);
                }
            }
        } catch (Exception ignored) {}
    }

    private LinearLayout buildVolumeRow(String key, String label,
                                        boolean mounted) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(58));
        lp.topMargin = dp(8);
        row.setLayoutParams(lp);
        TextView title = text(label, 12, mounted ? TEXT : MUTED, true);
        stabilizeInfoText(title, 1);
        row.addView(title);
        ProgressBar bar = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(8));
        barLp.topMargin = dp(4); barLp.bottomMargin = dp(4);
        bar.setLayoutParams(barLp);
        bar.setProgressTintList(ColorStateList.valueOf(GREEN));
        bar.setProgressBackgroundTintList(
                ColorStateList.valueOf(Color.rgb(42, 50, 64)));
        row.addView(bar);
        TextView detail = text("—", 11, MUTED, false);
        stabilizeInfoText(detail, 1);
        row.addView(detail);
        row.setTag(detail);
        return row;
    }

    private String thermalStateKeySafe() {
        return DeviceInfo.thermalStateKey(socTempC, gpuTempC, battTempC);
    }

    // ------------------------------------------------- game mode card
    private void buildGameCard() {
        content.addView(sectionTitle(s("game_section")));
        LinearLayout c = card();
        dynGameStatus = text("", 15, ACCENT, true);
        c.addView(dynGameStatus);
        c.addView(guardRow(s("game_mode"), s("game_mode_desc"),
                config.gameMode, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        config.gameMode = v;
                        saveConfigAsync(s("save_failed"));
                        updateGameStatus();
                    }
                }));
        c.addView(guardRow(s("game_heads_up"), s("game_heads_up_desc"),
                config.gameHeadsUp, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        config.gameHeadsUp = v;
                        saveConfigAsync(s("save_failed"));
                    }
                }));
        c.addView(guardRow(s("game_overlay"), s("game_overlay_desc"),
                config.gameOverlay, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        config.gameOverlay = v;
                        saveConfigAsync(s("save_failed"));
                    }
                }));
        Button pick = actionButton(s("game_pick"));
        pick.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showGamePicker(); }
        });
        c.addView(pick);
        content.addView(c);
        updateGameStatus();
    }

    private void updateGameStatus() {
        if (dynGameStatus == null) return;
        if (gameActive) {
            dynGameStatus.setText(s("game_status_on",
                    gamePkg.isEmpty() ? "…" : gamePkg));
        } else if (config.games.isEmpty()) {
            dynGameStatus.setText(s("game_none"));
        } else {
            dynGameStatus.setText(s("game_status_off") + "  ·  "
                    + s("game_count", String.valueOf(config.games.size())));
        }
    }

    private void showGamePicker() {
        bg.execute(new Runnable() {
            @Override public void run() {
                final List<AppEntry> apps = loadInstalledApps();
                // suggested games first, then selected, then label
                Collections.sort(apps, new Comparator<AppEntry>() {
                    @Override public int compare(AppEntry a, AppEntry b) {
                        boolean as = config.games.contains(a.pkg);
                        boolean bs = config.games.contains(b.pkg);
                        if (as != bs) return as ? -1 : 1;
                        if (a.isGame != b.isGame) return a.isGame ? -1 : 1;
                        return a.label.compareToIgnoreCase(b.label);
                    }
                });
                ui.post(new Runnable() {
                    @Override public void run() {
                        ScrollView sv = new ScrollView(MainActivity.this);
                        LinearLayout list = new LinearLayout(MainActivity.this);
                        list.setOrientation(LinearLayout.VERTICAL);
                        list.setPadding(dp(8), dp(8), dp(8), dp(8));
                        list.addView(text(s("game_suggested"),
                                12, ACCENT, false));
                        for (final AppEntry e : apps) {
                            LinearLayout row = new LinearLayout(
                                    MainActivity.this);
                            row.setOrientation(LinearLayout.HORIZONTAL);
                            row.setGravity(Gravity.CENTER_VERTICAL);
                            row.setPadding(dp(6), dp(10), dp(6), dp(10));
                            ImageView icon = new ImageView(MainActivity.this);
                            if (e.icon != null) icon.setImageDrawable(e.icon);
                            row.addView(icon, new LinearLayout.LayoutParams(
                                    dp(36), dp(36)));
                            LinearLayout texts = new LinearLayout(
                                    MainActivity.this);
                            texts.setOrientation(LinearLayout.VERTICAL);
                            texts.setPadding(dp(10), 0, dp(8), 0);
                            texts.addView(text(e.label, 14, TEXT, false));
                            texts.addView(text(e.pkg, 11, MUTED, false));
                            row.addView(texts, new LinearLayout.LayoutParams(
                                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                            final CheckBox cb = new CheckBox(MainActivity.this);
                            suppressListeners = true;
                            cb.setChecked(config.games.contains(e.pkg));
                            suppressListeners = false;
                            cb.setOnCheckedChangeListener(
                                    new CompoundButton.OnCheckedChangeListener() {
                                @Override public void onCheckedChanged(
                                        CompoundButton b, boolean v) {
                                    if (suppressListeners) return;
                                    if (v) {
                                        if (!SBoostConfig.isValidPackage(e.pkg))
                                            return;
                                        config.games.add(e.pkg);
                                    } else {
                                        config.games.remove(e.pkg);
                                    }
                                    saveConfigAsync(s("save_failed"));
                                    updateGameStatus();
                                }
                            });
                            row.addView(cb);
                            list.addView(row);
                        }
                        sv.addView(list);
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle(s("game_pick"))
                                .setView(sv)
                                .setPositiveButton(s("close"), null)
                                .show();
                    }
                });
            }
        });
    }

    // ------------------------------------------------- live graphs
    private void buildGraphsCard() {
        LinearLayout c = card();
        c.addView(text(s("fps_history"), 12, GOLD, true));
        graphFps = new FxViews.HistoryGraph(this);
        graphFps.configure(120f, GREEN);
        graphFps.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));
        c.addView(graphFps);
        c.addView(text(s("temp_history"), 12, GOLD, true));
        graphTemp = new FxViews.HistoryGraph(this);
        graphTemp.configure(100f, RED);
        graphTemp.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));
        c.addView(graphTemp);
        c.addView(text(s("ram_history"), 12, GOLD, true));
        graphRam = new FxViews.HistoryGraph(this);
        graphRam.configure(100f, ACCENT);
        graphRam.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));
        c.addView(graphRam);
        content.addView(c);
    }

    private TextView sectionTitle(String s) {
        TextView t = text(s.toUpperCase(Locale.ROOT), 12, GOLD, true);
        t.setLetterSpacing(0.14f);
        t.setPadding(dp(6), dp(14), 0, dp(9));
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
            e.getValue().setBackground(accentBg(selected));
            e.getValue().setElevation(selected ? dp(10) : dp(4));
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
        row.setPadding(0, dp(8), 0, dp(8));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(title, 14, TEXT, true));
        texts.addView(text(desc, 12, MUTED, false));
        row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        styleSwitch(sw);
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
            case "charging_boost":
                guardText = s("guard_charging");
                break;
            case "game_mode":
                guardText = s("guard_game");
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
        updateChargeDynamic(level);
        updateInfoDynamic();
        updateGameStatus();
        if (graphTemp != null && socTempC >= 0) graphTemp.push(socTempC);
        if (graphRam != null) graphRam.push(pct);
    }

    private void updateChargeDynamic(int battLevel) {
        if (dynCharge == null) return;
        String statusText;
        switch (chargeStatus) {
            case "Charging": statusText = s("charge_charging"); break;
            case "Discharging": statusText = s("charge_discharging"); break;
            case "Full": statusText = s("charge_full"); break;
            case "Not charging": statusText = s("charge_not_charging"); break;
            default: statusText = chargeStatus.isEmpty() ? "—" : chargeStatus;
        }
        long ma = ChargeMath.currentMa(chargeCurrentRaw);
        double volts = ChargeMath.voltageV(chargeVoltageRaw);
        double watts = ChargeMath.watts(ma, volts);
        StringBuilder cb = new StringBuilder();
        cb.append(s("charge_status", statusText));
        int pct = chargeCapacity >= 0 ? chargeCapacity : battLevel;
        if (pct >= 0) cb.append("  ·  ").append(pct).append("%");
        if (battTempC >= 0) cb.append("  ·  ").append(battTempC).append("°C");
        cb.append("\n");
        if (watts >= 0) {
            cb.append(s("charge_power",
                    String.format(Locale.ROOT, "%.1f", watts)));
            cb.append("  ·  ").append(s("charge_current_voltage",
                    String.valueOf(Math.abs(ma)),
                    String.format(Locale.ROOT, "%.2f", volts)));
        } else {
            cb.append(s("charge_power", "—"));
        }
        if ("Charging".equals(chargeStatus)) {
            long sec = ChargeMath.secondsToFull(
                    chargeCounterUah, chargeFullUah, Math.abs(ma));
            if (sec > 0) {
                cb.append("\n").append(s("charge_time_full",
                        ProcList.formatRuntime(sec)));
            }
        }
        String prettyType = ChargeControl.prettyChargerType(chargeType);
        if (!prettyType.isEmpty()) {
            cb.append("\n").append(s("charge_type", prettyType));
        }
        dynCharge.setText(cb.toString());
        if (dynBattBar != null && pct >= 0) dynBattBar.setPercent(pct);
        if (dynChargeState != null) {
            String st = "";
            if ("bypass".equals(chargeState)) st = s("charge_state_bypass");
            else if ("limit".equals(chargeState)) st = s("charge_state_limit");
            dynChargeState.setText(st);
            dynChargeState.setVisibility(st.isEmpty()
                    ? View.GONE : View.VISIBLE);
        }
    }

    // ------------------------------------------------------------ apps tab
    private static final class AppEntry {
        String pkg;
        String label;
        Drawable icon;
        boolean isGame;
        boolean system;
        boolean enabled = true;
        boolean protectedApp;
        long sizeBytes = -1;
        String sourceDir = "";
        boolean splitApk;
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
            try {
                ApplicationInfo ai = ri.activityInfo.applicationInfo;
                e.isGame = (Build.VERSION.SDK_INT >= 26
                        && ai.category == ApplicationInfo.CATEGORY_GAME)
                        || (ai.flags & ApplicationInfo.FLAG_IS_GAME) != 0;
            } catch (Exception ignored) {}
            try { e.icon = ri.loadIcon(pm); } catch (Exception ignored) {}
            byPkg.put(pkg, e);
        }
        // also include selected packages even if they have no launcher entry
        java.util.Set<String> extra = new java.util.HashSet<>(config.apps.keySet());
        extra.addAll(config.games);
        for (String pkg : extra) {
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


    // ------------------------------------------------- system apps tab
    private List<AppEntry> systemApps = null;
    private LinearLayout systemList;
    private String systemQuery = "";
    private String systemFilter = "all"; // all|system|user|disabled
    private LinearLayout systemFilterRow;

    private void buildSystemTab() {
        content.removeAllViews();
        content.addView(sectionTitle(s("system_title")));
        TextView hint = text(s("system_hint"), 12, MUTED, false);
        hint.setPadding(dp(4), 0, dp(4), dp(10));
        content.addView(hint);
        EditText search = new EditText(this);
        search.setHint(s("system_search"));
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
        slp.bottomMargin = dp(10);
        search.setLayoutParams(slp);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(
                    CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(
                    CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                systemQuery = s.toString().trim().toLowerCase();
                renderSystemList();
            }
        });
        content.addView(search);
        systemFilterRow = new LinearLayout(this);
        systemFilterRow.setOrientation(LinearLayout.HORIZONTAL);
        systemFilterRow.setPadding(0, 0, 0, dp(12));
        content.addView(systemFilterRow);
        paintSystemFilters();
        systemList = new LinearLayout(this);
        systemList.setOrientation(LinearLayout.VERTICAL);
        content.addView(systemList);
        if (systemApps == null) {
            systemList.addView(text(s("loading_apps"), 13, MUTED, false));
            loadSystemAppsAsync();
        } else {
            renderSystemList();
        }
    }

    private void paintSystemFilters() {
        if (systemFilterRow == null) return;
        systemFilterRow.removeAllViews();
        String[][] filters = {
            {"all", s("filter_all")},
            {"system", s("filter_system")},
            {"user", s("filter_user")},
            {"disabled", s("filter_disabled")},
        };
        for (final String[] f : filters) {
            boolean selected = f[0].equals(systemFilter);
            TextView chip = text(f[1], 12,
                    selected ? ACCENT : MUTED, selected);
            chip.setPadding(dp(13), dp(7), dp(13), dp(7));
            GradientDrawable g = new GradientDrawable();
            g.setColor(selected ? Color.rgb(52, 40, 17)
                                : Color.rgb(30, 37, 50));
            g.setCornerRadius(dp(16));
            g.setStroke(dp(1), selected ? ACCENT : CARD_EDGE);
            chip.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(7);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    systemFilter = f[0];
                    paintSystemFilters();
                    renderSystemList();
                }
            });
            systemFilterRow.addView(chip);
        }
    }

    private String defaultLauncherPkg() {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = getPackageManager()
                    .resolveActivity(home, 0);
            return ri != null ? ri.activityInfo.packageName : "";
        } catch (Exception e) {
            return "";
        }
    }

    private String defaultImePkg() {
        try {
            String ime = Settings.Secure.getString(
                    getContentResolver(),
                    Settings.Secure.DEFAULT_INPUT_METHOD);
            return ime == null ? "" : ime.split("/")[0];
        } catch (Exception e) {
            return "";
        }
    }

    private void loadSystemAppsAsync() {
        bg.execute(new Runnable() {
            @Override public void run() {
                final List<AppEntry> loaded = loadAllAppsForManager();
                ui.post(new Runnable() {
                    @Override public void run() {
                        systemApps = loaded;
                        if (currentTab == 2) renderSystemList();
                    }
                });
            }
        });
    }

    private List<AppEntry> loadAllAppsForManager() {
        PackageManager pm = getPackageManager();
        String launcher = defaultLauncherPkg();
        String ime = defaultImePkg();
        List<AppEntry> out = new ArrayList<>();
        List<ApplicationInfo> infos;
        try {
            infos = pm.getInstalledApplications(
                    PackageManager.MATCH_DISABLED_COMPONENTS);
        } catch (Exception e) {
            infos = pm.getInstalledApplications(0);
        }
        for (ApplicationInfo ai : infos) {
            AppEntry e = new AppEntry();
            e.pkg = ai.packageName;
            try {
                e.label = pm.getApplicationLabel(ai).toString();
            } catch (Exception ex) {
                e.label = e.pkg;
            }
            try { e.icon = pm.getApplicationIcon(ai); }
            catch (Exception ignored) {}
            e.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    || (ai.flags
                        & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
            e.enabled = ai.enabled;
            e.protectedApp = SystemApps.isProtected(
                    e.pkg, launcher, ime);
            e.sourceDir = ai.sourceDir == null ? "" : ai.sourceDir;
            e.splitApk = ai.splitSourceDirs != null
                    && ai.splitSourceDirs.length > 0;
            try {
                if (!e.sourceDir.isEmpty()) {
                    e.sizeBytes = new java.io.File(e.sourceDir).length();
                }
            } catch (Exception ignored) {}
            out.add(e);
        }
        Collections.sort(out, new Comparator<AppEntry>() {
            @Override public int compare(AppEntry a, AppEntry b) {
                if (a.system != b.system) return a.system ? -1 : 1;
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        return out;
    }

    private Button smallActionButton(String label, int color) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        b.setTextColor(color);
        b.setAllCaps(false);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.rgb(30, 37, 50));
        g.setCornerRadius(dp(12));
        g.setStroke(dp(1), CARD_EDGE);
        b.setBackground(g);
        b.setPadding(dp(10), dp(7), dp(10), dp(7));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(7);
        lp.topMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    private void renderSystemList() {
        if (systemList == null || systemApps == null) return;
        systemList.removeAllViews();
        int shown = 0;
        for (final AppEntry e : systemApps) {
            if ("system".equals(systemFilter) && !e.system) continue;
            if ("user".equals(systemFilter) && e.system) continue;
            if ("disabled".equals(systemFilter) && e.enabled) continue;
            if (!systemQuery.isEmpty()
                    && !e.label.toLowerCase().contains(systemQuery)
                    && !e.pkg.toLowerCase().contains(systemQuery)) {
                continue;
            }
            shown++;
            if (shown > 250) break; // keep the list light on 4GB
            LinearLayout row = card();
            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            ImageView icon = new ImageView(this);
            if (e.icon != null) icon.setImageDrawable(e.icon);
            top.addView(icon, new LinearLayout.LayoutParams(
                    dp(40), dp(40)));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(12), 0, dp(8), 0);
            texts.addView(text(e.label, 15, TEXT, true));
            texts.addView(text(e.pkg, 11, MUTED, false));
            String meta = (e.system ? s("app_system") : s("app_user"))
                    + "  ·  " + (e.enabled ? s("app_enabled")
                                            : s("app_disabled"))
                    + (e.sizeBytes > 0
                        ? "  ·  " + s("app_size",
                                DeviceInfo.formatGb(e.sizeBytes))
                        : "")
                    + (e.protectedApp
                        ? "  ·  🛡 " + s("app_protected") : "");
            texts.addView(text(meta, 11,
                    e.protectedApp ? GOLD : MUTED, e.protectedApp));
            top.addView(texts, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(top);
            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            Button export = smallActionButton(s("app_export"), ACCENT);
            export.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    exportApk(e);
                }
            });
            actions.addView(export);
            if (!e.protectedApp) {
                Button toggle = smallActionButton(
                        e.enabled ? s("app_disable") : s("app_enable"),
                        GOLD);
                toggle.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (e.enabled) confirmDisable(e);
                        else runSystemAction(e, "enable");
                    }
                });
                actions.addView(toggle);
                Button uninstall = smallActionButton(
                        s("app_uninstall"), RED);
                uninstall.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        confirmUninstall(e);
                    }
                });
                actions.addView(uninstall);
            }
            row.addView(actions);
            systemList.addView(row);
        }
        if (shown == 0) {
            systemList.addView(text(s("no_apps"), 13, MUTED, false));
        }
    }

    private void exportApk(final AppEntry e) {
        if (!SBoostConfig.isValidPackage(e.pkg)
                || e.sourceDir.isEmpty()
                || e.sourceDir.contains("'")) {
            Toast.makeText(this, s("export_failed"),
                    Toast.LENGTH_LONG).show();
            return;
        }
        final String fileName =
                SystemApps.exportFileName(e.label, e.pkg);
        final String dest = "/sdcard/Download/SBoost/" + fileName;
        bg.execute(new Runnable() {
            @Override public void run() {
                RootShell.Result r = RootShell.run(
                        "mkdir -p /sdcard/Download/SBoost && cp '"
                        + e.sourceDir + "' '" + dest + "' && chmod 644 '"
                        + dest + "' && echo EXPORTED", 30000);
                final boolean ok = r.ok()
                        && r.output.contains("EXPORTED");
                ui.post(new Runnable() {
                    @Override public void run() {
                        String msg = ok
                                ? s("export_done", dest)
                                : s("export_failed");
                        if (ok && e.splitApk) {
                            msg += "\n" + s("export_split_note");
                        }
                        Toast.makeText(MainActivity.this, msg,
                                Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    private void confirmDisable(final AppEntry e) {
        new AlertDialog.Builder(this)
                .setTitle(s("app_disable"))
                .setMessage(s("disable_confirm", e.label))
                .setNegativeButton(s("close"), null)
                .setPositiveButton(s("app_disable"),
                        new android.content.DialogInterface
                                .OnClickListener() {
                            @Override public void onClick(
                                    android.content.DialogInterface d,
                                    int w) {
                                runSystemAction(e, "disable");
                            }
                        })
                .show();
    }

    private void confirmUninstall(final AppEntry e) {
        new AlertDialog.Builder(this)
                .setTitle(s("app_uninstall"))
                .setMessage(s("uninstall_confirm", e.label))
                .setNegativeButton(s("close"), null)
                .setPositiveButton(s("app_uninstall"),
                        new android.content.DialogInterface
                                .OnClickListener() {
                            @Override public void onClick(
                                    android.content.DialogInterface d,
                                    int w) {
                                runSystemAction(e, "uninstall");
                            }
                        })
                .show();
    }

    private void runSystemAction(final AppEntry e,
                                 final String action) {
        // re-check protection at action time, never trust the row
        if (!SBoostConfig.isValidPackage(e.pkg)
                || SystemApps.isProtected(e.pkg,
                        defaultLauncherPkg(), defaultImePkg())) {
            Toast.makeText(this, s("action_failed", e.label),
                    Toast.LENGTH_LONG).show();
            return;
        }
        final String cmd;
        if ("disable".equals(action)) {
            cmd = "pm disable-user --user 0 " + e.pkg;
        } else if ("enable".equals(action)) {
            cmd = "pm enable " + e.pkg;
        } else {
            cmd = "pm uninstall --user 0 " + e.pkg;
        }
        bg.execute(new Runnable() {
            @Override public void run() {
                RootShell.Result r = RootShell.run(cmd, 30000);
                final boolean ok = r.ok()
                        && (r.output.contains("Success")
                            || r.output.contains("new state"));
                RootShell.run("echo \"$(date '+%Y-%m-%d %H:%M:%S') "
                        + "system_apps: " + action + " " + e.pkg
                        + " ok=" + ok + "\" >> "
                        + SBoostConfig.LOG_PATH + " 2>/dev/null", 4000);
                ui.post(new Runnable() {
                    @Override public void run() {
                        Toast.makeText(MainActivity.this,
                                ok ? s("action_done", e.label)
                                   : s("action_failed", e.label),
                                Toast.LENGTH_LONG).show();
                        systemApps = null;
                        if (currentTab == 2) showTab(2);
                    }
                });
            }
        });
    }

    // ------------------------------------------------------------ settings
    // ------------------------------------------------- Custom ROM tab

    // flasher state (ROM tab)
    private static final int REQ_PICK_IMG = 71;
    private static final int REQ_PICK_ZIP = 72;
    private Flasher.Device flashDevice;
    private String flashPartition = "recovery";
    private File flashFile;          // staged img (app-readable)
    private String flashFileName = "";
    private LinearLayout flashPartRow;
    private LinearLayout flashSlotRow;
    private int flashSlotMode = Flasher.SLOT_CURRENT;
    private EditText flashSearch;
    private LinearLayout flashResults;
    private TextView flashStatus;
    private TextView flashLog;
    private ProgressBar flashBar;
    private volatile boolean flashBusy = false;
    private String flashFilter = "";

    private void buildRomTab() {
        final boolean warm = RomCatalog.isTargetDevice();
        content.addView(sectionTitle(s("rom_section")));
        LinearLayout head = card();
        head.addView(text(s("rom_for_device"), 16, TEXT, true));
        head.addView(text(s("rom_your_device",
                RomCatalog.deviceCodename()), 13, MUTED, false));
        if (!warm) {
            TextView w = text(s("rom_wrong_device"), 13, RED, true);
            w.setPadding(0, dp(8), 0, 0);
            head.addView(w);
        }
        TextView noAuto = text(s("rom_no_auto_flash"), 12, MUTED, false);
        noAuto.setPadding(0, dp(8), 0, 0);
        head.addView(noAuto);
        content.addView(head);

        content.addView(buildFlasherCard(warm));

        // reboot card (guide + reboot is the safe boundary; no auto-flash)
        LinearLayout reboot = card();
        Button rec = actionButton(s("rom_reboot_recovery"));
        Button fb = actionButton(s("rom_reboot_fastboot"));
        rec.setEnabled(warm); fb.setEnabled(warm);
        if (!warm) { rec.setAlpha(0.4f); fb.setAlpha(0.4f); }
        rec.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                confirmReboot("recovery", s("rom_reboot_recovery"));
            }
        });
        fb.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                confirmReboot("bootloader", s("rom_reboot_fastboot"));
            }
        });
        reboot.addView(rec);
        reboot.addView(fb);
        content.addView(reboot);

    }

    // ------------------------------------------------ Flasher (ROM tab)
    private LinearLayout buildFlasherCard(final boolean warm) {
        LinearLayout c = card();
        c.addView(text(s("rom_flash_section"), 16, TEXT, true));
        TextView desc = text(s("rom_flash_desc"), 12, MUTED, false);
        desc.setPadding(0, dp(6), 0, dp(4));
        c.addView(desc);
        flashPartRow = new LinearLayout(this);
        flashPartRow.setOrientation(LinearLayout.VERTICAL);
        c.addView(flashPartRow);
        flashSlotRow = new LinearLayout(this);
        flashSlotRow.setOrientation(LinearLayout.VERTICAL);
        c.addView(flashSlotRow);
        flashSearch = new EditText(this);
        flashSearch.setHint(s("rom_flash_other_hint"));
        flashSearch.setTextColor(TEXT);
        flashSearch.setHintTextColor(MUTED);
        flashSearch.setSingleLine(true);
        flashSearch.setVisibility(View.GONE);
        flashSearch.addTextChangedListener(
                new android.text.TextWatcher() {
            @Override public void beforeTextChanged(
                    CharSequence c, int a, int b, int n) {}
            @Override public void onTextChanged(
                    CharSequence c, int a, int b, int n) {}
            @Override public void afterTextChanged(
                    android.text.Editable e) {
                flashFilter = e.toString().trim()
                        .toLowerCase(java.util.Locale.ROOT);
                renderAdvancedResults();
            }
        });
        c.addView(flashSearch);
        flashResults = new LinearLayout(this);
        flashResults.setOrientation(LinearLayout.VERTICAL);
        c.addView(flashResults);
        flashStatus = text("", 13, GOLD, false);
        flashStatus.setPadding(0, dp(8), 0, 0);
        c.addView(flashStatus);
        flashBar = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        flashBar.setMax(100);
        flashBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(14));
        blp.topMargin = dp(8);
        flashBar.setLayoutParams(blp);
        c.addView(flashBar);
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        Button pickImg = actionButton(s("rom_flash_pick_img"));
        Button pickZip = actionButton(s("rom_flash_pick_zip"));
        pickImg.setEnabled(warm); pickZip.setEnabled(warm);
        if (!warm) { pickImg.setAlpha(0.4f); pickZip.setAlpha(0.4f); }
        pickImg.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickFile(REQ_PICK_IMG); }
        });
        pickZip.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickFile(REQ_PICK_ZIP); }
        });
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        half.rightMargin = dp(8);
        row1.addView(pickImg, half);
        row1.addView(pickZip, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        c.addView(row1);
        Button restore = actionButton(s("rom_flash_restore"));
        restore.setEnabled(warm);
        if (!warm) restore.setAlpha(0.4f);
        restore.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showRestoreList(); }
        });
        c.addView(restore);
        flashLog = text("", 12, MUTED, false);
        flashLog.setPadding(0, dp(8), 0, 0);
        c.addView(flashLog);
        refreshFlashPartitions();
        return c;
    }

    private void refreshFlashPartitions() {
        new Thread(new Runnable() {
            @Override public void run() {
                final Flasher.Device dev = Flasher.detectBlocking();
                ui.post(new Runnable() {
                    @Override public void run() {
                        flashDevice = dev;
                        if (flashDevice.find(flashPartition) == null
                                && !flashDevice.partitions.isEmpty()) {
                            flashPartition =
                                    flashDevice.partitions.get(0).name;
                        }
                        renderFlashPartitions();
                    }
                });
            }
        }, "sboost-flash-detect").start();
    }

    /** Common chips only; advanced partitions via type-to-search. */
    private void renderFlashPartitions() {
        if (flashPartRow == null || currentTab != 4) return;
        flashPartRow.removeAllViews();
        final Flasher.Device dev = flashDevice;
        if (dev == null || dev.partitions.isEmpty()) {
            flashPartRow.addView(text(s("rom_flash_no_partitions"),
                    13, RED, false));
            if (flashSearch != null) {
                flashSearch.setVisibility(View.GONE);
            }
            if (flashResults != null) flashResults.removeAllViews();
            return;
        }
        if (!dev.slot.isEmpty()) {
            flashPartRow.addView(text(s("rom_flash_slot", dev.slot),
                    12, MUTED, false));
        }
        flashPartRow.addView(text(s("rom_flash_common"),
                13, GOLD, true));
        addPartitionChips(flashPartRow,
                Flasher.commonPartitions(dev), 3, false);
        if (flashSearch != null) {
            flashSearch.setVisibility(
                    Flasher.advancedPartitions(dev).isEmpty()
                            ? View.GONE : View.VISIBLE);
        }
        renderAdvancedResults();
        renderSlotSelector();
        updateFlashStatus();
    }

    /** Slot chips: Current / A / B / Both A+B (v0.3.7). */
    private void renderSlotSelector() {
        if (flashSlotRow == null || currentTab != 4) return;
        flashSlotRow.removeAllViews();
        final Flasher.Device dev = flashDevice;
        if (dev == null || dev.partitions.isEmpty()) return;
        boolean slotted = dev.isSlotted(flashPartition);
        TextView label = text(s("rom_flash_slot_label"), 13, GOLD, true);
        label.setPadding(0, dp(10), 0, 0);
        flashSlotRow.addView(label);
        if (!slotted) {
            TextView note = text(s("rom_flash_slot_single"),
                    12, MUTED, false);
            note.setPadding(0, dp(4), 0, 0);
            flashSlotRow.addView(note);
            return;
        }
        String cur = dev.slot.isEmpty() ? "?" : dev.slot;
        String[] labels = {
                s("rom_flash_slot_current", cur),
                s("rom_flash_slot_a"),
                s("rom_flash_slot_b"),
                s("rom_flash_slot_both")};
        int[] modes = {Flasher.SLOT_CURRENT, Flasher.SLOT_A,
                Flasher.SLOT_B, Flasher.SLOT_BOTH};
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < labels.length; i++) {
            final int mode = modes[i];
            boolean sel = flashSlotMode == mode;
            Button chip = actionButton(labels[i] + (sel ? " \u2713" : ""));
            chip.setAlpha(sel ? 1f : 0.55f);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    flashSlotMode = mode;
                    renderSlotSelector();
                    updateFlashStatus();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(6);
            lp.topMargin = dp(6);
            row.addView(chip, lp);
        }
        flashSlotRow.addView(row);
    }

    /** At most 6 advanced matches; empty search shows nothing. */
    private void renderAdvancedResults() {
        if (flashResults == null || currentTab != 4) return;
        flashResults.removeAllViews();
        final Flasher.Device dev = flashDevice;
        if (dev == null || flashFilter.isEmpty()) return;
        List<Flasher.Partition> shown = new java.util.ArrayList<>();
        for (Flasher.Partition part : Flasher.advancedPartitions(dev)) {
            if (part.name.toLowerCase(java.util.Locale.ROOT)
                    .contains(flashFilter)) {
                shown.add(part);
                if (shown.size() >= 6) break;
            }
        }
        if (shown.isEmpty()) return;
        TextView warn = text(s("rom_flash_advanced_warn"),
                12, RED, true);
        warn.setPadding(0, dp(8), 0, dp(2));
        flashResults.addView(warn);
        addPartitionChips(flashResults, shown, 2, true);
    }

    private void addPartitionChips(LinearLayout target,
            List<Flasher.Partition> parts,
            int perRow, boolean danger) {
        LinearLayout chips = null;
        int i = 0;
        for (final Flasher.Partition part : parts) {
            if (i % perRow == 0) {
                chips = new LinearLayout(MainActivity.this);
                chips.setOrientation(LinearLayout.HORIZONTAL);
                target.addView(chips);
            }
            boolean sel = part.name.equals(flashPartition);
            Button chip = actionButton(part.name
                    + (sel ? " \u2713" : ""));
            if (danger) chip.setTextColor(RED);
            chip.setAlpha(sel ? 1f : 0.55f);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    flashPartition = part.name;
                    renderFlashPartitions();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(6);
            lp.topMargin = dp(6);
            chips.addView(chip, lp);
            i++;
        }
    }

    private void updateFlashStatus() {
        if (flashStatus == null) return;
        StringBuilder sb = new StringBuilder();
        java.util.List<Flasher.Partition> targets = flashDevice == null
                ? null : Flasher.resolveTargets(flashDevice,
                        flashPartition, flashSlotMode);
        sb.append(s("rom_flash_partition", targets == null
                || targets.isEmpty() ? flashPartition
                : Flasher.targetNames(targets)));
        if (flashFile != null) {
            sb.append("\n").append(s("rom_flash_selected", flashFileName,
                    Updater.formatBytes(flashFile.length())));
        }
        flashStatus.setText(sb.toString());
    }

    private void flashLogLine(final String line) {
        ui.post(new Runnable() {
            @Override public void run() {
                if (flashLog != null) {
                    flashLog.append(line + "\n");
                }
            }
        });
    }

    private void pickFile(int req) {
        if (flashBusy) return;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, req);
        } catch (Exception e) {
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private String pickedName(Uri uri) {
        try {
            Cursor cur = getContentResolver().query(uri, null, null,
                    null, null);
            if (cur != null) {
                int idx = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (cur.moveToFirst() && idx >= 0) {
                    String n = cur.getString(idx);
                    cur.close();
                    return n == null ? "file.img" : n;
                }
                cur.close();
            }
        } catch (Exception ignored) {}
        return "file.img";
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        final Uri uri = data.getData();
        if (req == REQ_PICK_IMG) stagePickedImg(uri);
        else if (req == REQ_PICK_ZIP) verifyPickedZip(uri);
    }

    private void stagePickedImg(final Uri uri) {
        final String name = pickedName(uri);
        flashLogLine(s("rom_flash_copying") + " " + name);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    File dst = new File(getFilesDir(), "flash_staging.img");
                    InputStream in = getContentResolver()
                            .openInputStream(uri);
                    if (in == null) throw new Exception("no stream");
                    FileOutputStream out = new FileOutputStream(dst);
                    byte[] buf = new byte[1024 * 1024];
                    int r;
                    long total = 0;
                    while ((r = in.read(buf)) > 0) {
                        total += r;
                        if (total > Flasher.MAX_IMG_BYTES) {
                            out.close(); in.close(); dst.delete();
                            flashLogLine(s("rom_flash_file_too_large"));
                            return;
                        }
                        out.write(buf, 0, r);
                    }
                    out.close(); in.close();
                    flashFile = dst;
                    flashFileName = name;
                    ui.post(new Runnable() {
                        @Override public void run() {
                            updateFlashStatus();
                            confirmFlash();
                        }
                    });
                } catch (final Exception e) {
                    flashLogLine(s("rom_flash_copy_failed",
                            String.valueOf(e.getMessage())));
                }
            }
        }, "sboost-flash-stage").start();
    }

    private void verifyPickedZip(final Uri uri) {
        flashLogLine(s("rom_zip_checking"));
        new Thread(new Runnable() {
            @Override public void run() {
                Flasher.ZipVerdict v;
                try {
                    InputStream in = getContentResolver()
                            .openInputStream(uri);
                    v = Flasher.verifyRomZip(in);
                } catch (Exception e) {
                    v = new Flasher.ZipVerdict();
                    v.kind = "notzip";
                }
                final Flasher.ZipVerdict verdict = v;
                ui.post(new Runnable() {
                    @Override public void run() {
                        String msg;
                        int color = GOLD;
                        if ("warm".equals(verdict.kind)) {
                            msg = s("rom_zip_warm");
                            color = GREEN;
                        } else if ("other".equals(verdict.kind)) {
                            msg = s("rom_zip_other",
                                    verdict.devices.isEmpty()
                                            ? "?" : verdict.devices);
                            color = RED;
                        } else if ("notzip".equals(verdict.kind)) {
                            msg = s("rom_zip_notzip");
                            color = RED;
                        } else {
                            msg = s("rom_zip_unknown");
                            color = RED;
                        }
                        if (flashStatus != null) {
                            flashStatus.setTextColor(color);
                            flashStatus.setText(msg);
                        }
                        flashLogLine(msg);
                        if ("warm".equals(verdict.kind)) {
                            new AlertDialog.Builder(MainActivity.this)
                                    .setTitle(s("rom_flash_pick_zip"))
                                    .setMessage(msg)
                                    .setNegativeButton(s("rom_cancel"), null)
                                    .setPositiveButton(
                                            s("rom_reboot_recovery"),
                                            new android.content
                                                    .DialogInterface
                                                    .OnClickListener() {
                                        @Override public void onClick(
                                                android.content
                                                        .DialogInterface d,
                                                int w) {
                                            confirmReboot("recovery",
                                                    s("rom_reboot_recovery"));
                                        }
                                    })
                                    .show();
                        }
                    }
                });
            }
        }, "sboost-zip-verify").start();
    }

    private int batteryPercent() {
        try {
            IntentFilter f = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            Intent b = registerReceiver(null, f);
            if (b == null) return -1;
            int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            if (level < 0 || scale <= 0) return -1;
            return level * 100 / scale;
        } catch (Exception e) {
            return -1;
        }
    }

    /** Checks + confirmation, then backup -> flash -> verify. */
    private void confirmFlash() {
        if (flashBusy) return;
        if (!RomCatalog.isTargetDevice()) {
            flashLogLine(s("rom_flash_wrong_device_block"));
            return;
        }
        if (flashFile == null || !flashFile.exists()) return;
        final java.util.List<Flasher.Partition> targets =
                flashDevice == null ? null : Flasher.resolveTargets(
                        flashDevice, flashPartition, flashSlotMode);
        if (targets == null || targets.isEmpty()) {
            flashLogLine(s("rom_flash_slot_missing", flashPartition));
            if (flashStatus != null) {
                flashStatus.setTextColor(RED);
                flashStatus.setText(s("rom_flash_slot_missing",
                        flashPartition));
            }
            return;
        }
        final Flasher.Partition part = targets.get(0);
        String magic = Flasher.imgMagic(flashFile);
        if ("bad".equals(magic)) {
            flashLogLine(s("rom_flash_bad_file"));
            if (flashStatus != null) {
                flashStatus.setTextColor(RED);
                flashStatus.setText(s("rom_flash_bad_file"));
            }
            return;
        }
        Flasher.Partition tooSmall = null;
        for (Flasher.Partition tp : targets) {
            if (tp.sizeBytes > 0 && flashFile.length() > tp.sizeBytes) {
                tooSmall = tp;
                break;
            }
        }
        if (tooSmall != null) {
            String msg = s("rom_flash_too_big",
                    Updater.formatBytes(flashFile.length()),
                    tooSmall.display(),
                    Updater.formatBytes(tooSmall.sizeBytes));
            flashLogLine(msg);
            if (flashStatus != null) {
                flashStatus.setTextColor(RED);
                flashStatus.setText(msg);
            }
            return;
        }
        // Async: device verification vs current partition header +
        // backup-space check, then confirmation dialog.
        final File img = flashFile;
        new Thread(new Runnable() {
            @Override public void run() {
                byte[] head = Flasher.readHead(img, 1024 * 1024);
                byte[] current = Flasher.readPartitionHeadBlocking(
                        part, 8192);
                final Flasher.ImgVerdict verdict = Flasher.classifyImg(
                        head, current, part.name, img.length(),
                        part.sizeBytes);
                final long free = Flasher.freeBackupSpaceBlocking();
                ui.post(new Runnable() {
                    @Override public void run() {
                        showFlashConfirm(targets, verdict, free);
                    }
                });
            }
        }, "sboost-flash-verify").start();
    }

    private void showFlashConfirm(
            final java.util.List<Flasher.Partition> targets,
            final Flasher.ImgVerdict verdict, long freeBytes) {
        final Flasher.Partition part = targets.get(0);
        final String targetNames = Flasher.targetNames(targets);
        long totalBackup = 0;
        for (Flasher.Partition tp : targets) {
            if (tp.sizeBytes > 0) totalBackup += tp.sizeBytes;
        }
        if ("mismatch".equals(verdict.kind)) {
            String msg = s("rom_flash_verify_blocked", verdict.detail);
            flashLogLine(msg);
            if (flashStatus != null) {
                flashStatus.setTextColor(RED);
                flashStatus.setText(msg);
            }
            new AlertDialog.Builder(this)
                    .setTitle(s("rom_flash_confirm_title"))
                    .setMessage(msg)
                    .setPositiveButton(s("rom_cancel"), null)
                    .show();
            return;
        }
        if (totalBackup > 0 && freeBytes >= 0
                && freeBytes < totalBackup) {
            String msg = s("rom_flash_no_backup_space", targetNames,
                    Updater.formatBytes(totalBackup),
                    Updater.formatBytes(freeBytes));
            flashLogLine(msg);
            if (flashStatus != null) {
                flashStatus.setTextColor(RED);
                flashStatus.setText(msg);
            }
            new AlertDialog.Builder(this)
                    .setTitle(s("rom_flash_confirm_title"))
                    .setMessage(msg)
                    .setPositiveButton(s("rom_cancel"), null)
                    .show();
            return;
        }
        StringBuilder body = new StringBuilder(s(
                "rom_flash_confirm_body", flashFileName,
                Updater.formatBytes(flashFile.length()),
                targetNames, targetNames));
        // Slot warning: inactive slot / both slots (v0.3.7).
        String curSlot = flashDevice == null ? "" : flashDevice.slot;
        boolean touchesInactive = false;
        for (Flasher.Partition tp : targets) {
            if (!tp.slot.isEmpty() && !tp.slot.equals(curSlot)) {
                touchesInactive = true;
            }
        }
        if (targets.size() > 1) {
            body.append("\n\n").append(s("rom_flash_slot_both_warn",
                    curSlot.isEmpty() ? "?" : curSlot));
        } else if (touchesInactive) {
            body.append("\n\n").append(s("rom_flash_slot_inactive_warn",
                    targetNames, curSlot.isEmpty() ? "?" : curSlot));
        }
        body.append("\n\n").append(s("verified".equals(verdict.kind)
                ? "rom_flash_verify_ok" : "rom_flash_verify_cannot"));
        String magic = Flasher.imgMagic(flashFile);
        String expected = Flasher.expectedMagic(part.name);
        if (!"unknown".equals(expected) && !expected.equals(magic)) {
            body.append(s("rom_flash_magic_warn", part.name, magic));
        }
        int batt = batteryPercent();
        if (batt >= 0 && batt < 40) {
            body.append(s("rom_flash_battery_warn",
                    String.valueOf(batt)));
        }
        final boolean danger = Flasher.isDangerousPartition(part.name);
        final boolean cannotVerify = !"verified".equals(verdict.kind);
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(danger
                        ? s("rom_flash_danger_title", targetNames)
                        : s("rom_flash_confirm_title"))
                .setNegativeButton(s("rom_cancel"), null)
                .setPositiveButton(s("rom_flash_button"),
                        new android.content.DialogInterface
                                .OnClickListener() {
                    @Override public void onClick(
                            android.content.DialogInterface d, int w) {
                        if (cannotVerify) {
                            new AlertDialog.Builder(MainActivity.this)
                                    .setTitle(s(
                                        "rom_flash_verify_extra_title"))
                                    .setMessage(s(
                                        "rom_flash_verify_extra_body"))
                                    .setNegativeButton(s("rom_cancel"),
                                            null)
                                    .setPositiveButton(
                                            s("rom_flash_own_risk_button"),
                                            new android.content
                                                    .DialogInterface
                                                    .OnClickListener() {
                                        @Override public void onClick(
                                                android.content
                                                        .DialogInterface d2,
                                                int w2) {
                                            runFlash(targets);
                                        }
                                    })
                                    .show();
                        } else {
                            runFlash(targets);
                        }
                    }
                });
        if (danger) {
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(20), dp(8), dp(20), 0);
            TextView tv = text(body.toString() + "\n\n"
                    + s("rom_flash_danger_body", targetNames),
                    14, TEXT, false);
            box.addView(tv);
            final EditText input = new EditText(this);
            input.setHint(s("rom_flash_type_name_hint", part.name));
            input.setSingleLine(true);
            box.addView(input);
            b.setView(box);
            final AlertDialog dlg = b.create();
            dlg.show();
            // Flash button stays disabled until name typed exactly.
            final Button ok = dlg.getButton(
                    android.app.AlertDialog.BUTTON_POSITIVE);
            if (ok != null) {
                ok.setEnabled(false);
                input.addTextChangedListener(
                        new android.text.TextWatcher() {
                    @Override public void beforeTextChanged(
                            CharSequence c, int a, int n, int cnt) {}
                    @Override public void onTextChanged(
                            CharSequence c, int a, int n, int cnt) {}
                    @Override public void afterTextChanged(
                            android.text.Editable e) {
                        ok.setEnabled(part.name.equals(
                                e.toString().trim()));
                    }
                });
            }
        } else {
            b.setMessage(body.toString());
            b.show();
        }
    }

    private Flasher.Progress flashProgress() {
        return flashProgress("");
    }

    private Flasher.Progress flashProgress(final String targetLabel) {
        return new Flasher.Progress() {
            @Override public void onProgress(final String phase,
                    final long done, final long total) {
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (flashBar == null) return;
                        flashBar.setVisibility(View.VISIBLE);
                        int pct = total > 0
                                ? (int) (done * 100 / total) : 0;
                        flashBar.setProgress(pct);
                        String phaseLabel = s("backup".equals(phase)
                                ? "rom_flash_phase_backup"
                                : "verify".equals(phase)
                                        ? "rom_flash_phase_verify"
                                        : "rom_flash_phase_flash");
                        if (flashStatus != null) {
                            flashStatus.setTextColor(GOLD);
                            flashStatus.setText((targetLabel.isEmpty()
                                    ? "" : targetLabel + " · ")
                                    + s("rom_flash_progress",
                                    phaseLabel, String.valueOf(pct),
                                    Updater.formatBytes(done),
                                    Updater.formatBytes(total)));
                        }
                    }
                });
            }
            @Override public void onLog(String line) {
                flashLogLine(line);
            }
        };
    }

    private void runFlash(
            final java.util.List<Flasher.Partition> targets) {
        if (flashBusy || flashFile == null || targets.isEmpty()) return;
        flashBusy = true;
        final File img = flashFile;
        final String name = flashFileName;
        new Thread(new Runnable() {
            @Override public void run() {
                // 1) Backup EVERY target first; any failure aborts
                // before anything is written.
                for (Flasher.Partition tp : targets) {
                    flashLogLine(s("rom_flash_backup_first",
                            tp.display()));
                    String backup = Flasher.backupBlocking(tp,
                            flashProgress(tp.display()));
                    if (backup == null) {
                        String msg = s("rom_flash_backup_failed")
                                + " (" + tp.display() + ")";
                        flashLogLine(msg);
                        finishFlash(false, msg);
                        return;
                    }
                    flashLogLine(s("rom_flash_backup_done", backup));
                }
                // 2) Flash + verify each target; stop on first failure
                // and report exactly which slots succeeded/failed.
                java.util.List<String> done = new java.util.ArrayList<>();
                for (Flasher.Partition tp : targets) {
                    flashLogLine(s("rom_flash_writing", tp.display()));
                    String err = Flasher.flashBlocking(img,
                            img.getAbsolutePath(), tp,
                            flashProgress(tp.display()));
                    if (err != null) {
                        String msg = s("rom_flash_failed", err)
                                + " (" + tp.display() + ")"
                                + (done.isEmpty() ? ""
                                        : " — OK: " + joinNames(done));
                        flashLogLine(msg);
                        finishFlash(false, msg);
                        return;
                    }
                    done.add(tp.display());
                    flashLogLine(s("rom_flash_verifying")
                            + " " + tp.display() + " OK");
                }
                String msg = s("rom_flash_done", joinNames(done));
                flashLogLine(msg + " (" + name + ")");
                finishFlash(true, msg);
            }
        }, "sboost-flash").start();
    }

    private String joinNames(java.util.List<String> names) {
        StringBuilder sb = new StringBuilder();
        for (String n : names) {
            if (sb.length() > 0) sb.append(" + ");
            sb.append(n);
        }
        return sb.toString();
    }

    private void finishFlash(final boolean ok, final String msg) {
        ui.post(new Runnable() {
            @Override public void run() {
                flashBusy = false;
                if (flashBar != null) {
                    flashBar.setProgress(ok ? 100 : 0);
                }
                if (flashStatus != null) {
                    flashStatus.setTextColor(ok ? GREEN : RED);
                    flashStatus.setText(msg);
                }
                Toast.makeText(MainActivity.this, msg,
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    private void showRestoreList() {
        if (flashBusy) return;
        new Thread(new Runnable() {
            @Override public void run() {
                final List<String> backups =
                        Flasher.listBackupsBlocking();
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (backups.isEmpty()) {
                            flashLogLine(s("rom_restore_none"));
                            Toast.makeText(MainActivity.this,
                                    s("rom_restore_none"),
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                        final String[] items = backups.toArray(
                                new String[0]);
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle(s("rom_restore_title"))
                                .setItems(items,
                                        new android.content
                                                .DialogInterface
                                                .OnClickListener() {
                                    @Override public void onClick(
                                            android.content
                                                    .DialogInterface d,
                                            int which) {
                                        stageRestore(items[which]);
                                    }
                                })
                                .setNegativeButton(s("rom_cancel"), null)
                                .show();
                    }
                });
            }
        }, "sboost-restore-list").start();
    }

    private void stageRestore(final String backupName) {
        final String partName =
                Flasher.partitionFromBackupName(backupName);
        if (partName == null) return;
        flashPartition = partName;
        String bSlot = Flasher.slotFromBackupName(backupName);
        flashSlotMode = "_a".equals(bSlot) ? Flasher.SLOT_A
                : "_b".equals(bSlot) ? Flasher.SLOT_B
                : Flasher.SLOT_CURRENT;
        flashLogLine(s("rom_flash_copying") + " " + backupName);
        new Thread(new Runnable() {
            @Override public void run() {
                File dst = new File(getFilesDir(), "flash_staging.img");
                RootShell.Result r = RootShell.run(
                        "cp '" + Flasher.BACKUP_DIR + "/" + backupName
                                + "' '" + dst.getAbsolutePath()
                                + "' && chmod 644 '"
                                + dst.getAbsolutePath() + "'", 300000);
                if (!r.ok() || !dst.exists()) {
                    flashLogLine(s("rom_flash_copy_failed", backupName));
                    return;
                }
                // trim trailing zero padding: backup is full partition
                // size, flashing it back whole is correct and safe.
                flashFile = dst;
                flashFileName = backupName;
                ui.post(new Runnable() {
                    @Override public void run() {
                        refreshFlashPartitions();
                        updateFlashStatus();
                        confirmFlash();
                    }
                });
            }
        }, "sboost-restore-stage").start();
    }

    private void confirmReboot(final String target, String label) {
        new AlertDialog.Builder(this)
                .setTitle(s("rom_reboot_confirm_title"))
                .setMessage(s("rom_reboot_confirm_body", label))
                .setNegativeButton(s("rom_cancel"), null)
                .setPositiveButton(label,
                        new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(
                                    android.content.DialogInterface d, int w) {
                                new Thread(new Runnable() {
                                    @Override public void run() {
                                        RootShell.Result r = RootShell.run(
                                                "reboot " + target, 15000);
                                        if (!r.ok()) {
                                            ui.post(new Runnable() {
                                                @Override public void run() {
                                                    Toast.makeText(
                                                            MainActivity.this,
                                                            s("rom_reboot_failed"),
                                                            Toast.LENGTH_LONG)
                                                            .show();
                                                }
                                            });
                                        }
                                    }
                                }, "sboost-reboot").start();
                            }
                        })
                .show();
    }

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

        content.addView(sectionTitle(s("bg_alert_toggle")));
        LinearLayout bgAlertCard = card();
        bgAlertCard.addView(guardRow(s("bg_alert_toggle"),
                s("bg_alert_toggle_desc"), config.bgAlert,
                new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        config.bgAlert = v;
                        saveConfigAsync(s("save_failed"));
                        syncBgAlertService();
                    }
                }));
        content.addView(bgAlertCard);

        content.addView(sectionTitle(s("features_section")));
        LinearLayout features = card();
        features.addView(text(s("features_body"), 13, MUTED, false));
        content.addView(features);

        content.addView(sectionTitle(s("about_author_section")));
        LinearLayout author = card();
        author.addView(text(s("about_author_body"), 13, MUTED, false));
        Button tgAuthor = actionButton(s("telegram_author"));
        tgAuthor.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                openUrl("https://t.me/Sifat770");
            }
        });
        author.addView(tgAuthor);
        Button tgChannel = actionButton(s("telegram_channel"));
        tgChannel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                openUrl("https://t.me/warmhub_a45g");
            }
        });
        author.addView(tgChannel);
        content.addView(author);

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
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.rgb(64, 49, 20), Color.rgb(40, 30, 13)});
        g.setCornerRadius(dp(16));
        g.setStroke(dp(1), Color.rgb(140, 106, 40));
        b.setBackground(g);
        b.setElevation(dp(2));
        b.setPadding(0, dp(12), 0, dp(12));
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
                        @Override public void run() {
                            pendingUpdate = info;
                            updateBellBadge();
                            showUpdateBanner(info);
                        }
                    });
                }
            }
        });
    }

    // ------------------------------------------ announcements (v0.3.8)
    // Pull-based: Sifat edits announcements.json in the GitHub repo and
    // every app picks it up on its next check (app start, then at most
    // every 30 min while open). Last good copy is cached for offline.
    private SharedPreferences annPrefs() {
        return getSharedPreferences("sboost", MODE_PRIVATE);
    }

    private Set<String> annReadIds() {
        return Announcements.parseReadIds(
                annPrefs().getString("ann_read_ids", ""));
    }

    private void loadAnnouncementsFromCache() {
        announcements = Announcements.parse(
                annPrefs().getString("ann_cache", ""));
        updateBellBadge();
    }

    private void maybeFetchAnnouncements(boolean force) {
        SharedPreferences prefs = annPrefs();
        long last = prefs.getLong("ann_last_fetch", 0);
        if (!force && !Announcements.fetchDue(last,
                System.currentTimeMillis())) return;
        prefs.edit().putLong("ann_last_fetch",
                System.currentTimeMillis()).apply();
        bg.execute(new Runnable() {
            @Override public void run() {
                for (String url : Announcements.URLS) {
                    String body = httpGetText(url);
                    if (body == null) continue;
                    List<Announcements.Item> items =
                            Announcements.parse(body);
                    if (items.isEmpty()) continue;
                    annPrefs().edit().putString("ann_cache", body).apply();
                    ui.post(new Runnable() {
                        @Override public void run() {
                            announcements = items;
                            updateBellBadge();
                            if (showingNotifications) showNotifications();
                        }
                    });
                    return;
                }
            }
        });
    }

    private static String httpGetText(String urlStr) {
        java.net.HttpURLConnection conn = null;
        try {
            conn = (java.net.HttpURLConnection)
                    new java.net.URL(urlStr).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", "SBoostAI-Android");
            if (conn.getResponseCode() != 200) return null;
            StringBuilder sb = new StringBuilder();
            java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(
                            conn.getInputStream(), "UTF-8"));
            char[] buf = new char[4096];
            int n;
            while ((n = br.read(buf)) != -1) sb.append(buf, 0, n);
            br.close();
            return sb.toString();
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private int bellUnreadCount() {
        Set<String> read = annReadIds();
        int n = Announcements.unreadCount(announcements, read);
        if (pendingUpdate != null && pendingUpdate.updateAvailable
                && !read.contains(Announcements.updateEntryId(
                        pendingUpdate.latestVersionCode))) n++;
        if (watcherAlertActive()) n++;
        return n;
    }

    /** Dynamic alert: module installed but watcher not running. */
    private boolean watcherAlertActive() {
        return watcherKnown && modulePresent && !moduleDisabled
                && !watcherRunning;
    }

    private void updateBellBadge() {
        if (bellBadge == null) return;
        int n = bellUnreadCount();
        if (n > 0) {
            bellBadge.setText(n > 9 ? "9+" : String.valueOf(n));
            bellBadge.setVisibility(View.VISIBLE);
        } else {
            bellBadge.setVisibility(View.GONE);
        }
    }

    private void showNotifications() {
        showingNotifications = true;
        paintTabs();
        content.removeAllViews();
        Set<String> readBefore = annReadIds();
        content.addView(sectionTitle(s("notif_title")));
        Button back = actionButton(s("notif_back"));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showTab(currentTab); }
        });
        content.addView(back);

        boolean any = true;
        // PERMANENT pinned guide (user order): always in the list,
        // never removed by mark-all-read, whatever the watcher state.
        {
            LinearLayout c = card();
            c.addView(notifTitleRow(s("notif_guide_title"), false));
            TextView b = text(s("notif_guide_body"), 13, MUTED, false);
            b.setPadding(0, dp(6), 0, 0);
            c.addView(b);
            c.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showTab(5); }
            });
            content.addView(c);
        }
        // PERMANENT pinned contact card (user order): always shown,
        // never removed by mark-all-read. Tap opens Telegram.
        {
            LinearLayout c = card();
            c.addView(notifTitleRow(s("notif_contact_title"), false));
            TextView b = text(s("notif_contact_body"), 13, MUTED, false);
            b.setPadding(0, dp(6), 0, 0);
            c.addView(b);
            TextView link = text(s("notif_tap_open"), 12, ACCENT, true);
            link.setPadding(0, dp(8), 0, 0);
            c.addView(link);
            c.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    openUrl("https://t.me/Sifat770");
                }
            });
            content.addView(c);
        }
        // pinned dynamic alert: watcher stopped (disappears when running)
        if (watcherAlertActive()) {
            any = true;
            LinearLayout c = card();
            c.addView(notifTitleRow(s("notif_watcher_title"), true));
            TextView b = text(s("notif_watcher_body"), 13, MUTED, false);
            b.setPadding(0, dp(6), 0, 0);
            c.addView(b);
            c.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showTab(5); }
            });
            content.addView(c);
        }
        // automatic new-version entry
        if (pendingUpdate != null && pendingUpdate.updateAvailable) {
            any = true;
            boolean isNew = !readBefore.contains(
                    Announcements.updateEntryId(
                            pendingUpdate.latestVersionCode));
            LinearLayout c = card();
            c.addView(notifTitleRow(
                    s("notif_update_title",
                            pendingUpdate.latestVersionName), isNew));
            String body = pendingUpdate.notes.isEmpty()
                    ? s("notif_update_body") : pendingUpdate.notes;
            TextView b = text(body, 13, MUTED, false);
            b.setPadding(0, dp(6), 0, 0);
            c.addView(b);
            final Updater.UpdateInfo info = pendingUpdate;
            c.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    showUpdateBanner(info);
                    showTab(0);
                }
            });
            content.addView(c);
        }
        for (final Announcements.Item it : announcements) {
            any = true;
            LinearLayout c = card();
            c.addView(notifTitleRow(it.title, !readBefore.contains(it.id)));
            if (!it.date.isEmpty()) {
                TextView d = text(it.date, 11, GOLD, true);
                d.setPadding(0, dp(4), 0, 0);
                c.addView(d);
            }
            if (!it.body.isEmpty()) {
                TextView b = text(it.body, 13, MUTED, false);
                b.setPadding(0, dp(6), 0, 0);
                c.addView(b);
            }
            if (!it.url.isEmpty()) {
                TextView link = text(s("notif_tap_open"), 12, ACCENT, true);
                link.setPadding(0, dp(8), 0, 0);
                c.addView(link);
                c.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        openUrl(it.url);
                    }
                });
            }
            content.addView(c);
        }
        if (!any) {
            LinearLayout c = card();
            c.addView(text(s("notif_empty"), 14, MUTED, false));
            content.addView(c);
        }
        // opening the screen marks everything read
        Set<String> read = annReadIds();
        for (Announcements.Item it : announcements) read.add(it.id);
        if (pendingUpdate != null && pendingUpdate.updateAvailable) {
            read.add(Announcements.updateEntryId(
                    pendingUpdate.latestVersionCode));
        }
        annPrefs().edit().putString("ann_read_ids",
                Announcements.serializeReadIds(read)).apply();
        updateBellBadge();
        maybeFetchAnnouncements(false);
    }

    private LinearLayout notifTitleRow(String title, boolean isNew) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(text(title, 15, TEXT, true),
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (isNew) {
            TextView chip = text(s("notif_new"), 10, Color.WHITE, true);
            chip.setPadding(dp(8), dp(3), dp(8), dp(3));
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(10));
            g.setColor(Color.rgb(224, 49, 49));
            chip.setBackground(g);
            row.addView(chip);
        }
        return row;
    }

    private final AtomicBoolean updateCancel = new AtomicBoolean(false);
    private volatile boolean updateBusy = false;

    private void showUpdateBanner(final Updater.UpdateInfo info) {
        updateBanner.removeAllViews();
        LinearLayout c = card();
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) c.getLayoutParams();
        lp.leftMargin = dp(14); lp.rightMargin = dp(14);
        c.addView(text(s("update_available", info.latestVersionName), 15, ACCENT, true));
        if (!info.notes.isEmpty()) c.addView(text(info.notes, 12, MUTED, false));
        final ProgressBar bar = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(0);
        bar.setVisibility(View.GONE);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(14));
        blp.topMargin = dp(10);
        bar.setLayoutParams(blp);
        c.addView(bar);
        final TextView dlStatus = text("", 13, GOLD, false);
        dlStatus.setPadding(0, dp(6), 0, 0);
        dlStatus.setVisibility(View.GONE);
        c.addView(dlStatus);
        final Button dl = actionButton(s("download_update"));
        dl.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (updateBusy) { updateCancel.set(true); return; }
                startUpdateDownload(info, dl, bar, dlStatus);
            }
        });
        c.addView(dl);
        updateBanner.addView(c);
        updateBanner.setVisibility(View.VISIBLE);
    }

    /** Real in-app download with progress + speed, then root install. */
    private void startUpdateDownload(final Updater.UpdateInfo info,
            final Button dl, final ProgressBar bar, final TextView status) {
        updateBusy = true;
        updateCancel.set(false);
        dl.setText(s("update_cancel"));
        bar.setVisibility(View.VISIBLE);
        bar.setIndeterminate(true);
        bar.setProgress(0);
        status.setVisibility(View.VISIBLE);
        status.setText(s("update_downloading_unknown", "0 KB", "0 KB/s"));
        final File dest = new File(getCacheDir(), "SBoostAI-update.apk");
        bg.execute(new Runnable() {
            @Override public void run() {
                String err = Updater.downloadBlocking(info.apkUrl, dest,
                        new Updater.ProgressListener() {
                            @Override public void onProgress(final long done,
                                    final long total, final long speed) {
                                ui.post(new Runnable() {
                                    @Override public void run() {
                                        if (total > 0) {
                                            bar.setIndeterminate(false);
                                            int pct = (int) (done * 100 / total);
                                            bar.setProgress(pct);
                                            status.setText(s("update_downloading",
                                                    String.valueOf(pct),
                                                    Updater.formatBytes(done),
                                                    Updater.formatBytes(total),
                                                    Updater.formatSpeed(speed)));
                                        } else {
                                            bar.setIndeterminate(true);
                                            status.setText(s(
                                                    "update_downloading_unknown",
                                                    Updater.formatBytes(done),
                                                    Updater.formatSpeed(speed)));
                                        }
                                    }
                                });
                            }
                        }, updateCancel);
                if (err != null) {
                    final String msg = err;
                    ui.post(new Runnable() {
                        @Override public void run() {
                            updateBusy = false;
                            bar.setVisibility(View.GONE);
                            status.setTextColor(RED);
                            status.setText("cancelled".equals(msg)
                                    ? s("update_cancelled")
                                    : s("update_failed", "notzip".equals(msg)
                                            ? "not a valid APK file" : msg));
                            dl.setText(s("update_retry"));
                        }
                    });
                    return;
                }
                ui.post(new Runnable() {
                    @Override public void run() {
                        bar.setIndeterminate(true);
                        status.setTextColor(GOLD);
                        status.setText(s("update_installing",
                                Updater.formatBytes(dest.length())));
                        dl.setEnabled(false);
                    }
                });
                // root install: pm needs a world-readable path
                RootShell.Result r = RootShell.run(
                        "cp " + dest.getAbsolutePath()
                        + " /data/local/tmp/SBoostAI-update.apk"
                        + " && chmod 644 /data/local/tmp/SBoostAI-update.apk"
                        + " && pm install -r /data/local/tmp/SBoostAI-update.apk",
                        120000);
                final boolean ok = r.output != null
                        && r.output.contains("Success");
                final String out = r.output == null ? "" : r.output.trim();
                ui.post(new Runnable() {
                    @Override public void run() {
                        updateBusy = false;
                        dl.setEnabled(true);
                        if (ok) {
                            bar.setIndeterminate(false);
                            bar.setProgress(100);
                            status.setTextColor(GREEN);
                            status.setText(s("update_installed"));
                            dl.setText(s("download_update"));
                        } else {
                            bar.setVisibility(View.GONE);
                            status.setTextColor(RED);
                            status.setText(s("update_install_failed",
                                    dest.getAbsolutePath())
                                    + (out.isEmpty() ? "" : "\n" + out));
                            dl.setText(s("update_retry"));
                        }
                    }
                });
            }
        });
    }

    private void showUpdateResult(Updater.UpdateInfo info, TextView status) {
        if (!info.checked) {
            status.setText(s("update_check_failed", Updater.CURRENT_VERSION_NAME));
            return;
        }
        if (info.updateAvailable) {
            pendingUpdate = info;
            updateBellBadge();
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

    // ------------------------------------------------- FPS & display
    private List<Integer> displayRates() {
        List<Integer> rates = new ArrayList<>();
        try {
            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            Display d = wm.getDefaultDisplay();
            for (Display.Mode m : d.getSupportedModes()) {
                int hz = Math.round(m.getRefreshRate());
                if (hz >= 24 && hz <= 360 && !rates.contains(hz)) rates.add(hz);
            }
            Collections.sort(rates);
        } catch (Exception ignored) {
        }
        return rates;
    }

    private int currentHz() {
        try {
            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            return Math.round(wm.getDefaultDisplay().getRefreshRate());
        } catch (Exception e) {
            return 0;
        }
    }

    private void refreshFps() {
        if (dynFps == null) return;
        if (dynDisplay != null) {
            dynDisplay.setText(s("display_supported",
                    DisplayModes.formatRates(displayRates()))
                    + "   ·   " + s("display_current",
                            String.valueOf(currentHz())));
        }
        if (hzChips != null) {
            hzChips.removeAllViews();
            int now = currentHz();
            for (int hz : displayRates()) {
                boolean active = hz == now;
                TextView chip = text(hz + " Hz", 13,
                        active ? ACCENT : MUTED, active);
                chip.setPadding(dp(14), dp(7), dp(14), dp(7));
                GradientDrawable g = new GradientDrawable();
                g.setCornerRadius(dp(20));
                g.setColor(active ? Color.rgb(52, 40, 17)
                                  : Color.rgb(30, 37, 50));
                g.setStroke(dp(1), active ? ACCENT : CARD_EDGE);
                chip.setBackground(g);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.rightMargin = dp(8);
                chip.setLayoutParams(lp);
                final int chipHz = hz;
                chip.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        config.fpsLockHz = chipHz;
                        config.fpsLock = true;
                        saveConfigAsync(s("save_failed"));
                        applyPeakRefreshAsync();
                        showTab(0);
                    }
                });
                hzChips.addView(chip);
            }
        }
        // Dashboard visible = SBoost foreground: measure own frames
        // with Choreographer so the gauge is always alive (v0.1.9).
        long nowMs = System.currentTimeMillis();
        long framesNow = choreoFrames;
        if (choreoLastAtMs > 0 && nowMs - choreoLastAtMs >= 700) {
            long df = framesNow - choreoLastCount;
            long dt = nowMs - choreoLastAtMs;
            choreoLastCount = framesNow;
            choreoLastAtMs = nowMs;
            int ownFps = (int) Math.round(df * 1000.0 / dt);
            if (ownFps >= 0 && ownFps <= 300) {
                if (dynFpsGauge != null) dynFpsGauge.setFps(ownFps);
                if (graphFps != null) graphFps.push(ownFps);
                dynFps.setText(s("fps_label") + "  " + ownFps);
                return;
            }
        }
        final String fg = foregroundPkg;
        bg.execute(new Runnable() {
            @Override public void run() {
                final int fps = FpsMeter.fetchBlocking(fg);
                String diagKey = FpsMeter.lastSource + "|"
                        + FpsMeter.lastForeground;
                if (!diagKey.equals(lastFpsSourceLogged)) {
                    lastFpsSourceLogged = diagKey;
                    RootShell.run("echo \"$(date '+%Y-%m-%d %H:%M:%S') "
                            + "fps: source=" + FpsMeter.lastSource
                            + " " + FpsMeter.lastDiagnostics
                            + "\" >> "
                            + SBoostConfig.LOG_PATH + " 2>/dev/null");
                }
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (dynFps == null || currentTab != 0) return;
                        if (dynFpsGauge != null) dynFpsGauge.setFps(fps);
                        if (graphFps != null && fps >= 0) graphFps.push(fps);
                        dynFps.setText(fps >= 0
                                ? s("fps_label") + "  " + fps
                                : s("fps_label") + "  —  "
                                        + s("fps_unavailable"));
                    }
                });
            }
        });
    }

    /**
     * Peak refresh-rate lock via root settings. ON: peak=min=max rate.
     * OFF: delete the settings so the ROM default (auto) returns.
     * The detected max is stored in config so the watcher can re-apply
     * if the ROM resets it.
     */
    private void applyPeakRefreshAsync() {
        final int maxHz = config.fpsLock && config.fpsLockHz > 0
                ? config.fpsLockHz
                : DisplayModes.maxRate(displayRates());
        final boolean on = config.peakRefresh || config.fpsLock;
        if (on && maxHz > 0 && !config.fpsLock
                && config.peakRefreshHz != maxHz) {
            config.peakRefreshHz = maxHz;
            saveConfigAsync(null);
        }
        bg.execute(new Runnable() {
            @Override public void run() {
                if (on && maxHz > 0) {
                    RootShell.run("settings put system peak_refresh_rate "
                            + maxHz + ".0; settings put system "
                            + "min_refresh_rate " + maxHz + ".0");
                } else if (!on) {
                    RootShell.run("settings delete system peak_refresh_rate; "
                            + "settings delete system min_refresh_rate");
                }
            }
        });
    }

    // ------------------------------------------------- RAM Boost
    private void runRamBoost() {
        final ActivityManager am = (ActivityManager)
                getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo before = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(before);
        final long availBefore = before.availMem;
        bg.execute(new Runnable() {
            @Override public void run() {
                RootShell.Result r = RootShell.run(
                        "am kill-all >/dev/null 2>&1; sync; "
                        + "echo 3 > /proc/sys/vm/drop_caches 2>/dev/null; "
                        + "echo BOOSTED", 15000);
                final boolean ok = r.ok()
                        && r.output.contains("BOOSTED");
                try { Thread.sleep(600); } catch (Exception ignored) {}
                ActivityManager.MemoryInfo after =
                        new ActivityManager.MemoryInfo();
                am.getMemoryInfo(after);
                final long freedMb = Math.max(0,
                        (after.availMem - availBefore) / (1024 * 1024));
                RootShell.run("echo \"$(date '+%Y-%m-%d %H:%M:%S') "
                        + "ram_boost: manual freed~" + freedMb
                        + "MB\" >> " + SBoostConfig.LOG_PATH
                        + " 2>/dev/null", 4000);
                ui.post(new Runnable() {
                    @Override public void run() {
                        Toast.makeText(MainActivity.this,
                                ok ? s("ram_boost_done",
                                        String.valueOf(freedMb))
                                   : s("ram_boost_failed"),
                                Toast.LENGTH_LONG).show();
                        refreshStatus(false);
                    }
                });
            }
        });
    }


    // ------------------------------------------------- CPU control (v0.2.0)
    private List<CpuControl.Policy> cpuPolicies = new ArrayList<>();
    private TextView cpuLockStatus;
    private ProgressBar cpuLiveBar;
    private int cpuLiveGen = 0;
    private volatile boolean cpuLiveInFlight = false;

    private void buildCpuCard() {
        content.addView(sectionTitle(s("cpu_section")));
        final LinearLayout c = card();
        c.addView(text(s("cpu_desc"), 12, MUTED, false));
        c.addView(guardRow(s("cpu_overclock"), s("cpu_overclock_desc"),
                config.cpuOverclock, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        config.cpuOverclock = v;
                        if (v) config.cpuControl = true;
                        saveConfigAsync(s("save_failed"));
                        applyCpuAsync(v);
                    }
                }));
        cpuLockStatus = text(s("cpu_lock_checking"), 14, MUTED, true);
        cpuLockStatus.setPadding(dp(4), dp(6), 0, dp(2));
        c.addView(cpuLockStatus);
        cpuLiveBar = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        cpuLiveBar.setMax(100);
        cpuLiveBar.setProgress(0);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(10));
        llp.leftMargin = dp(4); llp.rightMargin = dp(4);
        llp.bottomMargin = dp(6);
        cpuLiveBar.setLayoutParams(llp);
        c.addView(cpuLiveBar);
        startCpuLiveLoop(cpuLockStatus);
        c.addView(guardRow(s("cpu_control_toggle"), s("cpu_control_desc"),
                config.cpuControl, new CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(CompoundButton b, boolean v) {
                        if (suppressListeners) return;
                        config.cpuControl = v;
                        if (!v) config.cpuOverclock = false;
                        saveConfigAsync(s("save_failed"));
                        if (v) applyCpuAsync(true); else restoreCpuStockAsync();
                    }
                }));
        final LinearLayout clusters = new LinearLayout(this);
        clusters.setOrientation(LinearLayout.VERTICAL);
        clusters.addView(text(s("cpu_loading"), 12, MUTED, false));
        c.addView(clusters);
        Button restore = actionButton(s("cpu_restore_stock"));
        restore.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                config.cpuControl = false;
                config.cpuOverclock = false;
                saveConfigAsync(s("save_failed"));
                restoreCpuStockAsync();
            }
        });
        c.addView(restore);
        TextView note = text(s("cpu_thermal_note"), 12, ACCENT, false);
        note.setPadding(0, dp(8), 0, 0);
        c.addView(note);
        content.addView(c);
        bg.execute(new Runnable() {
            @Override public void run() {
                final List<CpuControl.Policy> pols = CpuControl.fetchBlocking();
                ui.post(new Runnable() {
                    @Override public void run() {
                        cpuPolicies = pols;
                        updateCpuLockIndicator(pols);
                        clusters.removeAllViews();
                        if (pols.isEmpty()) {
                            clusters.addView(text(s("cpu_unsupported"), 12, ACCENT, false));
                            return;
                        }
                        for (final CpuControl.Policy pol : pols) {
                            clusters.addView(buildCpuClusterRow(pol));
                        }
                    }
                });
            }
        });
    }

    /** Live proof of max-lock: scaling_max vs kernel cpuinfo_max,
     *  per-cluster current MHz. Called ~every second while visible. */
    private void updateCpuLockIndicator(List<CpuControl.Policy> pols) {
        if (cpuLockStatus == null) return;
        if (pols == null || pols.isEmpty()) {
            cpuLockStatus.setText(s("cpu_unsupported"));
            cpuLockStatus.setTextColor(ACCENT);
            if (cpuLiveBar != null) cpuLiveBar.setProgress(0);
            return;
        }
        boolean allLocked = true;
        long curSum = 0, maxSum = 0;
        StringBuilder sb = new StringBuilder();
        for (CpuControl.Policy pol : pols) {
            if (pol.curMax < pol.cpuinfoMax) allLocked = false;
            curSum += Math.max(0, pol.curFreq);
            maxSum += pol.cpuinfoMax;
            sb.append("\n").append(s("cpu_live_cluster",
                    pol.name.replace("policy", ""),
                    String.valueOf(pol.curFreq / 1000),
                    String.valueOf(pol.curMax / 1000),
                    String.valueOf(pol.cpuinfoMax / 1000)));
        }
        cpuLockStatus.setText((allLocked ? s("cpu_lock_active")
                : s("cpu_lock_inactive")) + sb);
        cpuLockStatus.setTextColor(allLocked ? GREEN : MUTED);
        if (cpuLiveBar != null && maxSum > 0) {
            cpuLiveBar.setProgress((int) Math.min(100, curSum * 100 / maxSum));
        }
    }

    /** 1-second live refresh while the CPU section is on screen;
     *  stops itself when the view leaves the window (tab change). */
    private void startCpuLiveLoop(final View anchor) {
        final int gen = ++cpuLiveGen;
        final Runnable[] tick = new Runnable[1];
        tick[0] = new Runnable() {
            @Override public void run() {
                if (gen != cpuLiveGen || !anchor.isAttachedToWindow()) return;
                if (!cpuLiveInFlight) {
                    cpuLiveInFlight = true;
                    bg.execute(new Runnable() {
                        @Override public void run() {
                            final List<CpuControl.Policy> pols =
                                    CpuControl.fetchLiveBlocking();
                            cpuLiveInFlight = false;
                            ui.post(new Runnable() {
                                @Override public void run() {
                                    if (gen == cpuLiveGen
                                            && anchor.isAttachedToWindow()) {
                                        updateCpuLockIndicator(pols);
                                    }
                                }
                            });
                        }
                    });
                }
                ui.postDelayed(tick[0], 1000);
            }
        };
        anchor.addOnAttachStateChangeListener(
                new View.OnAttachStateChangeListener() {
                    @Override public void onViewAttachedToWindow(View v) {}
                    @Override public void onViewDetachedFromWindow(View v) {
                        if (gen == cpuLiveGen) cpuLiveGen++;
                        ui.removeCallbacks(tick[0]);
                    }
                });
        ui.post(tick[0]);
    }

    private LinearLayout buildCpuClusterRow(final CpuControl.Policy pol) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, dp(10), 0, dp(4));
        wrap.addView(text(s("cpu_cluster", pol.name.replace("policy", ""),
                pol.relatedCpus.isEmpty() ? "?" : pol.relatedCpus), 14, TEXT, true));
        long selMin = config.cpuMinKhz.containsKey(pol.name)
                ? config.cpuMinKhz.get(pol.name) : pol.curMin;
        long selMax = config.cpuMaxKhz.containsKey(pol.name)
                ? config.cpuMaxKhz.get(pol.name) : pol.curMax;
        String selGov = config.cpuGovernor.containsKey(pol.name)
                ? config.cpuGovernor.get(pol.name) : pol.governor;
        wrap.addView(text(s("cpu_now", CpuControl.formatKhz(pol.curFreq),
                CpuControl.formatKhz(selMin), CpuControl.formatKhz(selMax),
                selGov), 12, GOLD, false));
        boolean locked = pol.curMax >= pol.cpuinfoMax && pol.cpuinfoMax > 0;
        wrap.addView(text(s("cpu_lock_cluster",
                CpuControl.formatKhz(pol.curMax),
                CpuControl.formatKhz(pol.cpuinfoMax)),
                12, locked ? GREEN : MUTED, locked));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(6), 0, 0);
        row.addView(cpuPickChip(s("cpu_min") + ": " + CpuControl.formatKhz(selMin),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { pickCpuFreq(pol, true); }
                }));
        row.addView(cpuPickChip(s("cpu_max") + ": " + CpuControl.formatKhz(selMax),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { pickCpuFreq(pol, false); }
                }));
        row.addView(cpuPickChip(selGov, new View.OnClickListener() {
            @Override public void onClick(View v) { pickCpuGovernor(pol); }
        }));
        wrap.addView(row);
        return wrap;
    }

    private TextView cpuPickChip(String label, View.OnClickListener click) {
        TextView chip = text(label, 12, TEXT, true);
        chip.setPadding(dp(10), dp(7), dp(10), dp(7));
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setCornerRadius(dp(12));
        g.setStroke(dp(1), MUTED);
        chip.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        chip.setLayoutParams(lp);
        chip.setOnClickListener(click);
        return chip;
    }

    private void pickCpuFreq(final CpuControl.Policy pol, final boolean isMin) {
        final String[] labels = new String[pol.freqs.size()];
        for (int i = 0; i < pol.freqs.size(); i++) {
            labels[i] = CpuControl.formatKhz(pol.freqs.get(i));
        }
        new AlertDialog.Builder(this)
                .setTitle(s(isMin ? "cpu_min" : "cpu_max"))
                .setItems(labels, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int which) {
                        long f = CpuControl.clampFreq(pol, pol.freqs.get(which));
                        if (isMin) config.cpuMinKhz.put(pol.name, f);
                        else config.cpuMaxKhz.put(pol.name, f);
                        config.cpuControl = true;
                        config.cpuOverclock = false;
                        saveConfigAsync(s("save_failed"));
                        applyCpuAsync(true);
                        showTab(0);
                    }
                }).show();
    }

    private void pickCpuGovernor(final CpuControl.Policy pol) {
        final String[] labels = pol.governors.toArray(new String[0]);
        new AlertDialog.Builder(this)
                .setTitle(s("cpu_governor"))
                .setItems(labels, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int which) {
                        config.cpuGovernor.put(pol.name, labels[which]);
                        config.cpuControl = true;
                        config.cpuOverclock = false;
                        saveConfigAsync(s("save_failed"));
                        applyCpuAsync(true);
                        showTab(0);
                    }
                }).show();
    }

    private void applyCpuAsync(final boolean toast) {
        bg.execute(new Runnable() {
            @Override public void run() {
                List<CpuControl.Policy> pols = cpuPolicies.isEmpty()
                        ? CpuControl.fetchBlocking() : cpuPolicies;
                final boolean ok = CpuControl.applyBlocking(config, pols);
                final List<CpuControl.Policy> fresh = CpuControl.fetchBlocking();
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (!fresh.isEmpty()) cpuPolicies = fresh;
                        updateCpuLockIndicator(fresh);
                    }
                });
                if (toast) ui.post(new Runnable() {
                    @Override public void run() {
                        Toast.makeText(MainActivity.this,
                                ok ? s("cpu_applied") : s("cpu_unsupported"),
                                Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }

    private void restoreCpuStockAsync() {
        bg.execute(new Runnable() {
            @Override public void run() {
                List<CpuControl.Policy> pols = cpuPolicies.isEmpty()
                        ? CpuControl.fetchBlocking() : cpuPolicies;
                final boolean ok = CpuControl.restoreStockBlocking(pols);
                final List<CpuControl.Policy> fresh = CpuControl.fetchBlocking();
                if (!fresh.isEmpty()) cpuPolicies = fresh;
                ui.post(new Runnable() {
                    @Override public void run() {
                        Toast.makeText(MainActivity.this,
                                ok ? s("cpu_restored") : s("cpu_unsupported"),
                                Toast.LENGTH_SHORT).show();
                        showTab(0);
                    }
                });
            }
        });
    }

    // ------------------------------------------------- ZRAM selector
    private LinearLayout buildZramSelector() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, dp(6), 0, dp(6));
        wrap.addView(text(s("zram_size_title"), 14, TEXT, true));
        wrap.addView(text(s("zram_size_desc"), 12, MUTED, false));
        if (zramDisksizeBytes > 0) {
            double gb = zramDisksizeBytes / 1073741824.0;
            wrap.addView(text(s("zram_current",
                    String.format(Locale.ROOT, "%.1f GB", gb)),
                    12, GOLD, false));
        }
        ActivityManager am = (ActivityManager)
                getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        final long totalRamMb = mi.totalMem / (1024 * 1024);
        final int recommended = ZramMath.recommendedGb(totalRamMb);
        for (final int gb : ZramMath.OPTIONS_GB) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(6), dp(9), dp(6), dp(9));
            boolean selected = config.zramSizeGb == gb;
            row.addView(text(selected ? "●" : "○", 16,
                    selected ? ACCENT : MUTED, true));
            String label = gb == 0 ? s("zram_stock")
                    : s("zram_gb", String.valueOf(gb));
            if (gb == recommended && gb != 0) {
                label += "  ★ " + s("zram_recommended");
            }
            TextView lt = text(label, 14, selected ? ACCENT : TEXT, selected);
            lt.setPadding(dp(12), 0, 0, 0);
            row.addView(lt, new LinearLayout.LayoutParams(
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
                    config.zramSizeGb = gb;
                    config.zramResize = gb > 0;
                    saveConfigAsync(s("save_failed"));
                    Toast.makeText(MainActivity.this,
                            s("zram_applies_reboot"), Toast.LENGTH_LONG).show();
                    showTab(0);
                }
            });
            wrap.addView(row);
        }
        if (ZramMath.isAboveRecommended(config.zramSizeGb, totalRamMb)) {
            TextView warn = text("⚠ " + s("zram_above_warn"), 12, RED, false);
            warn.setPadding(0, dp(6), 0, 0);
            wrap.addView(warn);
        }
        return wrap;
    }

    // ------------------------------------------- charge limit selector
    private LinearLayout buildChargeLimitSelector() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, dp(6), 0, dp(6));
        wrap.addView(text(s("charge_limit"), 14, TEXT, true));
        wrap.addView(text(s("charge_limit_desc"), 12, MUTED, false));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, 0);
        for (final int lim : ChargeControl.LIMIT_OPTIONS) {
            boolean selected = config.chargeLimit == lim;
            TextView chip = text(lim + "%", 14,
                    selected ? ACCENT : TEXT, selected);
            chip.setPadding(dp(14), dp(8), dp(14), dp(8));
            GradientDrawable g = new GradientDrawable();
            g.setColor(selected ? Color.rgb(43, 36, 20) : CARD);
            g.setCornerRadius(dp(12));
            g.setStroke(dp(1), selected ? ACCENT : MUTED);
            chip.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    config.chargeLimit = lim;
                    saveConfigAsync(s("save_failed"));
                    showTab(0);
                    refreshStatus(false);
                }
            });
            row.addView(chip);
        }
        wrap.addView(row);
        return wrap;
    }

    // ------------------------------------------------- background tab
    private LinearLayout bgList;
    private boolean bgLoading = false;

    private void buildBackgroundTab() {
        content.removeAllViews();
        content.addView(sectionTitle(s("bg_tab_title")));
        TextView hint = text(s("bg_tab_hint"), 12, MUTED, false);
        hint.setPadding(dp(4), 0, dp(4), dp(10));
        content.addView(hint);
        Button refresh = actionButton(s("bg_refresh"));
        LinearLayout.LayoutParams rlp = (LinearLayout.LayoutParams)
                refresh.getLayoutParams();
        rlp.bottomMargin = dp(12);
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { refreshBackgroundList(); }
        });
        content.addView(refresh);
        bgList = new LinearLayout(this);
        bgList.setOrientation(LinearLayout.VERTICAL);
        bgList.addView(text(s("bg_loading"), 13, MUTED, false));
        content.addView(bgList);
        refreshBackgroundList();
    }

    private void refreshBackgroundList() {
        if (bgList == null || bgLoading || currentTab != 3) return;
        bgLoading = true;
        bg.execute(new Runnable() {
            @Override public void run() {
                final ProcList.Result procs = ProcList.fetchBlocking();
                final PackageManager pm = getPackageManager();
                final List<ProcList.Entry> user = new ArrayList<>();
                final Map<String, String> labels = new HashMap<>();
                for (ProcList.Entry e : procs.entries) {
                    if (e.pkg.equals(getPackageName())) continue;
                    if (e.pkg.equals(foregroundPkg)) continue;
                    try {
                        ApplicationInfo ai = pm.getApplicationInfo(e.pkg, 0);
                        if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) {
                            continue;
                        }
                        labels.put(e.pkg,
                                pm.getApplicationLabel(ai).toString());
                        user.add(e);
                    } catch (Exception ignored) {
                    }
                }
                Collections.sort(user, new Comparator<ProcList.Entry>() {
                    @Override public int compare(ProcList.Entry a,
                            ProcList.Entry b) {
                        return Long.compare(b.runtimeSec, a.runtimeSec);
                    }
                });
                ui.post(new Runnable() {
                    @Override public void run() {
                        bgLoading = false;
                        if (currentTab == 3) renderBackgroundList(user, labels);
                    }
                });
            }
        });
    }

    private void renderBackgroundList(List<ProcList.Entry> user,
            Map<String, String> labels) {
        if (bgList == null) return;
        bgList.removeAllViews();
        if (user.isEmpty()) {
            bgList.addView(text(s("bg_none"), 13, MUTED, false));
            return;
        }
        for (final ProcList.Entry e : user) {
            final String label = labels.containsKey(e.pkg)
                    ? labels.get(e.pkg) : e.pkg;
            LinearLayout row = card();
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.addView(text(label, 15, TEXT, true));
            texts.addView(text(s("bg_runtime_ram",
                    ProcList.formatRuntime(e.runtimeSec),
                    String.valueOf(e.rssKb / 1024)), 12, MUTED, false));
            row.addView(texts, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Button stop = new Button(this);
            stop.setText(s("bg_force_stop"));
            stop.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            stop.setTextColor(RED);
            stop.setAllCaps(false);
            stop.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    confirmForceStop(e.pkg, label);
                }
            });
            row.addView(stop);
            bgList.addView(row);
        }
    }

    private void confirmForceStop(final String pkg, final String label) {
        if (!SBoostConfig.isValidPackage(pkg)) return;
        new AlertDialog.Builder(this)
                .setTitle(s("bg_force_stop"))
                .setMessage(s("bg_force_stop_confirm", label))
                .setNegativeButton(s("close"), null)
                .setPositiveButton(s("bg_force_stop"),
                        new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(
                                    android.content.DialogInterface d, int w) {
                                bg.execute(new Runnable() {
                                    @Override public void run() {
                                        RootShell.Result r = RootShell.run(
                                                "am force-stop " + pkg);
                                        final boolean ok = r.ok();
                                        ui.post(new Runnable() {
                                            @Override public void run() {
                                                Toast.makeText(
                                                        MainActivity.this,
                                                        ok ? s("bg_force_stopped", label)
                                                           : s("bg_force_stop_failed", label),
                                                        Toast.LENGTH_SHORT).show();
                                                refreshBackgroundList();
                                            }
                                        });
                                    }
                                });
                            }
                        })
                .show();
    }

    private void syncBgAlertService() {
        Intent svc = new Intent(this, BgAlertService.class);
        if (config.bgAlert) {
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions(new String[]{
                        android.Manifest.permission.POST_NOTIFICATIONS}, 8);
            }
            try {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
                else startService(svc);
            } catch (Exception ignored) {
            }
        } else {
            stopService(svc);
        }
    }

    private void showChargePriorityPicker() {
        bg.execute(new Runnable() {
            @Override public void run() {
                final List<AppEntry> apps = loadInstalledApps();
                ui.post(new Runnable() {
                    @Override public void run() {
                        ScrollView sv = new ScrollView(MainActivity.this);
                        LinearLayout list = new LinearLayout(MainActivity.this);
                        list.setOrientation(LinearLayout.VERTICAL);
                        list.setPadding(dp(8), dp(8), dp(8), dp(8));
                        list.addView(text(s("charge_priority_warn"),
                                12, ACCENT, false));
                        for (final AppEntry e : apps) {
                            LinearLayout row = new LinearLayout(
                                    MainActivity.this);
                            row.setOrientation(LinearLayout.HORIZONTAL);
                            row.setGravity(Gravity.CENTER_VERTICAL);
                            row.setPadding(dp(6), dp(10), dp(6), dp(10));
                            ImageView icon = new ImageView(MainActivity.this);
                            if (e.icon != null) icon.setImageDrawable(e.icon);
                            row.addView(icon, new LinearLayout.LayoutParams(
                                    dp(36), dp(36)));
                            TextView label = text(e.label, 14, TEXT, false);
                            label.setPadding(dp(10), 0, dp(8), 0);
                            row.addView(label, new LinearLayout.LayoutParams(
                                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                            final TextView tierView = text("", 12, ACCENT, true);
                            row.addView(tierView);
                            paintTier(tierView, config.chargeApps.get(e.pkg));
                            row.setOnClickListener(new View.OnClickListener() {
                                @Override public void onClick(View v) {
                                    String cur = config.chargeApps.get(e.pkg);
                                    String next;
                                    if (cur == null || "keep".equals(cur)) {
                                        next = "low";
                                    } else if ("low".equals(cur)) {
                                        next = "block";
                                    } else {
                                        next = "keep";
                                    }
                                    if ("keep".equals(next)) {
                                        config.chargeApps.remove(e.pkg);
                                    } else {
                                        config.chargeApps.put(e.pkg, next);
                                    }
                                    paintTier(tierView, next);
                                    saveConfigAsync(s("save_failed"));
                                }
                            });
                            list.addView(row);
                        }
                        sv.addView(list);
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle(s("charge_priority"))
                                .setView(sv)
                                .setPositiveButton(s("close"), null)
                                .setOnDismissListener(
                                        new android.content.DialogInterface
                                                .OnDismissListener() {
                                            @Override public void onDismiss(
                                                    android.content.DialogInterface d) {
                                                if (currentTab == 0) showTab(0);
                                            }
                                        })
                                .show();
                    }
                });
            }
        });
    }

    private void paintTier(TextView v, String tier) {
        if ("low".equals(tier)) {
            v.setText(s("charge_tier_low"));
            v.setTextColor(GOLD);
        } else if ("block".equals(tier)) {
            v.setText(s("charge_tier_block"));
            v.setTextColor(RED);
        } else {
            v.setText(s("charge_tier_keep"));
            v.setTextColor(MUTED);
        }
    }
}
