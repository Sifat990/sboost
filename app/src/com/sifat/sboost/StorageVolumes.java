package com.sifat.sboost;

import java.util.Locale;

/** Pure helpers for classifying storage volumes (no Android deps). */
public final class StorageVolumes {
    public static final int INTERNAL = 0;
    public static final int SD_CARD = 1;
    public static final int USB = 2;
    public static final int OTHER = 3;

    private StorageVolumes() {}

    /**
     * Classify a volume. Primary/emulated = internal. Removable volumes
     * are USB when description/path say so, otherwise SD card.
     */
    public static int classify(boolean primary, boolean emulated,
                               boolean removable, String description,
                               String path) {
        if (primary || emulated) return INTERNAL;
        String d = description == null ? ""
                : description.toLowerCase(Locale.ROOT);
        String p = path == null ? "" : path.toLowerCase(Locale.ROOT);
        if (d.contains("usb") || p.contains("usb")
                || d.contains("pendrive") || d.contains("flash drive")) {
            return USB;
        }
        if (removable) return SD_CARD;
        return OTHER;
    }

    /** EMA smoothing so usage % does not flicker between refreshes. */
    public static float smoothPercent(float previous, int target) {
        if (previous < 0) return target;
        float next = previous + (target - previous) * 0.35f;
        if (Math.abs(next - target) < 0.6f) return target;
        return next;
    }

    /** Stable signature: rebuild rows only when the volume set changes. */
    public static String signature(String[] keys) {
        if (keys == null) return "";
        StringBuilder sb = new StringBuilder();
        for (String k : keys) sb.append(k == null ? "" : k).append('|');
        return sb.toString();
    }
}
