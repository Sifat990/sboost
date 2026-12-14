package com.sifat.sboost;

import android.os.Build;

import java.util.Locale;

/**
 * Device gate for the Flasher tab: flashing is only for
 * Redmi A4 5G / Poco C75 5G (codename "warm"). The user picks
 * his own ROM / recovery / init_boot files - there is no catalog.
 * (Class name kept from v0.3.0 to avoid churn in Flasher.java.)
 */
public final class RomCatalog {

    public static final String TARGET_DEVICE = "warm";

    private RomCatalog() {}

    /** ro.product.device / ro.build.product via Build (no root needed). */
    public static String deviceCodename() {
        String d = Build.DEVICE == null ? "" : Build.DEVICE.trim();
        if (d.isEmpty() && Build.PRODUCT != null) d = Build.PRODUCT.trim();
        return d;
    }

    public static boolean isTargetDevice() {
        String d = deviceCodename().toLowerCase(Locale.ROOT);
        String p = Build.PRODUCT == null ? ""
                : Build.PRODUCT.toLowerCase(Locale.ROOT);
        return d.contains(TARGET_DEVICE) || p.contains(TARGET_DEVICE);
    }

    /** Only plain file names ever reach the filesystem / root cp. */
    static String safeFileName(String name) {
        if (name == null) return "";
        String n = name.trim();
        if (n.isEmpty() || n.contains("/") || n.contains("\\")
                || n.contains("..") || n.contains("'") || n.contains("\"")
                || n.contains(" ") || n.contains(";") || n.contains("&")
                || n.contains("|") || n.contains("$") || n.contains("`")) {
            return "";
        }
        return n;
    }
}
