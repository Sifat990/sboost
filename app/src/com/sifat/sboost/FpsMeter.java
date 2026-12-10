package com.sifat.sboost;

import java.util.ArrayList;
import java.util.List;

/**
 * Live FPS measurement for the foreground app.
 *
 * Primary source: `dumpsys gfxinfo <pkg> framestats` — the FrameCompleted
 * column (CLOCK_MONOTONIC ns, same clock as System.nanoTime) gives real
 * completed-frame timestamps; FPS = frames completed in the last second.
 * Fallback: SurfaceFlinger latency rows (average present interval).
 * Returns -1 when nothing useful is available (UI shows "—").
 * Pure parsing methods are unit-tested in tests/.
 */
public final class FpsMeter {

    private FpsMeter() {}

    /** Blocking root fetch. Call from a background thread. -1 = unavailable. */
    public static int fetchBlocking(String foregroundPkg) {
        if (foregroundPkg != null
                && SBoostConfig.isValidPackage(foregroundPkg)) {
            RootShell.Result r = RootShell.run(
                    "dumpsys gfxinfo " + foregroundPkg + " framestats 2>/dev/null",
                    6000);
            if (r.ok()) {
                int fps = parseFramestats(r.output, System.nanoTime());
                if (fps >= 0) return fps;
            }
        }
        RootShell.Result r = RootShell.run(
                "dumpsys SurfaceFlinger --latency 2>/dev/null | head -60", 6000);
        if (r.ok()) return parseSurfaceFlingerLatency(r.output);
        return -1;
    }

    /**
     * Parse gfxinfo framestats CSV. The header row names the columns;
     * FrameCompleted is located by name so column order changes are safe.
     * Counts frames completed within (nowNs-1s, nowNs]. A static screen
     * legitimately reports 0.
     */
    public static int parseFramestats(String out, long nowNs) {
        if (out == null) return -1;
        int col = -1;
        List<Long> completed = new ArrayList<>();
        for (String raw : out.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("Flags,")) {
                String[] cols = line.split(",");
                for (int i = 0; i < cols.length; i++) {
                    if (cols[i].trim().equals("FrameCompleted")) col = i;
                }
                continue;
            }
            if (col < 0) continue;
            // data rows are all-numeric CSV
            if (!Character.isDigit(line.charAt(0))) continue;
            String[] f = line.split(",");
            if (f.length <= col) continue;
            try {
                long t = Long.parseLong(f[col].trim());
                if (t > 0) completed.add(t);
            } catch (NumberFormatException ignored) {
            }
        }
        if (col < 0 || completed.isEmpty()) return -1;
        long from = nowNs - 1_000_000_000L;
        int count = 0;
        for (long t : completed) {
            if (t > from && t <= nowNs) count++;
        }
        if (count > 300) return -1; // implausible - wrong clock/parse
        return count;
    }

    /**
     * SurfaceFlinger --latency rows: "desiredPresent actualPresent
     * frameReady" ns timestamps. FPS from mean present interval.
     * Note: without a layer name this may only return the refresh
     * period on some builds - then fewer than 5 usable frames -> -1.
     */
    public static int parseSurfaceFlingerLatency(String out) {
        if (out == null) return -1;
        long prev = -1;
        double totalMs = 0;
        int frames = 0;
        for (String raw : out.split("\n")) {
            String[] f = raw.trim().split("\\s+");
            if (f.length < 3) continue;
            try {
                long present = Long.parseLong(f[1]);
                if (present <= 0) continue;
                if (prev > 0 && present > prev) {
                    double ms = (present - prev) / 1_000_000.0;
                    if (ms > 1 && ms < 200) {
                        totalMs += ms;
                        frames++;
                    }
                }
                prev = present;
            } catch (NumberFormatException ignored) {
            }
        }
        if (frames >= 5 && totalMs > 0) {
            int fps = (int) Math.round(1000.0 / (totalMs / frames));
            if (fps >= 5 && fps <= 300) return fps;
        }
        return -1;
    }
}
