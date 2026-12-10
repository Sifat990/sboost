package com.sifat.sboost;

/**
 * ZRAM size math. All byte computations use 64-bit long and MB units —
 * the v0.1.1 freeze log showed a NEGATIVE target (-541880320) from
 * overflowing 32-bit shell arithmetic (ram_kb * 1024 * 75). Nothing
 * here may ever produce a negative or absurd target; invalid input
 * returns -1 and callers must abort the resize.
 * Unit-tested in tests/ including overflow cases.
 */
public final class ZramMath {

    /** Selectable sizes in GB; 0 = stock (no resize). */
    public static final int[] OPTIONS_GB = {0, 2, 3, 4, 6};

    private ZramMath() {}

    /**
     * Recommended ZRAM size (GB) for a device: ~75% of RAM, snapped to
     * the nearest selectable option, never above RAM size.
     * 4GB RAM -> 3GB (also the Redmi A4 5G stock size).
     */
    public static int recommendedGb(long totalRamMb) {
        if (totalRamMb <= 0) return 0;
        long targetMb = totalRamMb * 75 / 100;
        int best = 0;
        long bestDiff = Long.MAX_VALUE;
        for (int gb : OPTIONS_GB) {
            if (gb == 0) continue;
            long optMb = gb * 1024L;
            if (optMb > totalRamMb) continue; // never recommend > RAM
            long diff = Math.abs(optMb - targetMb);
            if (diff < bestDiff) {
                bestDiff = diff;
                best = gb;
            }
        }
        return best;
    }

    public static boolean isAboveRecommended(int gb, long totalRamMb) {
        return gb > 0 && gb > recommendedGb(totalRamMb);
    }

    public static boolean isValidOption(int gb) {
        for (int o : OPTIONS_GB) if (o == gb) return true;
        return false;
    }

    /**
     * Target disksize in bytes for a GB option, or -1 if invalid.
     * 6GB = 6442450944 bytes — exceeds signed 32-bit; long math only.
     */
    public static long targetBytes(int gb) {
        if (!isValidOption(gb) || gb == 0) return -1;
        long mb = gb * 1024L;
        long bytes = mb * 1048576L;
        if (bytes <= 0 || bytes > 16L * 1024 * 1024 * 1024) return -1;
        return bytes;
    }
}
