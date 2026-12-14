package com.sifat.sboost;

import android.content.Context;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Custom ROM catalog for Redmi A4 5G / Poco C75 5G (codename "warm").
 * Remote roms.json in Sifat's GitHub repo (jsDelivr -> raw, same pattern
 * as Updater) so new ROMs can be added without an app update; a bundled
 * copy in assets/roms.json is the offline fallback.
 */
public final class RomCatalog {

    public static final String TARGET_DEVICE = "warm";

    private static final String[] CATALOG_URLS = {
            "https://cdn.jsdelivr.net/gh/Sifat990/sboost@main/roms.json",
            "https://raw.githubusercontent.com/Sifat990/sboost/main/roms.json"
    };

    public static final class RomFile {
        public String label = "";
        public String kind = "";      // rom / recovery / init_boot / gapps / folder
        public String size = "";
        public String fileName = "";
        public String url = "";
        public String pageUrl = "";   // browser page, if different
        public boolean direct;        // true: try in-app download
        public boolean isZip() {
            return fileName.toLowerCase(Locale.ROOT).endsWith(".zip");
        }
    }

    public static final class Rom {
        public String id = "";
        public String name = "";
        public String android = "";
        public String maintainer = "";
        public String status = "";    // tested / untested
        public String size = "";
        public String type = "rom";   // rom / recovery
        public String notes = "";
        public String notesBn = "";
        public final List<RomFile> files = new ArrayList<>();
        public boolean untested() { return "untested".equalsIgnoreCase(status); }
    }

    public static final class Catalog {
        public String device = TARGET_DEVICE;
        public String deviceName = "";
        public boolean fromRemote;
        public final List<Rom> roms = new ArrayList<>();
    }

    private RomCatalog() {}

    /** ro.product.device / ro.build.product via Build (no root needed). */
    public static String deviceCodename() {
        String d = Build.DEVICE == null ? "" : Build.DEVICE.trim();
        if (d.isEmpty() && Build.PRODUCT != null) d = Build.PRODUCT.trim();
        return d;
    }

    public static boolean isTargetDevice() {
        String d = deviceCodename().toLowerCase(Locale.ROOT);
        String p = Build.PRODUCT == null ? ""
                : Build.PRODUCT.toLowerCase(Locale.ROOT);
        return d.contains(TARGET_DEVICE) || p.contains(TARGET_DEVICE);
    }

    /** Blocking; call from a background thread. Never returns null. */
    public static Catalog loadBlocking(Context ctx) {
        for (String url : CATALOG_URLS) {
            String body = httpGet(url);
            if (body == null) continue;
            Catalog c = parse(body);
            if (c != null && !c.roms.isEmpty()) {
                c.fromRemote = true;
                return c;
            }
        }
        Catalog c = parse(readAsset(ctx));
        if (c == null) c = new Catalog();
        c.fromRemote = false;
        return c;
    }

    static Catalog parse(String body) {
        if (body == null || body.trim().isEmpty()) return null;
        try {
            JSONObject o = new JSONObject(body);
            Catalog c = new Catalog();
            c.device = o.optString("device", TARGET_DEVICE);
            c.deviceName = o.optString("deviceName", "");
            JSONArray arr = o.optJSONArray("roms");
            if (arr == null) return c;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject r = arr.optJSONObject(i);
                if (r == null) continue;
                Rom rom = new Rom();
                rom.id = r.optString("id", "");
                rom.name = r.optString("name", "");
                rom.android = r.optString("android", "");
                rom.maintainer = r.optString("maintainer", "");
                rom.status = r.optString("status", "");
                rom.size = r.optString("size", "");
                rom.type = r.optString("type", "rom");
                rom.notes = r.optString("notes", "");
                rom.notesBn = r.optString("notesBn", "");
                JSONArray files = r.optJSONArray("files");
                if (files != null) {
                    for (int j = 0; j < files.length(); j++) {
                        JSONObject f = files.optJSONObject(j);
                        if (f == null) continue;
                        RomFile rf = new RomFile();
                        rf.label = f.optString("label", "");
                        rf.kind = f.optString("kind", "");
                        rf.size = f.optString("size", "");
                        rf.fileName = safeFileName(f.optString("fileName", ""));
                        rf.url = f.optString("url", "");
                        rf.pageUrl = f.optString("pageUrl", "");
                        rf.direct = f.optBoolean("direct", false);
                        if (!rf.url.isEmpty()) rom.files.add(rf);
                    }
                }
                if (!rom.name.isEmpty()) c.roms.add(rom);
            }
            return c;
        } catch (Exception e) {
            return null;
        }
    }

    /** Only plain file names ever reach the filesystem / root cp. */
    static String safeFileName(String name) {
        if (name == null) return "";
        String n = name.trim();
        if (n.isEmpty() || n.contains("/") || n.contains("\\")
                || n.contains("..") || n.contains("'") || n.contains("\"")
                || n.contains(" ") || n.contains(";") || n.contains("&")
                || n.contains("|") || n.contains("$") || n.contains("`")) {
            return "";
        }
        return n;
    }

    private static String readAsset(Context ctx) {
        try {
            InputStream in = ctx.getAssets().open("roms.json");
            String body = readAll(in);
            in.close();
            return body;
        } catch (Exception e) {
            return null;
        }
    }

    private static String httpGet(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", "SBoostAI-Android");
            conn.setRequestProperty("Accept", "application/json");
            if (conn.getResponseCode() != 200) return null;
            return readAll(conn.getInputStream());
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readAll(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        BufferedReader br = new BufferedReader(
                new InputStreamReader(in, "UTF-8"));
        String line;
        while ((line = br.readLine()) != null) sb.append(line).append('\n');
        br.close();
        return sb.toString();
    }
}
