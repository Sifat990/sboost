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
 * hardened): flash .img files to a small safe partition list via root
 * chunked dd with progress, automatic backup first, read-back verify.
 * ROM zips are only verified here (device assertion) - installing a ROM
 * zip still happens in recovery, never faked from running Android.
 *
 * Safety: only SAFE_PARTITIONS can ever be written; super/system/
 * userdata/preloader/modem etc. are never offered. Every path that
 * reaches a root command is either a fixed internal path or validated
 * (partition name from the safe list, file names sanitized).
 */
public final class Flasher {

    public static final String[] SAFE_PARTITIONS = {
            "recovery", "init_boot", "boot", "vendor_boot", "dtbo", "vbmeta"
    };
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
        public String display() { return name + slot; }
    }

    public static final class Device {
        public String slot = "";
        public final List<Partition> partitions = new ArrayList<>();
        public Partition find(String name) {
            for (Partition p : partitions) if (p.name.equals(name)) return p;
            return null;
        }
    }

    private Flasher() {}

    public static boolean isSafePartition(String name) {
        if (name == null) return false;
        for (String p : SAFE_PARTITIONS) if (p.equals(name)) return true;
        return false;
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
            case "vbmeta": return "vbmeta";
            default: return null;
        }
    }

    /** Blocking root probe: slot + which safe partitions exist + sizes. */
    public static Device detectBlocking() {
        Device d = new Device();
        StringBuilder cmd = new StringBuilder();
        cmd.append("echo SLOT=$(getprop ro.boot.slot_suffix); ");
        for (String p : SAFE_PARTITIONS) {
            cmd.append("for n in ").append(p).append("_a ").append(p)
               .append("_b ").append(p).append("; do ")
               .append("if [ -e /dev/block/by-name/$n ]; then ")
               .append("echo PART=$n:$(blockdev --getsize64 /dev/block/by-name/$n 2>/dev/null); ")
               .append("fi; done; ");
        }
        RootShell.Result r = RootShell.run(cmd.toString(), 30000);
        if (!r.ok()) return d;
        // first pass: slot, so slotted nodes win over unslotted duplicates
        for (String line : r.output.split("\n")) {
            line = line.trim();
            if (line.startsWith("SLOT=")) d.slot = line.substring(5).trim();
        }
        for (String line : r.output.split("\n")) {
            line = line.trim();
            if (!line.startsWith("PART=")) continue;
            String body = line.substring(5);
            int colon = body.lastIndexOf(':');
            if (colon <= 0) continue;
            String node = body.substring(0, colon);
            long size = -1;
            try { size = Long.parseLong(body.substring(colon + 1).trim()); }
            catch (Exception ignored) {}
            String base = node;
            String slot = "";
            if (node.endsWith("_a") || node.endsWith("_b")) {
                base = node.substring(0, node.length() - 2);
                slot = node.substring(node.length() - 2);
            }
            if (!isSafePartition(base)) continue;
            Partition existing = d.find(base);
            if (existing != null) {
                // keep the current slot's node
                if (!slot.equals(d.slot)) continue;
                d.partitions.remove(existing);
            }
            Partition p = new Partition();
            p.name = base;
            p.slot = slot;
            p.node = "/dev/block/by-name/" + node;
            p.sizeBytes = size;
            d.partitions.add(p);
        }
        // stable order = SAFE_PARTITIONS order
        List<Partition> ordered = new ArrayList<>();
        for (String name : SAFE_PARTITIONS) {
            Partition p = d.find(name);
            if (p != null) ordered.add(p);
        }
        d.partitions.clear();
        d.partitions.addAll(ordered);
        return d;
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
            case "vbmeta": return "vbmeta";
            default: return "unknown";
        }
    }

    public static String backupFileName(Partition p) {
        String ts = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT)
                .format(new Date());
        return p.display() + "_" + ts + ".img";
    }

    /** Parse partition name back out of a backup file name, or null. */
    public static String partitionFromBackupName(String fileName) {
        if (fileName == null) return null;
        for (String p : SAFE_PARTITIONS) {
            if (fileName.startsWith(p + "_a_")
                    || fileName.startsWith(p + "_b_")
                    || fileName.startsWith(p + "_20")) {
                return p;
            }
        }
        return null;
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
