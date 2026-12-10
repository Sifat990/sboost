package com.sifat.sboost;

import java.util.HashSet;
import java.util.Set;

/**
 * Protected-package rules for the System Apps manager (pure, tested).
 * Protected apps are export-only: the UI shows NO disable/uninstall
 * button for them at all (Sifat's explicit safety rule), and the
 * action handlers re-check here before running any root command.
 */
public final class SystemApps {
    private SystemApps() {}

    private static final Set<String> PROTECTED = new HashSet<>();
    static {
        String[] pkgs = {
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.phone",
            "com.android.server.telecom",
            "com.android.telecom",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.google.android.gms",
            "com.google.android.gsf",
            "com.android.vending",
            "com.sifat.sboost",
            "me.weishu.kernelsu",
            "com.topjohnwu.magisk",
            "io.github.vvb2060.magisk",
            "com.android.providers.settings",
            "com.android.providers.telephony",
            "com.android.providers.contacts",
            "com.android.providers.media",
            "com.android.providers.media.module",
            "com.android.providers.downloads",
            "com.android.providers.downloads.ui",
            "com.android.providers.calendar",
            "com.android.externalstorage",
            "com.android.documentsui",
            "com.android.bluetooth",
            "com.android.nfc",
            "com.android.wifi.resources",
            "com.android.networkstack",
            "com.android.networkstack.tethering",
            "com.android.connectivity.resources",
            "com.android.cellbroadcastreceiver",
            "com.android.emergency",
            "com.android.shell",
            "com.android.certinstaller",
            "com.android.keychain",
            "com.android.location.fused",
            "com.qualcomm.qti.telephonyservice",
            "org.codeaurora.ims",
            "com.android.imsserviceentitlement",
            "com.google.android.webview",
            "com.android.webview",
            "com.google.android.trichromelibrary",
            "com.android.inputmethod.latin",
            "com.google.android.inputmethod.latin",
        };
        for (String p : pkgs) PROTECTED.add(p);
    }

    /**
     * @param launcherPkg current default launcher (protected), may be ""
     * @param imePkg      current default keyboard (protected), may be ""
     */
    public static boolean isProtected(String pkg, String launcherPkg,
                                      String imePkg) {
        if (pkg == null || pkg.isEmpty()) return true;
        if (PROTECTED.contains(pkg)) return true;
        if (pkg.equals(launcherPkg) || pkg.equals(imePkg)) return true;
        // core framework / provider infrastructure
        if (pkg.startsWith("com.android.internal")) return true;
        if (pkg.startsWith("com.android.providers.")) return true;
        if (pkg.startsWith("android.")) return true;
        return false;
    }

    /** Safe file name for an exported APK. */
    public static String exportFileName(String label, String pkg) {
        String base = (label == null || label.trim().isEmpty())
                ? pkg : label.trim();
        base = base.replaceAll("[^A-Za-z0-9._-]+", "_");
        if (base.length() > 40) base = base.substring(0, 40);
        return base + "_" + pkg + ".apk";
    }
}
