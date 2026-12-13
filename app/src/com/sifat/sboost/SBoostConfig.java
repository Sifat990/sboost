package com.sifat.sboost;

import android.util.Base64;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Model + persistence for /data/adb/sboost/config.conf
 * Format is shared with the module watcher (common.sh) - keep in sync:
 *   master_mode=smart|always_performance|balanced|battery
 *   base_mode=balanced|battery|performance
 *   pause_screen_off=0|1
 *   pause_low_battery=0|1
 *   zram_resize=0|1   (legacy OPT-IN, default off since v0.1.2)
 *   zram_size_gb=0|2|3|4|6  (v0.1.4 selector, 0=stock; next reboot)
 *   bg_cleanup=0|1    (OPT-IN, default off since v0.1.2)
 *   peak_refresh=0|1  (v0.1.4, default ON: lock display at peak Hz)
 *   peak_refresh_hz=N (max rate detected by the app, watcher re-applies)
 *   bg_alert=0|1      (v0.1.4, default ON: long-running bg app alert)
 *   charge_boost=0|1  (v0.1.4, opt-in: drain reduction while charging)
 *   charge_priority=0|1 (v0.1.5, opt-in master toggle, default off)
 *   chargeapp.<package.name>=keep|low|block (per-app charging tier)
 *   charge_bypass=0|1 (v0.1.6, opt-in, default off: pause charging while plugged)
 *   charge_limit=70|80|85|90|100 (v0.1.6, default 100 = no limit)
 *   game_mode=0|1 (v0.1.7, default 1; no effect until games added)
 *   game_heads_up=0|1 (v0.1.7, default 1: block heads-up in games)
 *   game_overlay=0|1 (v0.1.7, default 1: auto-show overlay in games)
 *   game.<package.name>=1 (Game Mode game list)
 *   ram_boost_auto=0|1 (v0.1.9, default 0: periodic RAM Boost)
 *   ram_boost_interval_min=5|10|15|30 (v0.1.9, default 10)
 *   fps_lock=0|1 (v0.1.9, default 0: refresh+performance held)
 *   fps_lock_hz=N (v0.1.9, chosen refresh rate for FPS Lock)
 *   cpu_control=0|1 (v0.2.0, default 0: per-cluster freq/governor)
 *   cpu_overclock=0|1 (v0.2.0, default 0: max-performance lock at kernel max)
 *   cpu.<policy>.min_khz/max_khz=N, cpu.<policy>.governor=name
 *   app.<package.name>=performance|balanced
 */
public final class SBoostConfig {

    public static final String CONFIG_PATH = "/data/adb/sboost/config.conf";
    public static final String STATE_PATH = "/data/adb/sboost/state.conf";
    public static final String LOG_PATH = "/data/adb/sboost/sboost.log";
    public static final String MODULE_DIR = "/data/adb/modules/sboost";
    public static final String SAFE_MODE_PATH = "/data/adb/sboost/safe_mode";

    private static final Pattern PKG_PATTERN =
            Pattern.compile("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$");

    public String masterMode = "smart";
    public String baseMode = "balanced";
    public boolean pauseScreenOff = true;
    public boolean pauseLowBattery = true;
    public boolean zramResize = false;
    public int zramSizeGb = 0;
    public boolean bgCleanup = false;
    public boolean peakRefresh = true;
    public int peakRefreshHz = 0;
    public boolean bgAlert = true;
    public boolean chargeBoost = false;
    public boolean chargePriority = false;
    public boolean chargeBypass = false;
    public int chargeLimit = 100;
    public boolean gameMode = true;
    public boolean gameHeadsUp = true;
    public boolean gameOverlay = true;
    public boolean ramBoostAuto = false;
    public int ramBoostIntervalMin = 10;
    public boolean fpsLock = false;
    public int fpsLockHz = 0;
    public boolean cpuControl = false;
    public boolean cpuOverclock = false;
    public final LinkedHashMap<String, Long> cpuMinKhz = new LinkedHashMap<>();
    public final LinkedHashMap<String, Long> cpuMaxKhz = new LinkedHashMap<>();
    public final LinkedHashMap<String, String> cpuGovernor = new LinkedHashMap<>();
    /** packages that trigger Game Mode */
    public final java.util.LinkedHashSet<String> games = new java.util.LinkedHashSet<>();
    /** package -> keep|low|block while charging */
    public final LinkedHashMap<String, String> chargeApps = new LinkedHashMap<>();
    /** package -> profile (performance|balanced), insertion ordered */
    public final LinkedHashMap<String, String> apps = new LinkedHashMap<>();

    public static boolean isValidPackage(String pkg) {
        return pkg != null && PKG_PATTERN.matcher(pkg).matches();
    }

    public static SBoostConfig parse(String text) {
        SBoostConfig c = new SBoostConfig();
        if (text == null) return c;
        for (String raw : text.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String k = line.substring(0, eq).trim();
            String v = line.substring(eq + 1).trim();
            switch (k) {
                case "master_mode":
                    if (v.equals("smart") || v.equals("always_performance")
                            || v.equals("balanced") || v.equals("battery")) {
                        c.masterMode = v;
                    }
                    break;
                case "base_mode":
                    if (v.equals("balanced") || v.equals("battery")
                            || v.equals("performance")) {
                        c.baseMode = v;
                    }
                    break;
                case "pause_screen_off":
                    c.pauseScreenOff = !"0".equals(v);
                    break;
                case "pause_low_battery":
                    c.pauseLowBattery = !"0".equals(v);
                    break;
                case "zram_resize":
                    c.zramResize = "1".equals(v);
                    break;
                case "bg_cleanup":
                    c.bgCleanup = "1".equals(v);
                    break;
                case "zram_size_gb":
                    try {
                        int gb = Integer.parseInt(v);
                        if (ZramMath.isValidOption(gb)) c.zramSizeGb = gb;
                    } catch (NumberFormatException ignored) {}
                    break;
                case "peak_refresh":
                    c.peakRefresh = !"0".equals(v);
                    break;
                case "peak_refresh_hz":
                    try {
                        int hz = Integer.parseInt(v);
                        if (hz >= 24 && hz <= 360) c.peakRefreshHz = hz;
                    } catch (NumberFormatException ignored) {}
                    break;
                case "bg_alert":
                    c.bgAlert = !"0".equals(v);
                    break;
                case "charge_boost":
                    c.chargeBoost = "1".equals(v);
                    break;
                case "charge_priority":
                    c.chargePriority = "1".equals(v);
                    break;
                case "charge_bypass":
                    c.chargeBypass = "1".equals(v);
                    break;
                case "game_mode":
                    c.gameMode = !"0".equals(v);
                    break;
                case "game_heads_up":
                    c.gameHeadsUp = !"0".equals(v);
                    break;
                case "game_overlay":
                    c.gameOverlay = !"0".equals(v);
                    break;
                case "ram_boost_auto":
                    c.ramBoostAuto = "1".equals(v);
                    break;
                case "ram_boost_interval_min":
                    try {
                        int m = Integer.parseInt(v);
                        if (m == 5 || m == 10 || m == 15 || m == 30) {
                            c.ramBoostIntervalMin = m;
                        }
                    } catch (NumberFormatException ignored) {}
                    break;
                case "fps_lock":
                    c.fpsLock = "1".equals(v);
                    break;
                case "fps_lock_hz":
                    try {
                        int hz = Integer.parseInt(v);
                        if (hz >= 24 && hz <= 360) c.fpsLockHz = hz;
                    } catch (NumberFormatException ignored) {}
                    break;
                case "charge_limit":
                    try {
                        int lim = Integer.parseInt(v);
                        if (ChargeControl.isValidLimit(lim)) c.chargeLimit = lim;
                    } catch (NumberFormatException ignored) {}
                    break;
                case "cpu_control":
                    c.cpuControl = "1".equals(v);
                    break;
                case "cpu_overclock":
                    c.cpuOverclock = "1".equals(v);
                    break;
                default:
                    if (k.startsWith("cpu.policy")) {
                        // cpu.policy0.min_khz / .max_khz / .governor
                        String rest = k.substring(4);
                        int dot = rest.indexOf('.');
                        if (dot > 0) {
                            String pol = rest.substring(0, dot);
                            String field = rest.substring(dot + 1);
                            if (pol.matches("policy[0-9]+")) {
                                try {
                                    if (field.equals("min_khz")) {
                                        long n = Long.parseLong(v);
                                        if (n > 0 && n < 10000000L) c.cpuMinKhz.put(pol, n);
                                    } else if (field.equals("max_khz")) {
                                        long n = Long.parseLong(v);
                                        if (n > 0 && n < 10000000L) c.cpuMaxKhz.put(pol, n);
                                    } else if (field.equals("governor")
                                            && v.matches("[a-zA-Z0-9_-]+")) {
                                        c.cpuGovernor.put(pol, v);
                                    }
                                } catch (NumberFormatException ignored) {}
                            }
                        }
                    } else if (k.startsWith("chargeapp.")) {
                        String pkg = k.substring(10);
                        if (isValidPackage(pkg)
                                && (v.equals("keep") || v.equals("low")
                                    || v.equals("block"))) {
                            c.chargeApps.put(pkg, v);
                        }
                    } else if (k.startsWith("game.")) {
                        String pkg = k.substring(5);
                        if (isValidPackage(pkg) && "1".equals(v)) {
                            c.games.add(pkg);
                        }
                    } else if (k.startsWith("app.")) {
                        String pkg = k.substring(4);
                        if (isValidPackage(pkg)
                                && (v.equals("performance") || v.equals("balanced"))) {
                            c.apps.put(pkg, v);
                        }
                    }
            }
        }
        return c;
    }

    public String serialize() {
        StringBuilder sb = new StringBuilder();
        sb.append("# SBoost AI config - edited by the SBoost AI app, safe to edit by hand\n");
        sb.append("master_mode=").append(masterMode).append('\n');
        sb.append("base_mode=").append(baseMode).append('\n');
        sb.append("pause_screen_off=").append(pauseScreenOff ? '1' : '0').append('\n');
        sb.append("pause_low_battery=").append(pauseLowBattery ? '1' : '0').append('\n');
        sb.append("zram_resize=").append(zramResize ? '1' : '0').append('\n');
        sb.append("zram_size_gb=").append(
                ZramMath.isValidOption(zramSizeGb) ? zramSizeGb : 0).append('\n');
        sb.append("bg_cleanup=").append(bgCleanup ? '1' : '0').append('\n');
        sb.append("peak_refresh=").append(peakRefresh ? '1' : '0').append('\n');
        sb.append("peak_refresh_hz=").append(peakRefreshHz).append('\n');
        sb.append("bg_alert=").append(bgAlert ? '1' : '0').append('\n');
        sb.append("charge_boost=").append(chargeBoost ? '1' : '0').append('\n');
        sb.append("charge_priority=").append(chargePriority ? '1' : '0').append('\n');
        sb.append("charge_bypass=").append(chargeBypass ? '1' : '0').append('\n');
        sb.append("charge_limit=").append(
                ChargeControl.isValidLimit(chargeLimit) ? chargeLimit : 100).append('\n');
        sb.append("game_mode=").append(gameMode ? '1' : '0').append('\n');
        sb.append("game_heads_up=").append(gameHeadsUp ? '1' : '0').append('\n');
        sb.append("game_overlay=").append(gameOverlay ? '1' : '0').append('\n');
        sb.append("ram_boost_auto=").append(ramBoostAuto ? '1' : '0').append('\n');
        sb.append("ram_boost_interval_min=").append(ramBoostIntervalMin).append('\n');
        sb.append("fps_lock=").append(fpsLock ? '1' : '0').append('\n');
        sb.append("fps_lock_hz=").append(fpsLockHz).append('\n');
        sb.append("cpu_control=").append(cpuControl ? '1' : '0').append('\n');
        sb.append("cpu_overclock=").append(cpuOverclock ? '1' : '0').append('\n');
        java.util.TreeSet<String> cpuPols = new java.util.TreeSet<>();
        cpuPols.addAll(cpuMinKhz.keySet());
        cpuPols.addAll(cpuMaxKhz.keySet());
        cpuPols.addAll(cpuGovernor.keySet());
        for (String pol : cpuPols) {
            if (!pol.matches("policy[0-9]+")) continue;
            if (cpuMinKhz.containsKey(pol)) {
                sb.append("cpu.").append(pol).append(".min_khz=")
                        .append(cpuMinKhz.get(pol)).append('\n');
            }
            if (cpuMaxKhz.containsKey(pol)) {
                sb.append("cpu.").append(pol).append(".max_khz=")
                        .append(cpuMaxKhz.get(pol)).append('\n');
            }
            String g = cpuGovernor.get(pol);
            if (g != null && g.matches("[a-zA-Z0-9_-]+")) {
                sb.append("cpu.").append(pol).append(".governor=")
                        .append(g).append('\n');
            }
        }
        for (String pkg : games) {
            if (isValidPackage(pkg)) {
                sb.append("game.").append(pkg).append("=1\n");
            }
        }
        for (Map.Entry<String, String> e : chargeApps.entrySet()) {
            if (isValidPackage(e.getKey())) {
                sb.append("chargeapp.").append(e.getKey()).append('=')
                        .append(e.getValue()).append('\n');
            }
        }
        for (Map.Entry<String, String> e : apps.entrySet()) {
            if (isValidPackage(e.getKey())) {
                sb.append("app.").append(e.getKey()).append('=')
                        .append(e.getValue()).append('\n');
            }
        }
        return sb.toString();
    }

    /** Blocking load via su. Call from a background thread. */
    public static SBoostConfig loadBlocking() {
        RootShell.Result r = RootShell.run("cat " + CONFIG_PATH + " 2>/dev/null");
        if (r.ok() && r.output.contains("master_mode=")) {
            return parse(r.output);
        }
        SBoostConfig c = new SBoostConfig();
        c.apps.put("ai.antigem", "performance");
        return c;
    }

    /**
     * Blocking save via su. Content travels base64-encoded so no shell
     * quoting/injection is possible. Call from a background thread.
     */
    public boolean saveBlocking() {
        String b64 = Base64.encodeToString(
                serialize().getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Base64.NO_WRAP);
        String cmd = "mkdir -p /data/adb/sboost && echo " + b64
                + " | base64 -d > " + CONFIG_PATH
                + " && chmod 644 " + CONFIG_PATH + " && echo SAVED";
        RootShell.Result r = RootShell.run(cmd);
        return r.ok() && r.output.contains("SAVED");
    }
}
