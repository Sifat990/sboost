package com.sifat.sboost;

import java.util.ArrayList;
import java.util.List;

/**
 * Live FPS measurement for the foreground app.
 *
 * Sources, in order (v0.1.6 - his MistOS build returned nothing from
 * the first two, so more were added; lastSource records the winner
 * and the app logs it once so device support is diagnosable):
 *  1. `dumpsys gfxinfo <pkg> framestats` FrameCompleted column
 *     (CLOCK_MONOTONIC ns) - frames completed in the last second.
 *     Alternate timestamp columns are tried if FrameCompleted is
 *     missing/renamed on the build.
 *  2. `dumpsys gfxinfo <pkg>` "Total frames rendered" delta between
 *     successive calls.
 *  3. `dumpsys SurfaceFlinger --latency <layer>` for the foreground
 *     app's layer (bare --latency returns only the refresh period on
 *     many builds), then bare --latency.
 * Returns -1 when nothing useful is available (UI shows "—").
 * Pure parsing methods are unit-tested in tests/.
 */
public final class FpsMeter {

    private FpsMeter() {}

    /** Which source produced the last value ("none" if unavailable). */
    public static volatile String lastSource = "none";

    // gfxinfo summary delta state
    private static String lastSummaryPkg = "";
    private static long lastSummaryFrames = -1;
    private static long lastSummaryAtMs = 0;

    /** Blocking root fetch. Call from a background thread. -1 = unavailable. */
    public static int fetchBlocking(String foregroundPkg) {
        boolean havePkg = foregroundPkg != null
                && SBoostConfig.isValidPackage(foregroundPkg);
        if (havePkg) {
            RootShell.Result r = RootShell.run(
                    "dumpsys gfxinfo " + foregroundPkg + " framestats 2>/dev/null",
                    6000);
            if (r.ok()) {
                int fps = parseFramestats(r.output, System.nanoTime());
                if (fps >= 0) { lastSource = "gfxinfo-framestats"; return fps; }
            }
            // summary delta: total frames rendered since last call
            RootShell.Result s = RootShell.run(
                    "dumpsys gfxinfo " + foregroundPkg + " 2>/dev/null"
                    + " | grep -m1 'Total frames rendered'", 6000);
            if (s.ok()) {
                long total = parseTotalFrames(s.output);
                long nowMs = System.currentTimeMillis();
                int fps = summaryDeltaFps(foregroundPkg, total, nowMs);
                if (fps >= 0) { lastSource = "gfxinfo-summary"; return fps; }
            }
            // SurfaceFlinger latency for the app's own layer
            RootShell.Result l = RootShell.run(
                    "dumpsys SurfaceFlinger --list 2>/dev/null"
                    + " | grep -i -m1 " + foregroundPkg, 6000);
            if (l.ok()) {
                String layer = pickLayerName(l.output, foregroundPkg);
                if (layer != null) {
                    RootShell.Result lr = RootShell.run(
                            "dumpsys SurfaceFlinger --latency \""
                            + layer + "\" 2>/dev/null | head -80", 6000);
                    if (lr.ok()) {
                        int fps = parseSurfaceFlingerLatency(lr.output);
                        if (fps >= 0) { lastSource = "sf-layer-latency"; return fps; }
                    }
                }
            }
        }
        RootShell.Result r = RootShell.run(
                "dumpsys SurfaceFlinger --latency 2>/dev/null | head -80", 6000);
        if (r.ok()) {
            int fps = parseSurfaceFlingerLatency(r.output);
            if (fps >= 0) { lastSource = "sf-latency"; return fps; }
        }
        lastSource = "none";
        return -1;
    }

    /** Parse "Total frames rendered: 12345" -> 12345, -1 if absent. */
    public static long parseTotalFrames(String out) {
        if (out == null) return -1;
        for (String raw : out.split("\n")) {
            int i = raw.indexOf("Total frames rendered:");
            if (i < 0) continue;
            String num = raw.substring(i + 22).trim().split("\\s+")[0]
                    .replace(",", "");
            try { return Long.parseLong(num); }
            catch (NumberFormatException e) { return -1; }
        }
        return -1;
    }

    /**
     * FPS from total-frames delta. First call for a package only arms
     * the baseline (-1); a counter reset (app restart) re-arms.
     */
    public static synchronized int summaryDeltaFps(String pkg,
            long totalFrames, long nowMs) {
        if (totalFrames < 0) return -1;
        if (!pkg.equals(lastSummaryPkg) || lastSummaryFrames < 0
                || totalFrames < lastSummaryFrames) {
            lastSummaryPkg = pkg;
            lastSummaryFrames = totalFrames;
            lastSummaryAtMs = nowMs;
            return -1;
        }
        long dtMs = nowMs - lastSummaryAtMs;
        long df = totalFrames - lastSummaryFrames;
        lastSummaryFrames = totalFrames;
        lastSummaryAtMs = nowMs;
        if (dtMs < 300 || dtMs > 10000) return -1;
        int fps = (int) Math.round(df * 1000.0 / dtMs);
        return (fps >= 0 && fps <= 300) ? fps : -1;
    }

    /** First --list line mentioning the package, cleaned for --latency. */
    public static String pickLayerName(String listOut, String pkg) {
        if (listOut == null || pkg == null) return null;
        for (String raw : listOut.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || !line.contains(pkg)) continue;
            // layer names may carry decorations; reject shell-dangerous
            if (line.contains("\"") || line.contains("$")
                    || line.contains("`") || line.contains("\\")) continue;
            return line;
        }
        return null;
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
                // preferred first; builds that rename/drop
                // FrameCompleted still expose a monotonic timestamp
                String[] wanted = {"FrameCompleted", "SwapBuffers",
                        "IssueDrawCommandsStart", "SyncQueued",
                        "IntendedVsync"};
                for (String w : wanted) {
                    for (int i = 0; i < cols.length; i++) {
                        if (cols[i].trim().equals(w)) { col = i; break; }
                    }
                    if (col >= 0) break;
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
