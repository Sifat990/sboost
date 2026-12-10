package com.sifat.sboost;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Charging bypass / charge-limit logic (v0.1.6), pure and unit-tested.
 *
 * True hardware bypass needs charging-IC support. What SBoost does on
 * kernels exposing a charge-control node (input_suspend,
 * charging_enabled, charge_control_limit, ...) is pause charging while
 * plugged in, enforced by the module watcher (common.sh mirrors this
 * exact decision function). Safety: charging resumes on unplug,
 * toggle-off, below 20% battery, safe mode, watcher exit and boot.
 */
public final class ChargeControl {

    private ChargeControl() {}

    public static final int[] LIMIT_OPTIONS = {70, 80, 85, 90, 100};

    public static boolean isValidLimit(int pct) {
        for (int o : LIMIT_OPTIONS) if (o == pct) return true;
        return false;
    }

    /**
     * Decision mirror of sb_charge_decide in common.sh.
     * Returns "stop", "resume" or "hold" (hysteresis band: keep the
     * previous state so charging does not flap around the limit).
     */
    public static String decide(boolean plugged, boolean bypass,
            int limitPct, int capacityPct, boolean currentlyStopped) {
        if (!plugged) return "resume";
        int cap = capacityPct < 0 ? 100 : capacityPct;
        if (cap < 20) return "resume"; // floor: never pause a low battery
        if (bypass) return "stop";     // bypass takes precedence
        if (limitPct >= 70 && limitPct <= 90) {
            if (cap >= limitPct) return "stop";
            if (cap <= limitPct - 5) return "resume";
            return "hold";
        }
        return "resume";
    }

    private static final Pattern BRACKETED =
            Pattern.compile("\\[([^\\]]+)\\]");

    /**
     * Pretty charger type. Kernel usb_type lists every supported type
     * with the active one in brackets, e.g.
     * "Fast Unknown SDP DCP CDP ACA C [PD] PD_DRP PD_PPS BrickID"
     * (charge_type may prefix it, e.g. "Fast ..."). Show only the
     * active type, humanised. Falls back to the first token.
     */
    public static String prettyChargerType(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";
        Matcher m = BRACKETED.matcher(s);
        String active = null;
        if (m.find()) active = m.group(1).trim();
        if (active == null || active.isEmpty()) {
            // no bracket: if it looks like the supported-types list,
            // the first token is charge_type (Fast/Trickle/...)
            String[] f = s.split("\\s+");
            active = f[0];
            if (f.length == 1) return humanise(active);
            // charge_type + usb list without brackets: show charge_type
            return humanise(active);
        }
        return humanise(active);
    }

    private static String humanise(String type) {
        switch (type.toUpperCase()) {
            case "PD": return "PD (USB Power Delivery)";
            case "PD_PPS": return "PD PPS (USB Power Delivery)";
            case "SDP": return "SDP (USB standard)";
            case "DCP": return "DCP (dedicated charger)";
            case "CDP": return "CDP (charging downstream)";
            case "ACA": return "ACA (accessory charger)";
            case "C": return "USB-C";
            case "UNKNOWN": return "Unknown";
            default: return type;
        }
    }
}
