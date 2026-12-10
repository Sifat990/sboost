package com.sifat.sboost;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Running-process listing via root /proc scan (used by the Background
 * apps screen and the long-running background alert).
 *
 * Shell output format, one line per process plus an uptime trailer:
 *   <package> <starttime_jiffies> <rss_kb>
 *   UPTIME <seconds>
 * starttime is /proc/<pid>/stat field 22 (jiffies since boot, HZ=100
 * on Android). Runtime = uptime - starttime/100.
 * Pure parsing is unit-tested in tests/.
 */
public final class ProcList {

    public static final String SHELL_SNIPPET =
            "for d in /proc/[0-9]*; do "
            + "c=$(tr '\\0' ' ' < $d/cmdline 2>/dev/null | cut -d' ' -f1 | cut -d: -f1); "
            + "case \"$c\" in *.*) ;; *) continue ;; esac; "
            + "st=$(awk '{print $22}' $d/stat 2>/dev/null); "
            + "rss=$(awk '/^VmRSS:/{print $2}' $d/status 2>/dev/null); "
            + "[ -n \"$st\" ] && echo \"$c $st ${rss:-0}\"; "
            + "done; echo UPTIME $(cut -d' ' -f1 /proc/uptime 2>/dev/null)";

    public static final class Entry {
        public String pkg;
        public long startJiffies;
        public long rssKb;
        public long runtimeSec; // filled by parse()
    }

    public static final class Result {
        public final List<Entry> entries = new ArrayList<>();
        public long uptimeSec = -1;
    }

    private ProcList() {}

    /** Blocking root fetch. Call from a background thread. */
    public static Result fetchBlocking() {
        RootShell.Result r = RootShell.run(SHELL_SNIPPET, 20000);
        return parse(r.output);
    }

    /**
     * Parse snippet output. Multiple processes of one package merge into
     * a single entry: earliest start (longest runtime), summed RSS.
     */
    public static Result parse(String out) {
        Result res = new Result();
        if (out == null) return res;
        Map<String, Entry> byPkg = new LinkedHashMap<>();
        for (String raw : out.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("UPTIME ")) {
                try {
                    res.uptimeSec = (long) Double.parseDouble(
                            line.substring(7).trim());
                } catch (NumberFormatException ignored) {
                }
                continue;
            }
            String[] f = line.split("\\s+");
            if (f.length < 3) continue;
            String pkg = f[0];
            if (!SBoostConfig.isValidPackage(pkg)) continue;
            long start, rss;
            try {
                start = Long.parseLong(f[1]);
                rss = Long.parseLong(f[2]);
            } catch (NumberFormatException e) {
                continue;
            }
            if (start < 0 || rss < 0) continue;
            Entry e = byPkg.get(pkg);
            if (e == null) {
                e = new Entry();
                e.pkg = pkg;
                e.startJiffies = start;
                e.rssKb = rss;
                byPkg.put(pkg, e);
            } else {
                if (start < e.startJiffies) e.startJiffies = start;
                e.rssKb += rss;
            }
        }
        for (Entry e : byPkg.values()) {
            if (res.uptimeSec >= 0) {
                long rt = res.uptimeSec - e.startJiffies / 100;
                e.runtimeSec = Math.max(0, rt);
            }
            res.entries.add(e);
        }
        return res;
    }

    /** "2h 15m" / "45m" / "30s" */
    public static String formatRuntime(long sec) {
        if (sec < 60) return sec + "s";
        long m = sec / 60;
        if (m < 60) return m + "m";
        return (m / 60) + "h " + (m % 60) + "m";
    }
}
