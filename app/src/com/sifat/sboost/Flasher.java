package com.sifat.sboost;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Partition flasher engine (ported from Sifat's standalone Flasher app,
 * hardened): flash .img files to any detected partition via root
 * chunked dd with progress, automatic backup first, read-back verify.
 * ROM zips are only verified here (device assertion) - installing a ROM
 * zip still happens in recovery, never faked from running Android.
 *
 * Safety: COMMON_PARTITIONS are shown first; every other detected
 * partition is "advanced/dangerous" and the UI requires typed-name
 * confirmation before writing it. Partition names are validated
 * against a strict pattern before reaching any root command, and
 * file names are sanitized.
 */
public final class Flasher {

    public static final String[] COMMON_PARTITIONS = {
            "recovery", "init_boot", "boot", "vendor_boot", "dtbo",
            "vbmeta", "vbmeta_system", "vbmeta_vendor"
    };
    /** Back-compat alias: the old fixed safe list is now the common group. */
    public static final String[] SAFE_PARTITIONS = COMMON_PARTITIONS;
    public static final String BACKUP_DIR = "/sdcard/Download/SBoost/Backup";
    public static final String ROMS_DIR = "/sdcard/Download/SBoost/ROMs";
    private static final long CHUNK = 8L * 1024 * 1024;
    public static final long MAX_IMG_BYTES = 512L * 1024 * 1024;

    public interface Progress {
        void onProgress(String phase, long done, long total);
        void onLog(String line);
    }

    public static final class Partition {
        public String name;       // e.g. recovery
        public String slot = "";  // _a / _b / ""
        public String node;       // /dev/block/by-name/recovery_a
        public long sizeBytes = -1;
        public boolean common;
        public String display() { return name + slot; }
    }

    // Slot selection modes (v0.3.7): which slot(s) a flash targets.
    public static final int SLOT_CURRENT = 0;
    public static final int SLOT_A = 1;
    public static final int SLOT_B = 2;
    public static final int SLOT_BOTH = 3;

    public static final class Device {
        public String slot = "";
        /** One entry per base name (current-slot node preferred). */
        public final List<Partition> partitions = new ArrayList<>();
        /** Every detected node grouped by base name (for A/B choice). */
        public final java.util.Map<String, List<Partition>> variants =
                new java.util.LinkedHashMap<>();
        public Partition find(String name) {
            for (Partition p : partitions) if (p.name.equals(name)) return p;
            return null;
        }
        public List<Partition> variantsOf(String name) {
            List<Partition> v = variants.get(name);
            return v == null ? new ArrayList<Partition>() : v;
        }
        /** True when this partition exists as _a and/or _b. */
        public boolean isSlotted(String name) {
            for (Partition p : variantsOf(name)) {
                if (!p.slot.isEmpty()) return true;
            }
            return false;
        }
    }

    /**
     * Resolve slot mode to exact target partitions, A before B.
     * Non-slotted partition: always its single node. Requested slot
     * missing on device: empty list (caller must block).
     */
    public static List<Partition> resolveTargets(Device dev, String name,
            int slotMode) {
        List<Partition> out = new ArrayList<>();
        if (dev == null || name == null) return out;
        List<Partition> vars = dev.variantsOf(name);
        if (vars.isEmpty()) {
            Partition single = dev.find(name);
            if (single != null) out.add(single);
            return out;
        }
        if (!dev.isSlotted(name)) {
            out.add(vars.get(0));
            return out;
        }
        Partition a = null, b = null, cur = dev.find(name);
        for (Partition p : vars) {
            if ("_a".equals(p.slot)) a = p;
            if ("_b".equals(p.slot)) b = p;
        }
        switch (slotMode) {
            case SLOT_A:
                if (a != null) out.add(a);
                break;
            case SLOT_B:
                if (b != null) out.add(b);
                break;
            case SLOT_BOTH:
                if (a != null) out.add(a);
                if (b != null) out.add(b);
                break;
            case SLOT_CURRENT:
            default:
                if (cur != null) out.add(cur);
                break;
        }
        return out;
    }

    /** "recovery_a + recovery_b" for dialogs/logs. */
    public static String targetNames(List<Partition> targets) {
        StringBuilder sb = new StringBuilder();
        if (targets != null) {
            for (Partition p : targets) {
                if (sb.length() > 0) sb.append(" + ");
                sb.append(p.display());
            }
        }
        return sb.toString();
    }

    private Flasher() {}

    public static boolean isCommonPartition(String name) {
        if (name == null) return false;
        for (String p : COMMON_PARTITIONS) if (p.equals(name)) return true;
        return false;
    }

    /** Old name kept: now means "in the common group". */
    public static boolean isSafePartition(String name) {
        return isCommonPartition(name);
    }

    /** Anything outside the common group needs typed confirmation. */
    public static boolean isDangerousPartition(String name) {
        return name != null && !isCommonPartition(name);
    }

    /** Strict partition-name validation before any root command. */
    public static boolean isValidPartitionName(String name) {
        return name != null && name.length() >= 1 && name.length() <= 64
                && name.matches("[A-Za-z0-9][A-Za-z0-9_.-]*")
                && !name.contains("..");
    }

    /** Catalog file kind -> partition it flashes to, or null. */
    public static String partitionForKind(String kind) {
        if (kind == null) return null;
        switch (kind.toLowerCase(Locale.ROOT)) {
            case "recovery": return "recovery";
            case "init_boot": return "init_boot";
            case "boot": return "boot";
            case "vendor_boot": return "vendor_boot";
            case "dtbo": return "dtbo";
            case "vbmeta": case "vbmeta_system": case "vbmeta_vendor":
                return "vbmeta";
            default: return null;
        }
    }

    /** Blocking root probe: slot + ALL partitions under by-name + sizes. */
    public static Device detectBlocking() {
        String cmd = "echo SLOT=$(getprop ro.boot.slot_suffix); "
                + "for n in $(ls /dev/block/by-name 2>/dev/null); do "
                + "echo PART=$n:$(blockdev --getsize64 "
                + "/dev/block/by-name/$n 2>/dev/null); done";
        RootShell.Result r = RootShell.run(cmd, 60000);
        if (!r.ok()) return new Device();
        return parseDeviceOutput(r.output);
    }

    /**
     * Parse SLOT=/PART=name:size lines. Slot-aware dedupe: for a base
     * name present as _a/_b (and maybe unslotted), keep the current
     * slot's node; if current slot unknown keep unslotted, else _a.
     * Result order: common group (COMMON_PARTITIONS order), then all
     * other partitions alphabetically.
     */
    public static Device parseDeviceOutput(String output) {
        Device d = new Device();
        if (output == null) return d;
        for (String line : output.split("\n")) {
            line = line.trim();
            if (line.startsWith("SLOT=")) d.slot = line.substring(5).trim();
        }
        java.util.Map<String, Partition> byBase =
                new java.util.LinkedHashMap<>();
        for (String line : output.split("\n")) {
            line = line.trim();
            if (!line.startsWith("PART=")) continue;
            String body = line.substring(5);
            int colon = body.lastIndexOf(':');
            if (colon <= 0) continue;
            String node = body.substring(0, colon).trim();
            long size = -1;
            try { size = Long.parseLong(body.substring(colon + 1).trim()); }
            catch (Exception ignored) {}
            if (!isValidPartitionName(node)) continue;
            String base = node;
            String slot = "";
            if (node.endsWith("_a") || node.endsWith("_b")) {
                base = node.substring(0, node.length() - 2);
                slot = node.substring(node.length() - 2);
            }
            if (!isValidPartitionName(base)) continue;
            Partition p = new Partition();
            p.name = base;
            p.slot = slot;
            p.node = "/dev/block/by-name/" + node;
            p.sizeBytes = size;
            p.common = isCommonPartition(base);
            List<Partition> vars = d.variants.get(base);
            if (vars == null) {
                vars = new ArrayList<>();
                d.variants.put(base, vars);
            }
            boolean dup = false;
            for (Partition q : vars) if (q.slot.equals(slot)) dup = true;
            if (!dup) vars.add(p);
            Partition existing = byBase.get(base);
            if (existing == null || slotRank(slot, d.slot)
                    < slotRank(existing.slot, d.slot)) {
                byBase.put(base, p);
            }
        }
        for (String name : COMMON_PARTITIONS) {
            Partition p = byBase.remove(name);
            if (p != null) d.partitions.add(p);
        }
        List<Partition> rest = new ArrayList<>(byBase.values());
        java.util.Collections.sort(rest, new java.util.Comparator<Partition>() {
            @Override public int compare(Partition a, Partition b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        d.partitions.addAll(rest);
        return d;
    }

    private static int slotRank(String slot, String current) {
        if (current != null && !current.isEmpty() && slot.equals(current)) {
            return 0;
        }
        if (slot.isEmpty()) return 1;
        if ("_a".equals(slot)) return 2;
        return 3;
    }

    public static List<Partition> commonPartitions(Device d) {
        List<Partition> out = new ArrayList<>();
        for (Partition p : d.partitions) if (p.common) out.add(p);
        return out;
    }

    public static List<Partition> advancedPartitions(Device d) {
        List<Partition> out = new ArrayList<>();
        for (Partition p : d.partitions) if (!p.common) out.add(p);
        return out;
    }

    /** Free bytes on the backup storage (/sdcard), or -1 if unknown. */
    public static long freeBackupSpaceBlocking() {
        RootShell.Result r = RootShell.run(
                "df -k /sdcard 2>/dev/null | tail -n 1", 20000);
        if (!r.ok()) return -1;
        return parseDfFreeBytes(r.output);
    }

    /** Parse one `df -k` data line: fs total used avail use% mount. */
    public static long parseDfFreeBytes(String line) {
        if (line == null) return -1;
        String[] f = line.trim().split("\\s+");
        if (f.length < 4) return -1;
        try {
            return Long.parseLong(f[3]) * 1024L;
        } catch (Exception e) {
            return -1;
        }
    }

    /**
     * Image magic sanity. Returns: boot / vendor_boot / dtbo / vbmeta /
     * unknown / bad (zip or html - definitely not a partition image).
     */
    public static String imgMagic(File f) {
        byte[] h = new byte[16];
        int n = 0;
        try {
            InputStream in = new FileInputStream(f);
            while (n < h.length) {
                int r = in.read(h, n, h.length - n);
                if (r < 0) break;
                n += r;
            }
            in.close();
        } catch (Exception e) {
            return "bad";
        }
        return imgMagicBytes(h, n);
    }

    public static String imgMagicBytes(byte[] h, int n) {
        if (n < 4) return "bad";
        String s8 = new String(h, 0, Math.min(n, 8),
                java.nio.charset.Charset.forName("US-ASCII"));
        if (s8.startsWith("ANDROID!")) return "boot";
        if (s8.startsWith("VNDRBOOT")) return "vendor_boot";
        if (s8.startsWith("AVB0")) return "vbmeta";
        if ((h[0] & 0xFF) == 0xD7 && (h[1] & 0xFF) == 0xB7
                && (h[2] & 0xFF) == 0xAB && (h[3] & 0xFF) == 0x1E) {
            return "dtbo";
        }
        if (h[0] == 'P' && h[1] == 'K') return "bad";       // zip
        if (h[0] == '<') return "bad";                        // html page
        return "unknown";
    }

    /** Expected magic family for a partition, for mismatch warnings. */
    public static String expectedMagic(String partition) {
        if (partition == null) return "unknown";
        switch (partition) {
            case "recovery": case "boot": case "init_boot": return "boot";
            case "vendor_boot": return "vendor_boot";
            case "dtbo": return "dtbo";
            case "vbmeta": case "vbmeta_system": case "vbmeta_vendor":
                return "vbmeta";
            default: return "unknown";
        }
    }

    public static String backupFileName(Partition p) {
        String ts = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT)
                .format(new Date());
        return p.display() + "_" + ts + ".img";
    }

    /** Parse partition name back out of a backup file name, or null.
     *  Format: <base>[_a|_b]_yyyyMMdd-HHmmss.img (any partition). */
    public static String partitionFromBackupName(String fileName) {
        if (fileName == null || !fileName.endsWith(".img")) return null;
        String stem = fileName.substring(0, fileName.length() - 4);
        Matcher m = Pattern.compile(
                "^(.+)_\\d{8}-\\d{6}$").matcher(stem);
        if (!m.matches()) return null;
        String base = m.group(1);
        if (base.endsWith("_a") || base.endsWith("_b")) {
            base = base.substring(0, base.length() - 2);
        }
        return isValidPartitionName(base) ? base : null;
    }

    /** Slot encoded in a backup file name: "_a"/"_b"/"" (or null). */
    public static String slotFromBackupName(String fileName) {
        if (partitionFromBackupName(fileName) == null) return null;
        String stem = fileName.substring(0, fileName.length() - 4);
        Matcher m = Pattern.compile("^(.+)_\\d{8}-\\d{6}$")
                .matcher(stem);
        if (!m.matches()) return null;
        String base = m.group(1);
        if (base.endsWith("_a")) return "_a";
        if (base.endsWith("_b")) return "_b";
        return "";
    }

    /** Blocking: list backup .img names in BACKUP_DIR (newest last). */
    public static List<String> listBackupsBlocking() {
        List<String> out = new ArrayList<>();
        RootShell.Result r = RootShell.run(
                "ls -1 " + BACKUP_DIR + " 2>/dev/null", 20000);
        if (!r.ok()) return out;
        for (String line : r.output.split("\n")) {
            String n = line.trim();
            if (n.endsWith(".img") && partitionFromBackupName(n) != null
                    && !RomCatalog.safeFileName(n).isEmpty()) {
                out.add(n);
            }
        }
        java.util.Collections.sort(out);
        return out;
    }

    /**
     * Chunked root copy with progress. src/dst are fixed or validated
     * paths (no quotes/spaces). Returns null on success, error text else.
     */
    static String chunkedCopy(String src, String dst, long totalBytes,
            String phase, Progress cb) {
        long done = 0;
        long chunkIndex = 0;
        while (done < totalBytes) {
            long remaining = totalBytes - done;
            long thisChunk = Math.min(CHUNK, remaining);
            // dd in 4K blocks; last partial block handled by count in bytes
            // via bs=1 for the tail is slow, so use bs=4096 + conv and a
            // final byte-exact fix-up only when needed.
            String cmd;
            if (thisChunk % 4096 == 0) {
                cmd = "dd if=" + src + " of=" + dst + " bs=4096"
                        + " skip=" + (done / 4096)
                        + " seek=" + (done / 4096)
                        + " count=" + (thisChunk / 4096)
                        + " conv=notrunc 2>/dev/null";
            } else {
                long full = thisChunk / 4096;
                cmd = "dd if=" + src + " of=" + dst + " bs=4096"
                        + " skip=" + (done / 4096)
                        + " seek=" + (done / 4096)
                        + " count=" + full + " conv=notrunc 2>/dev/null"
                        + " && dd if=" + src + " of=" + dst + " bs=1"
                        + " skip=" + (done + full * 4096)
                        + " seek=" + (done + full * 4096)
                        + " count=" + (thisChunk - full * 4096)
                        + " conv=notrunc 2>/dev/null";
            }
            RootShell.Result r = RootShell.run(cmd, 180000);
            if (!r.ok()) return "dd failed at byte " + done + " (" + phase + ")";
            done += thisChunk;
            chunkIndex++;
            if (cb != null) cb.onProgress(phase, done, totalBytes);
        }
        RootShell.run("sync", 30000);
        return null;
    }

    /**
     * Backup current partition to BACKUP_DIR. Returns backup path or
     * null on failure (caller must abort the flash).
     */
    public static String backupBlocking(Partition p, Progress cb) {
        if (p == null || p.sizeBytes <= 0) return null;
        String name = backupFileName(p);
        String dst = BACKUP_DIR + "/" + name;
        RootShell.Result mk = RootShell.run(
                "mkdir -p " + BACKUP_DIR + " && rm -f " + dst, 20000);
        if (!mk.ok()) return null;
        String err = chunkedCopy(p.node, dst, p.sizeBytes, "backup", cb);
        if (err != null) return null;
        RootShell.Result st = RootShell.run(
                "stat -c %s " + dst + " 2>/dev/null; chmod 644 " + dst, 20000);
        long got = -1;
        try {
            got = Long.parseLong(st.output.trim().split("\n")[0].trim());
        } catch (Exception ignored) {}
        if (got != p.sizeBytes) return null;
        if (cb != null) cb.onLog(dst);
        return dst;
    }

    public static String sha256File(File f) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            InputStream in = new FileInputStream(f);
            byte[] buf = new byte[1024 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) md.update(buf, 0, r);
            in.close();
            return hex(md.digest());
        } catch (Exception e) {
            return null;
        }
    }

    /** sha256 of the first sizeBytes of a partition node, via root. */
    public static String sha256PartitionHead(Partition p, long sizeBytes) {
        RootShell.Result r = RootShell.run(
                "head -c " + sizeBytes + " " + p.node
                        + " | sha256sum 2>/dev/null", 300000);
        if (!r.ok()) return null;
        String out = r.output.trim();
        int sp = out.indexOf(' ');
        String hash = sp > 0 ? out.substring(0, sp) : out;
        return hash.length() == 64 ? hash.toLowerCase(Locale.ROOT) : null;
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte v : b) sb.append(String.format(Locale.ROOT, "%02x", v));
        return sb.toString();
    }

    /**
     * Flash imgFile to partition. Caller must have done checks +
     * confirmation + backup. Returns null on success (incl. verify),
     * error text otherwise. srcPath must be a root-readable path with
     * no spaces/quotes (app staging file or validated download path).
     */
    public static String flashBlocking(File imgFile, String srcPath,
            Partition p, Progress cb) {
        long size = imgFile.length();
        if (size <= 0) return "empty file";
        if (p.sizeBytes > 0 && size > p.sizeBytes) {
            return "file bigger than partition";
        }
        String err = chunkedCopy(srcPath, p.node, size, "flash", cb);
        if (err != null) return err;
        if (cb != null) cb.onProgress("verify", 0, size);
        String want = sha256File(imgFile);
        String got = sha256PartitionHead(p, size);
        if (want == null || got == null) return "verify could not run";
        if (!want.equals(got)) return "verify mismatch";
        if (cb != null) cb.onProgress("verify", size, size);
        return null;
    }


    // ------------------------------------------ device verification
    // Best-effort: plain .img files often carry NO device name, so a
    // "verified" verdict is only given on positive evidence (codename
    // string present AND header matches current partition). Header
    // mismatch = blocked. No evidence = cannot verify (extra confirm).

    public static final class ImgHeader {
        public String kind = "unknown"; // boot/vendor_boot/dtbo/vbmeta/unknown/bad
        public int headerVersion = -1;
        public int pageSize = -1;
        public long kernelSize = -1;
        public long ramdiskSize = -1;
    }

    public static final class ImgVerdict {
        public String kind = "cannot"; // verified / cannot / mismatch
        public String detail = "";     // machine-readable reason code
    }

    private static int le32(byte[] b, int off) {
        if (off + 4 > b.length) return -1;
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8)
                | ((b[off + 2] & 0xFF) << 16) | ((b[off + 3] & 0xFF) << 24);
    }

    private static int be32(byte[] b, int off) {
        if (off + 4 > b.length) return -1;
        return ((b[off] & 0xFF) << 24) | ((b[off + 1] & 0xFF) << 16)
                | ((b[off + 2] & 0xFF) << 8) | (b[off + 3] & 0xFF);
    }

    /** Parse boot/vendor_boot/dtbo/vbmeta header fields. */
    public static ImgHeader parseImgHeader(byte[] h) {
        ImgHeader out = new ImgHeader();
        if (h == null || h.length < 16) { out.kind = "bad"; return out; }
        out.kind = imgMagicBytes(h, h.length);
        if ("boot".equals(out.kind)) {
            out.headerVersion = le32(h, 40);
            out.kernelSize = le32(h, 8) & 0xFFFFFFFFL;
            if (out.headerVersion >= 3) {
                out.pageSize = 4096; // fixed in boot header v3+
                out.ramdiskSize = le32(h, 12) & 0xFFFFFFFFL;
            } else {
                out.pageSize = le32(h, 36);
                out.ramdiskSize = le32(h, 16) & 0xFFFFFFFFL;
            }
        } else if ("vendor_boot".equals(out.kind)) {
            out.headerVersion = le32(h, 8);
            out.pageSize = le32(h, 12);
            out.ramdiskSize = le32(h, 24) & 0xFFFFFFFFL;
        } else if ("dtbo".equals(out.kind)) {
            out.headerVersion = be32(h, 8); // header size field
            out.pageSize = be32(h, 12);     // entry size field
        } else if ("vbmeta".equals(out.kind)) {
            out.headerVersion = be32(h, 4); // AVB major version
            out.pageSize = be32(h, 8);      // AVB minor version
        }
        return out;
    }

    /** True if the scanned bytes contain the warm codename. */
    public static boolean containsCodename(byte[] data) {
        if (data == null) return false;
        String text = new String(data,
                java.nio.charset.Charset.forName("US-ASCII"));
        return text.contains("warm_global") || text.contains("warm_in")
                || text.contains("/warm/") || text.contains(" warm ")
                || text.contains("device=warm")
                || text.contains("ro.product.device=warm");
    }

    /**
     * Classify an .img for a partition. head = first bytes of file
     * (up to 1MB for codename scan), currentHead = first bytes of the
     * current partition image (may be null), fileSize/partitionSize.
     */
    public static ImgVerdict classifyImg(byte[] head, byte[] currentHead,
            String partition, long fileSize, long partitionSize) {
        ImgVerdict v = new ImgVerdict();
        ImgHeader fh = parseImgHeader(head);
        if ("bad".equals(fh.kind)) {
            v.kind = "mismatch"; v.detail = "not-an-image"; return v;
        }
        if (partitionSize > 0 && fileSize > partitionSize) {
            v.kind = "mismatch"; v.detail = "too-big"; return v;
        }
        String expected = expectedMagic(partition);
        if (!"unknown".equals(expected) && !"unknown".equals(fh.kind)
                && !expected.equals(fh.kind)) {
            v.kind = "mismatch";
            v.detail = "type:" + fh.kind + "!=" + expected;
            return v;
        }
        ImgHeader ch = currentHead == null ? null
                : parseImgHeader(currentHead);
        boolean headerComparable = ch != null
                && !"unknown".equals(ch.kind) && !"bad".equals(ch.kind)
                && ch.kind.equals(fh.kind);
        if (headerComparable) {
            if (fh.headerVersion >= 0 && ch.headerVersion >= 0
                    && fh.headerVersion != ch.headerVersion) {
                v.kind = "mismatch";
                v.detail = "header-version:" + fh.headerVersion
                        + "!=" + ch.headerVersion;
                return v;
            }
            if (("boot".equals(fh.kind) || "vendor_boot".equals(fh.kind))
                    && fh.pageSize > 0 && ch.pageSize > 0
                    && fh.pageSize != ch.pageSize) {
                v.kind = "mismatch";
                v.detail = "page-size:" + fh.pageSize
                        + "!=" + ch.pageSize;
                return v;
            }
        }
        boolean codename = containsCodename(head);
        if (codename && headerComparable) {
            v.kind = "verified"; v.detail = "codename+header-match";
        } else if (codename) {
            v.kind = "verified"; v.detail = "codename";
        } else if (headerComparable) {
            v.kind = "cannot"; v.detail = "header-match-no-codename";
        } else {
            v.kind = "cannot"; v.detail = "no-device-info";
        }
        return v;
    }

    /** Read first maxBytes of a file (for header + codename scan). */
    public static byte[] readHead(File f, int maxBytes) {
        try {
            InputStream in = new FileInputStream(f);
            java.io.ByteArrayOutputStream b =
                    new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int r;
            while (b.size() < maxBytes
                    && (r = in.read(buf, 0,
                            Math.min(buf.length, maxBytes - b.size()))) > 0) {
                b.write(buf, 0, r);
            }
            in.close();
            return b.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    /** First bytes of current partition via root hex dump, or null. */
    public static byte[] readPartitionHeadBlocking(Partition p,
            int maxBytes) {
        if (p == null || !isValidPartitionName(p.name)) return null;
        RootShell.Result r = RootShell.run("head -c " + maxBytes + " "
                + p.node + " 2>/dev/null | od -An -tx1", 60000);
        if (!r.ok()) return null;
        return parseHexDump(r.output);
    }

    public static byte[] parseHexDump(String text) {
        if (text == null) return null;
        String[] toks = text.trim().split("\\s+");
        java.io.ByteArrayOutputStream b =
                new java.io.ByteArrayOutputStream();
        for (String t : toks) {
            if (t.length() != 2) continue;
            try {
                b.write(Integer.parseInt(t, 16));
            } catch (Exception ignored) {}
        }
        return b.size() == 0 ? null : b.toByteArray();
    }

    // ------------------------------------------------ ROM zip verify

    public static final class ZipVerdict {
        public String kind = "unknown"; // warm / other / unknown / notzip
        public String devices = "";     // device names found in assertion
    }

    /**
     * Read device assertion from an OTA zip (metadata pre-device,
     * updater-script getprop asserts, payload_properties). Blocking,
     * streams only small entries; payload.bin is never read fully.
     */
    public static ZipVerdict verifyRomZip(InputStream rawIn) {
        ZipVerdict v = new ZipVerdict();
        String metadata = null, updater = null, payloadProps = null;
        boolean sawZipEntry = false;
        try {
            ZipInputStream zis = new ZipInputStream(rawIn);
            ZipEntry e;
            int scanned = 0;
            while ((e = zis.getNextEntry()) != null && scanned < 600) {
                scanned++;
                sawZipEntry = true;
                String n = e.getName();
                if (n.equals("META-INF/com/android/metadata")
                        || n.equals("META-INF/com/android/metadata.pb")) {
                    if (metadata == null) metadata = readEntry(zis, 65536);
                } else if (n.equals(
                        "META-INF/com/google/android/updater-script")) {
                    updater = readEntry(zis, 512000);
                } else if (n.equals("payload_properties.txt")) {
                    payloadProps = readEntry(zis, 65536);
                }
                if (metadata != null && updater != null
                        && payloadProps != null) break;
                zis.closeEntry();
            }
            zis.close();
        } catch (Exception ex) {
            v.kind = "notzip";
            return v;
        }
        if (!sawZipEntry) { v.kind = "notzip"; return v; }
        return classifyZip(metadata, updater, payloadProps);
    }

    public static ZipVerdict classifyZip(String metadata, String updater,
            String payloadProps) {
        ZipVerdict v = new ZipVerdict();
        List<String> devices = new ArrayList<>();
        if (metadata != null) {
            for (String line : metadata.split("\n")) {
                line = line.trim();
                if (line.startsWith("pre-device=")) {
                    addDevices(devices, line.substring(11));
                }
            }
        }
        if (updater != null) {
            // assert(getprop("ro.product.device") == "warm" || ...)
            Matcher m = Pattern.compile(
                    "ro\\.product\\.device\"\\)\\s*==\\s*\"([^\"]+)\"")
                    .matcher(updater);
            while (m.find()) addDevices(devices, m.group(1));
            Matcher m2 = Pattern.compile(
                    "ro\\.build\\.product\"\\)\\s*==\\s*\"([^\"]+)\"")
                    .matcher(updater);
            while (m2.find()) addDevices(devices, m2.group(1));
        }
        StringBuilder sb = new StringBuilder();
        for (String d : devices) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(d);
        }
        v.devices = sb.toString();
        if (!devices.isEmpty()) {
            v.kind = devices.contains(RomCatalog.TARGET_DEVICE)
                    ? "warm" : "other";
            return v;
        }
        // no explicit assertion: fall back to codename mention
        String all = (metadata == null ? "" : metadata) + "\n"
                + (updater == null ? "" : updater) + "\n"
                + (payloadProps == null ? "" : payloadProps);
        if (all.contains(RomCatalog.TARGET_DEVICE)) {
            v.kind = "warm";
            v.devices = RomCatalog.TARGET_DEVICE;
        } else if (metadata == null && updater == null
                && payloadProps == null) {
            v.kind = "unknown";
        } else {
            v.kind = "other";
        }
        return v;
    }

    private static void addDevices(List<String> out, String csv) {
        if (csv == null) return;
        for (String d : csv.split("[,|]")) {
            String t = d.trim().toLowerCase(Locale.ROOT);
            if (!t.isEmpty() && !out.contains(t)) out.add(t);
        }
    }

    private static String readEntry(ZipInputStream zis, int max)
            throws Exception {
        java.io.ByteArrayOutputStream b =
                new java.io.ByteArrayOutputStream();
        byte[] tmp = new byte[8192];
        int r;
        int total = 0;
        while ((r = zis.read(tmp)) > 0) {
            total += r;
            if (total <= max) b.write(tmp, 0, r);
        }
        return new String(b.toByteArray(), "UTF-8");
    }
}
