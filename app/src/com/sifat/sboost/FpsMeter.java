package com.sifat.sboost;

import java.util.ArrayList;
import java.util.List;

/**
 * Live FPS measurement for the foreground app.
 *
 * Sources, in order (v0.1.7 - his MistOS build returned nothing from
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

    /** Per-attempt diagnostics for the log (v0.1.7). */
    public static volatile String lastDiagnostics = "";
    public static volatile String lastForeground = "";

    private static void diag(StringBuilder sb, String s) {
        if (sb.length() > 0) sb.append(' ');
        sb.append(s);
    }

    /** Parse foreground package from dumpsys activity/window output. */
    public static String parseForeground(String out) {
        if (out == null) return "";
        java.util.regex.Pattern[] pats = {
            java.util.regex.Pattern.compile(
                "topResumedActivity=ActivityRecord\\{[^}]*? ([a-zA-Z][\\w.]*)/"),
            java.util.regex.Pattern.compile(
                "mResumedActivity: ActivityRecord\\{[^}]*? ([a-zA-Z][\\w.]*)/"),
            java.util.regex.Pattern.compile(
                "ResumedActivity: ActivityRecord\\{[^}]*? ([a-zA-Z][\\w.]*)/"),
            java.util.regex.Pattern.compile(
                "mCurrentFocus=Window\\{[^}]*? ([a-zA-Z][\\w.]*)/"),
            java.util.regex.Pattern.compile(
                "mFocusedApp=ActivityRecord\\{[^}]*? ([a-zA-Z][\\w.]*)/"),
            java.util.regex.Pattern.compile(
                "ACTIVITY ([a-zA-Z][\\w.]*)/"),
        };
        for (java.util.regex.Pattern pat : pats) {
            java.util.regex.Matcher m = pat.matcher(out);
            if (m.find() && SBoostConfig.isValidPackage(m.group(1))) {
                return m.group(1);
            }
        }
        return "";
    }

    /**
     * Resolve the real foreground package via root. This was the
     * prime FPS bug: in Always Performance the watcher never wrote
     * foreground= to state.conf, so FPS queries targeted nothing.
     */
    public static String resolveForegroundBlocking(StringBuilder diag) {
        String cmd =
            "for cg in /dev/cpuctl/top-app/cgroup.procs "
            + "/sys/fs/cgroup/top-app/cgroup.procs "
            + "/dev/stune/top-app/cgroup.procs; do "
            + "if [ -f \"$cg\" ]; then pid=$(head -n1 \"$cg\"); "
            + "tr '\\0' ' ' < /proc/$pid/cmdline 2>/dev/null | cut -d' ' -f1; "
            + "break; fi; done; echo ---ACT---; "
            + "dumpsys activity activities 2>/dev/null | grep -m2 -E "
            + "'topResumedActivity|mResumedActivity|ResumedActivity'; "
            + "echo ---WIN---; "
            + "dumpsys window windows 2>/dev/null | grep -m2 -E "
            + "'mCurrentFocus|mFocusedApp'";
        RootShell.Result r = RootShell.run(cmd, 8000);
        if (!r.ok() && r.output.isEmpty()) {
            diag(diag, "fg=resolve-failed");
            return "";
        }
        // cgroup cmdline is the first line, may carry :process suffix
        for (String raw : r.output.split("\n")) {
            String line = raw.trim();
            if (line.equals("---ACT---")) break;
            String pkg = line.split(":")[0].trim();
            if (SBoostConfig.isValidPackage(pkg)) {
                diag(diag, "fg=cgroup:" + pkg);
                return pkg;
            }
        }
        String pkg = parseForeground(r.output);
        diag(diag, pkg.isEmpty() ? "fg=unresolved" : "fg=dumpsys:" + pkg);
        return pkg;
    }

    /** Candidate SurfaceFlinger layers for a package, best first. */
    public static java.util.List<String> pickLayers(String listOut, String pkg) {
        java.util.List<String> out = new ArrayList<>();
        if (listOut == null || pkg == null) return out;
        for (String raw : listOut.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || !line.contains(pkg)) continue;
            if (line.contains("\"") || line.contains("$")
                    || line.contains("`") || line.contains("\\")
                    || line.contains(";")) continue;
            // SurfaceView (game render surface) first
            if (line.startsWith("SurfaceView")) out.add(0, line);
            else out.add(line);
            if (out.size() >= 4) break;
        }
        return out;
    }

    /** Parse a plain integer FPS node value, -1 if implausible. */
    public static int parseFpsNode(String out) {
        if (out == null) return -1;
        for (String raw : out.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            try {
                double v = Double.parseDouble(line.split("\\s+")[0]);
                int fps = (int) Math.round(v);
                return (fps >= 0 && fps <= 300) ? fps : -1;
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        return -1;
    }

    // rolling-average smoothing state (per foreground package)
    private static String smoothPkg = "";
    private static final java.util.ArrayDeque<Integer> smoothWindow =
            new java.util.ArrayDeque<>();

    /** Pure: average of the window, -1 when empty. */
    public static int rollingAverage(java.util.List<Integer> values) {
        if (values == null || values.isEmpty()) return -1;
        long sum = 0;
        for (int v : values) sum += v;
        return (int) Math.round(sum / (double) values.size());
    }

    /**
     * Plausibility gate. When the foreground app is expected to be
     * actively rendering (a game), 0/1 FPS is a broken source, not a
     * measurement - reject it and try the next source instead of
     * showing a false 0 in the overlay (Clash of Clans evidence).
     */
    public static boolean isPlausible(int fps, boolean expectActive) {
        if (fps < 0 || fps > 300) return false;
        if (expectActive && fps <= 2) return false;
        return true;
    }

    private static synchronized int smooth(String pkg, int fps) {
        if (fps < 0) return fps;
        if (!pkg.equals(smoothPkg)) {
            smoothPkg = pkg;
            smoothWindow.clear();
        }
        smoothWindow.addLast(fps);
        while (smoothWindow.size() > 3) smoothWindow.removeFirst();
        return rollingAverage(new ArrayList<>(smoothWindow));
    }

    /** Blocking root fetch. Call from a background thread. -1 = unavailable. */
    public static int fetchBlocking(String foregroundPkg) {
        return fetchBlocking(foregroundPkg, false);
    }

    /**
     * @param expectActive true when a game is foreground: implausible
     *        0/1 FPS readings are rejected source-by-source and the
     *        result is rolling-average smoothed.
     */
    public static int fetchBlocking(String foregroundPkg,
                                    boolean expectActive) {
        StringBuilder diag = new StringBuilder();
        String fg = foregroundPkg;
        boolean usable = fg != null && SBoostConfig.isValidPackage(fg)
                && !"com.sifat.sboost".equals(fg);
        if (!usable) {
            fg = resolveForegroundBlocking(diag);
            usable = SBoostConfig.isValidPackage(fg)
                    && !"com.sifat.sboost".equals(fg);
        } else {
            diag(diag, "fg=given:" + fg);
        }
        lastForeground = fg == null ? "" : fg;
        if (usable && expectActive) {
            // Games render to a SurfaceView: SurfaceFlinger layer
            // latency is the truthful source there; gfxinfo framestats
            // of the game activity reported 0/1 on device.
            int sf = fetchSurfaceFlingerLayers(fg, diag);
            if (isPlausible(sf, true)) {
                lastSource = "sf-layer-latency";
                lastDiagnostics = diag.toString();
                return smooth(fg, sf);
            }
        }
        if (usable) {
            RootShell.Result r = RootShell.run(
                    "dumpsys gfxinfo " + fg + " framestats 2>/dev/null",
                    6000);
            int fps = r.ok() ? parseFramestats(r.output, System.nanoTime()) : -1;
            diag(diag, "framestats=" + fps + "(exit" + r.exitCode
                    + ",len" + r.output.length() + ")");
            if (isPlausible(fps, expectActive) && fps > 0) {
                lastSource = "gfxinfo-framestats";
                lastDiagnostics = diag.toString();
                return smooth(fg, fps);
            }
            // summary delta (also covers framestats==0 static screens:
            // keep trying other sources instead of reporting 0)
            RootShell.Result s = RootShell.run(
                    "dumpsys gfxinfo " + fg + " 2>/dev/null"
                    + " | grep -m1 'Total frames rendered'", 6000);
            long total = s.ok() ? parseTotalFrames(s.output) : -1;
            int sfps = summaryDeltaFps(fg, total,
                    System.currentTimeMillis());
            diag(diag, "summary=" + sfps + "(total" + total + ")");
            if (isPlausible(sfps, expectActive) && sfps > 0) {
                lastSource = "gfxinfo-summary";
                lastDiagnostics = diag.toString();
                return smooth(fg, sfps);
            }
            int lfps = fetchSurfaceFlingerLayers(fg, diag);
            if (isPlausible(lfps, expectActive) && lfps > 0) {
                lastSource = "sf-layer-latency";
                lastDiagnostics = diag.toString();
                return smooth(fg, lfps);
            }
            if (fps == 0 && !expectActive) { // genuinely static foreground screen
                lastSource = "gfxinfo-framestats";
                lastDiagnostics = diag.toString();
                return 0;
            }
        }
        // DRM fps nodes (some vendor kernels expose current fps)
        RootShell.Result d = RootShell.run(
                "for n in /sys/class/drm/card0-DSI-1/fps "
                + "/sys/class/drm/card0/fps /sys/kernel/debug/dri/0/fps; do "
                + "[ -f \"$n\" ] && cat \"$n\" 2>/dev/null && break; done",
                4000);
        int dfps = d.ok() ? parseFpsNode(d.output) : -1;
        diag(diag, "drm=" + dfps);
        if (dfps > 0) {
            lastSource = "drm-node";
            lastDiagnostics = diag.toString();
            return dfps;
        }
        RootShell.Result r = RootShell.run(
                "dumpsys SurfaceFlinger --latency 2>/dev/null | head -90", 6000);
        int fps = r.ok() ? parseSurfaceFlingerLatency(r.output) : -1;
        diag(diag, "sf-bare=" + fps);
        if (fps > 0) {
            lastSource = "sf-latency";
            lastDiagnostics = diag.toString();
            return fps;
        }
        lastSource = "none";
        lastDiagnostics = diag.toString();
        return -1;
    }

    /** SurfaceFlinger --latency over candidate layers, best first. */
    private static int fetchSurfaceFlingerLayers(String fg,
                                                 StringBuilder diag) {
        RootShell.Result l = RootShell.run(
                "dumpsys SurfaceFlinger --list 2>/dev/null", 6000);
        java.util.List<String> layers = l.ok()
                ? pickLayers(l.output, fg) : new ArrayList<String>();
        diag(diag, "layers=" + layers.size());
        for (String layer : layers) {
            RootShell.Result lr = RootShell.run(
                    "dumpsys SurfaceFlinger --latency \""
                    + layer + "\" 2>/dev/null | head -90", 6000);
            int lfps = lr.ok()
                    ? parseSurfaceFlingerLatency(lr.output) : -1;
            diag(diag, "sf-layer=" + lfps);
            if (lfps > 2) return lfps;
        }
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
                if (present <= 0 || present > 9_000_000_000_000_000L) continue;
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
