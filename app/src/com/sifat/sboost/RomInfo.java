package com.sifat.sboost;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** ROM detection from Android system properties (pure, unit-tested). */
public final class RomInfo {
    private RomInfo() {}

    public static final class Rom {
        public final String name;
        public final String version;
        public final String initial;
        public final int color;
        Rom(String name, String version, int color) {
            this.name = name;
            this.version = version == null ? "" : version.trim();
            this.initial = name.isEmpty() ? "A"
                    : name.substring(0, 1).toUpperCase(Locale.ROOT);
            this.color = color;
        }
        public String display() {
            return version.isEmpty() ? name : name + " " + version;
        }
    }

    /** Parse `getprop` output: [key]: [value] lines. */
    public static Map<String, String> parseGetprop(String out) {
        Map<String, String> map = new HashMap<>();
        if (out == null) return map;
        for (String raw : out.split("\n")) {
            String line = raw.trim();
            if (!line.startsWith("[")) continue;
            int mid = line.indexOf("]: [");
            if (mid < 0 || !line.endsWith("]")) continue;
            map.put(line.substring(1, mid),
                    line.substring(mid + 4, line.length() - 1));
        }
        return map;
    }

    private static String first(Map<String, String> p, String... keys) {
        for (String k : keys) {
            String v = p.get(k);
            if (v != null && !v.trim().isEmpty()) return v.trim();
        }
        return "";
    }

    private static String cleanVersion(String v) {
        if (v == null) return "";
        v = v.trim();
        // keep the leading version-ish token only
        String[] parts = v.split("[\\s_-]");
        for (String part : parts) {
            if (part.matches("v?\\d+(\\.\\d+)*.*")) {
                return part.replaceFirst("^v", "");
            }
        }
        return v.length() <= 12 ? v : "";
    }

    public static Rom detect(Map<String, String> p) {
        if (p == null) p = new HashMap<>();
        String blob = (first(p, "ro.modversion", "ro.build.display.id",
                "ro.build.id", "ro.build.description") + " "
                + first(p, "ro.product.build.id")).toLowerCase(Locale.ROOT);

        String v;
        v = first(p, "ro.mist.version", "ro.mistos.version");
        if (!v.isEmpty() || blob.contains("mistos") || blob.contains("mist-os")
                || blob.contains("mist_os")) {
            return new Rom("MistOS", cleanVersion(v.isEmpty()
                    ? first(p, "ro.modversion") : v), 0x2FBF9B);
        }
        v = first(p, "ro.lineage.version", "ro.lineage.build.version");
        if (!v.isEmpty() || blob.contains("lineage")) {
            return new Rom("LineageOS", cleanVersion(v), 0x167C80);
        }
        v = first(p, "ro.evolution.version", "ro.evo.version");
        if (!v.isEmpty() || blob.contains("evolution")) {
            return new Rom("Evolution X", cleanVersion(v), 0x7C5CFF);
        }
        v = first(p, "ro.crdroid.version");
        if (!v.isEmpty() || blob.contains("crdroid")) {
            return new Rom("crDroid", cleanVersion(v), 0x3FA7D6);
        }
        v = first(p, "ro.pixelexperience.version", "ro.pe.version");
        if (!v.isEmpty() || blob.contains("pixelexperience")
                || blob.contains("pixel experience")) {
            return new Rom("PixelExperience", cleanVersion(v), 0x4C8BF5);
        }
        v = first(p, "ro.arrow.version");
        if (!v.isEmpty() || blob.contains("arrowos")) {
            return new Rom("ArrowOS", cleanVersion(v), 0xE4572E);
        }
        v = first(p, "ro.derpfest.version");
        if (!v.isEmpty() || blob.contains("derpfest")) {
            return new Rom("DerpFest", cleanVersion(v), 0x9B5DE5);
        }
        v = first(p, "ro.rising.version", "ro.risingos.version");
        if (!v.isEmpty() || blob.contains("risingos")) {
            return new Rom("RisingOS", cleanVersion(v), 0xF15BB5);
        }
        v = first(p, "ro.aosp.version");
        if (blob.contains("aosp")) {
            return new Rom("AOSP", cleanVersion(v), 0x3DDC84);
        }
        String mod = first(p, "ro.modversion");
        if (!mod.isEmpty()) {
            String name = mod.split("[\\s_-]")[0];
            if (name.length() >= 3 && name.length() <= 24
                    && name.matches("[A-Za-z][A-Za-z0-9.]*")) {
                return new Rom(name, cleanVersion(mod), 0xF5B544);
            }
        }
        String android = first(p, "ro.build.version.release");
        return new Rom("Android", android, 0x3DDC84);
    }
}
