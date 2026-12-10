package com.sifat.sboost;

import java.util.Locale;

/** Pure parsers for dashboard device-info cards (unit-tested). */
public final class DeviceInfo {
    private DeviceInfo() {}

    /** Wi-Fi RSSI dBm -> 0..100 percent (Android-style approximation). */
    public static int rssiPercent(int dbm) {
        if (dbm >= -50) return 100;
        if (dbm <= -100) return 0;
        return (dbm + 100) * 2;
    }

    /** Mobile signal dBm -> percent, wider range than Wi-Fi. */
    public static int mobilePercent(int dbm) {
        if (dbm >= -70) return 100;
        if (dbm <= -120) return 0;
        return (dbm + 120) * 2;
    }

    /** Parse dumpsys wifi mWifiInfo line for link speed + RSSI. */
    public static int[] parseWifiInfo(String out) {
        int speed = -1, rssi = Integer.MIN_VALUE;
        if (out == null) return new int[]{speed, rssi};
        for (String raw : out.split("\n")) {
            String line = raw.trim();
            // "Link speed: 130Mbps" / "mLinkSpeed=130" / "LinkSpeed: 130"
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("(?i)(?:link ?speed|mLinkSpeed)[:= ]+(-?\\d+)")
                    .matcher(line);
            if (m.find()) {
                try { speed = Integer.parseInt(m.group(1)); }
                catch (NumberFormatException ignored) {}
            }
            m = java.util.regex.Pattern
                    .compile("(?i)(?:RSSI|mRssi)[:= ]+(-?\\d+)")
                    .matcher(line);
            if (m.find()) {
                try { rssi = Integer.parseInt(m.group(1)); }
                catch (NumberFormatException ignored) {}
            }
        }
        return new int[]{speed, rssi};
    }

    /** Parse a dBm value from dumpsys telephony.registry output. */
    public static int parseMobileDbm(String out) {
        if (out == null) return Integer.MIN_VALUE;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?i)(?:mLte|mNr|mWcdma|mGsm|SignalStrength)[^\\n]*?dbm=(-?\\d+)")
                .matcher(out);
        int best = Integer.MIN_VALUE;
        while (m.find()) {
            try {
                int v = Integer.parseInt(m.group(1));
                if (v < 0 && v > -140 && v > best) best = v;
            } catch (NumberFormatException ignored) {}
        }
        if (best != Integer.MIN_VALUE) return best;
        m = java.util.regex.Pattern.compile("dbm=(-?\\d+)").matcher(out);
        while (m.find()) {
            try {
                int v = Integer.parseInt(m.group(1));
                if (v < 0 && v > -140 && v > best) best = v;
            } catch (NumberFormatException ignored) {}
        }
        return best;
    }

    /** Telephony network type constant -> label (subset, no Android dep). */
    public static String networkTypeLabel(int type) {
        switch (type) {
            case 20: return "5G";
            case 13: case 19: return "4G";
            case 3: case 8: case 9: case 10: case 15: case 17: return "3G";
            case 1: case 2: case 4: case 7: case 11: case 16: return "2G";
            default: return "";
        }
    }

    /** Parse GPU renderer from dumpsys SurfaceFlinger GLES line. */
    public static String parseGpuRenderer(String out) {
        if (out == null) return "";
        for (String raw : out.split("\n")) {
            String line = raw.trim();
            if (line.startsWith("GLES:")) {
                // GLES: ARM, Mali-G57, OpenGL ES 3.2 ...
                String rest = line.substring(5).trim();
                String[] parts = rest.split(",");
                if (parts.length >= 2) return parts[1].trim();
                return rest;
            }
            if (line.contains("GLES:") && line.length() < 200) {
                String rest = line.substring(line.indexOf("GLES:") + 5).trim();
                String[] parts = rest.split(",");
                if (parts.length >= 2) return parts[1].trim();
            }
        }
        return "";
    }

    /** Thermal zone temp raw -> Celsius, -1 if implausible. */
    public static int zoneTempC(long raw) {
        long t = raw;
        if (t > 1000) t /= 1000;
        else if (t > 200) t /= 10;
        return (t >= 0 && t <= 130) ? (int) t : -1;
    }

    /** Is this thermal zone type a GPU sensor? */
    public static boolean isGpuZone(String type) {
        if (type == null) return false;
        String t = type.toLowerCase(Locale.ROOT);
        return t.contains("gpu") || t.contains("mali") || t.contains("kgsl");
    }

    public static boolean isCpuZone(String type) {
        if (type == null) return false;
        String t = type.toLowerCase(Locale.ROOT);
        return t.contains("cpu") || t.contains("soc") || t.contains("tsens")
                || t.contains("cluster") || t.contains("gold")
                || t.contains("silver") || t.contains("ap_")
                || t.equals("ap");
    }

    /** Device thermal state word key from worst temperature. */
    public static String thermalStateKey(int cpuC, int gpuC, int battC) {
        int worst = Math.max(cpuC, gpuC);
        if (worst >= 75 || battC >= 45) return "thermal_hot";
        if (worst >= 55 || battC >= 40) return "thermal_warm";
        return "thermal_cool";
    }

    public static String formatGb(long bytes) {
        if (bytes < 0) return "—";
        double gb = bytes / 1073741824.0;
        return String.format(Locale.ROOT, gb >= 10 ? "%.1f GB" : "%.2f GB", gb);
    }

    /** Bytes/sec -> human speed, e.g. 512 B/s, 340 KB/s, 2.4 MB/s. */
    public static String formatSpeed(long bytesPerSec) {
        if (bytesPerSec < 0) return "0 B/s";
        if (bytesPerSec < 1024) return bytesPerSec + " B/s";
        double kb = bytesPerSec / 1024.0;
        if (kb < 1024) return String.format(Locale.ROOT,
                kb >= 100 ? "%.0f KB/s" : "%.1f KB/s", kb);
        double mb = kb / 1024.0;
        return String.format(Locale.ROOT,
                mb >= 100 ? "%.0f MB/s" : "%.1f MB/s", mb);
    }

    /** Speed from byte-counter delta; -1 on counter reset/bad dt. */
    public static long speedBytesPerSec(long prevBytes, long nowBytes,
                                        long dtMs) {
        if (prevBytes < 0 || nowBytes < prevBytes || dtMs < 200
                || dtMs > 10000) return -1;
        return (nowBytes - prevBytes) * 1000L / dtMs;
    }

    public static int percent(long used, long total) {
        if (total <= 0) return 0;
        long p = used * 100 / total;
        return (int) Math.max(0, Math.min(100, p));
    }
}
