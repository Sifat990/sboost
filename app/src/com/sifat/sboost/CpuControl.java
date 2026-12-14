package com.sifat.sboost;

import java.util.ArrayList;
import java.util.List;

/** CPU frequency/governor control (v0.2.0).
 *  SAFETY: values are only ever chosen from the kernel's own
 *  scaling_available_frequencies / scaling_available_governors and
 *  clamped to cpuinfo_min/max_freq. "Overclock mode" is a max-
 *  performance lock at the kernel maximum - a locked kernel cannot
 *  be pushed beyond its stock maximum, and SBoost never tries.
 *  Thermal protection is never touched; the watcher auto-restores
 *  stock at battery >=45C (see common.sh sb_cpu_apply). */
public final class CpuControl {

    public static final class Policy {
        public String name = "";          // policy0, policy4, ...
        public String relatedCpus = "";
        public long cpuinfoMin, cpuinfoMax;
        public long curMin, curMax, curFreq;
        public String governor = "";
        public final List<Long> freqs = new ArrayList<>();
        public final List<String> governors = new ArrayList<>();
    }

    private CpuControl() {}

    public static String formatKhz(long khz) {
        if (khz <= 0) return "—";
        if (khz >= 1000000) {
            return String.format(java.util.Locale.ROOT, "%.2f GHz", khz / 1000000.0);
        }
        return (khz / 1000) + " MHz";
    }

    /** Blocking read of every cpufreq policy via su. */
    public static List<Policy> fetchBlocking() {
        List<Policy> out = new ArrayList<>();
        String cmd = "for p in /sys/devices/system/cpu/cpufreq/policy*; do "
                + "[ -d \"$p\" ] || continue; "
                + "echo \"POLICY ${p##*/}\"; "
                + "echo \"related=$(cat $p/related_cpus 2>/dev/null)\"; "
                + "echo \"cpuinfo_min=$(cat $p/cpuinfo_min_freq 2>/dev/null)\"; "
                + "echo \"cpuinfo_max=$(cat $p/cpuinfo_max_freq 2>/dev/null)\"; "
                + "echo \"scaling_min=$(cat $p/scaling_min_freq 2>/dev/null)\"; "
                + "echo \"scaling_max=$(cat $p/scaling_max_freq 2>/dev/null)\"; "
                + "echo \"scaling_cur=$(cat $p/scaling_cur_freq 2>/dev/null)\"; "
                + "echo \"governor=$(cat $p/scaling_governor 2>/dev/null)\"; "
                + "echo \"freqs=$(cat $p/scaling_available_frequencies 2>/dev/null)\"; "
                + "echo \"governors=$(cat $p/scaling_available_governors 2>/dev/null)\"; "
                + "echo END; done";
        RootShell.Result r = RootShell.run(cmd);
        Policy cur = null;
        for (String line : r.output.split("\n")) {
            line = line.trim();
            if (line.startsWith("POLICY ")) {
                cur = new Policy();
                cur.name = line.substring(7).trim();
            } else if (cur == null) {
                continue;
            } else if (line.equals("END")) {
                if (cur.cpuinfoMax > 0 && !cur.freqs.isEmpty()) out.add(cur);
                cur = null;
            } else {
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                String k = line.substring(0, eq);
                String v = line.substring(eq + 1).trim();
                try {
                    switch (k) {
                        case "related": cur.relatedCpus = v; break;
                        case "cpuinfo_min": cur.cpuinfoMin = Long.parseLong(v); break;
                        case "cpuinfo_max": cur.cpuinfoMax = Long.parseLong(v); break;
                        case "scaling_min": cur.curMin = Long.parseLong(v); break;
                        case "scaling_max": cur.curMax = Long.parseLong(v); break;
                        case "scaling_cur": cur.curFreq = Long.parseLong(v); break;
                        case "governor": cur.governor = v; break;
                        case "freqs":
                            for (String f : v.split("\\s+")) {
                                if (!f.isEmpty()) cur.freqs.add(Long.parseLong(f));
                            }
                            java.util.Collections.sort(cur.freqs);
                            break;
                        case "governors":
                            for (String g : v.split("\\s+")) {
                                if (!g.isEmpty()) cur.governors.add(g);
                            }
                            break;
                    }
                } catch (NumberFormatException ignored) {}
            }
        }
        return out;
    }

    /** Clamp a chosen frequency to kernel limits + available steps. */
    public static long clampFreq(Policy p, long want) {
        long best = -1;
        for (long f : p.freqs) {
            if (f < p.cpuinfoMin || f > p.cpuinfoMax) continue;
            if (f <= want && f > best) best = f;
        }
        if (best < 0) {
            for (long f : p.freqs) {
                if (f >= p.cpuinfoMin && f <= p.cpuinfoMax
                        && (best < 0 || f < best)) best = f;
            }
        }
        return best;
    }

    /** Apply config choices now (watcher also enforces + thermal guard).
     *  Only validated policy names / numbers / governor names from the
     *  kernel lists are interpolated into the shell command. */
    public static boolean applyBlocking(SBoostConfig cfg, List<Policy> policies) {
        StringBuilder sb = new StringBuilder();
        for (Policy p : policies) {
            if (!p.name.matches("policy[0-9]+")) continue;
            String base = "/sys/devices/system/cpu/cpufreq/" + p.name;
            long wantMin, wantMax;
            String wantGov;
            if (cfg.cpuOverclock) {
                wantMin = wantMax = clampFreq(p, p.cpuinfoMax);
                wantGov = p.governors.contains("performance") ? "performance"
                        : (p.governors.contains("schedutil") ? "schedutil" : p.governor);
            } else if (cfg.cpuControl) {
                Long mn = cfg.cpuMinKhz.get(p.name);
                Long mx = cfg.cpuMaxKhz.get(p.name);
                wantMin = clampFreq(p, mn != null ? mn : p.cpuinfoMin);
                wantMax = clampFreq(p, mx != null ? mx : p.cpuinfoMax);
                if (wantMin > wantMax) wantMin = wantMax;
                String g = cfg.cpuGovernor.get(p.name);
                wantGov = (g != null && p.governors.contains(g)) ? g : p.governor;
            } else {
                continue;
            }
            if (wantMin <= 0 || wantMax <= 0) continue;
            // widen first, then narrow, so min<=max always holds
            sb.append("echo ").append(p.cpuinfoMax).append(" > ").append(base).append("/scaling_max_freq 2>/dev/null; ");
            sb.append("echo ").append(wantMin).append(" > ").append(base).append("/scaling_min_freq 2>/dev/null; ");
            sb.append("echo ").append(wantMax).append(" > ").append(base).append("/scaling_max_freq 2>/dev/null; ");
            if (wantGov != null && wantGov.matches("[a-zA-Z0-9_-]+")) {
                sb.append("echo ").append(wantGov).append(" > ").append(base).append("/scaling_governor 2>/dev/null; ");
            }
        }
        if (sb.length() == 0) return false;
        sb.append("echo CPU_APPLIED");
        RootShell.Result r = RootShell.run(sb.toString());
        return r.ok() && r.output.contains("CPU_APPLIED");
    }

    /** Restore stock: cpuinfo min/max + schedutil (or first governor). */
    public static boolean restoreStockBlocking(List<Policy> policies) {
        StringBuilder sb = new StringBuilder();
        for (Policy p : policies) {
            if (!p.name.matches("policy[0-9]+")) continue;
            String base = "/sys/devices/system/cpu/cpufreq/" + p.name;
            sb.append("echo ").append(p.cpuinfoMax).append(" > ").append(base).append("/scaling_max_freq 2>/dev/null; ");
            sb.append("echo ").append(p.cpuinfoMin).append(" > ").append(base).append("/scaling_min_freq 2>/dev/null; ");
            String gov = p.governors.contains("schedutil") ? "schedutil"
                    : (p.governors.isEmpty() ? "" : p.governors.get(0));
            if (!gov.isEmpty() && gov.matches("[a-zA-Z0-9_-]+")) {
                sb.append("echo ").append(gov).append(" > ").append(base).append("/scaling_governor 2>/dev/null; ");
            }
        }
        if (sb.length() == 0) return false;
        sb.append("echo CPU_STOCK");
        RootShell.Result r = RootShell.run(sb.toString());
        return r.ok() && r.output.contains("CPU_STOCK");
    }

    private static long readLongFile(java.io.File f) {
        try {
            java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.FileReader(f));
            String line = br.readLine();
            br.close();
            return line == null ? 0 : Long.parseLong(line.trim());
        } catch (Exception e) { return 0; }
    }

    /** Lightweight live read for the 1s indicator: current/max/kernel-max
     *  per policy. Tries direct sysfs reads first (no su spawn), falls
     *  back to one root cat loop. Blocking; background thread only. */
    public static List<Policy> fetchLiveBlocking() {
        List<Policy> out = new ArrayList<>();
        java.io.File base = new java.io.File("/sys/devices/system/cpu/cpufreq");
        java.io.File[] dirs = base.listFiles();
        if (dirs != null) {
            java.util.Arrays.sort(dirs);
            for (java.io.File d : dirs) {
                if (!d.getName().matches("policy[0-9]+")) continue;
                Policy pol = new Policy();
                pol.name = d.getName();
                pol.cpuinfoMax = readLongFile(new java.io.File(d, "cpuinfo_max_freq"));
                pol.curMax = readLongFile(new java.io.File(d, "scaling_max_freq"));
                pol.curFreq = readLongFile(new java.io.File(d, "scaling_cur_freq"));
                if (pol.cpuinfoMax > 0) out.add(pol);
            }
        }
        if (!out.isEmpty()) return out;
        String cmd = "for p in /sys/devices/system/cpu/cpufreq/policy*; do "
                + "[ -d \"$p\" ] || continue; "
                + "echo \"${p##*/} $(cat $p/scaling_cur_freq 2>/dev/null) "
                + "$(cat $p/scaling_max_freq 2>/dev/null) "
                + "$(cat $p/cpuinfo_max_freq 2>/dev/null)\"; done";
        RootShell.Result r = RootShell.run(cmd, 5000);
        for (String line : r.output.split("\n")) {
            String[] parts = line.trim().split("\\s+");
            if (parts.length != 4 || !parts[0].matches("policy[0-9]+")) continue;
            try {
                Policy pol = new Policy();
                pol.name = parts[0];
                pol.curFreq = Long.parseLong(parts[1]);
                pol.curMax = Long.parseLong(parts[2]);
                pol.cpuinfoMax = Long.parseLong(parts[3]);
                if (pol.cpuinfoMax > 0) out.add(pol);
            } catch (NumberFormatException ignored) {}
        }
        return out;
    }
}
