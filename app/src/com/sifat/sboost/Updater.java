package com.sifat.sboost;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * In-app update check, same pattern as SifatBoard/Jarvis:
 *   1. jsDelivr CDN mirror of version.json
 *   2. raw.githubusercontent.com version.json
 *   3. GitHub Releases API (latest tag)
 * Failure is silent/graceful - the UI shows the result either way.
 *
 * version.json format:
 * {"versionCode":1,"versionName":"0.1","apkUrl":"https://.../SBoostAI.apk",
 *  "notes":"..."}
 */
public final class Updater {

    public static final int CURRENT_VERSION_CODE = 10;
    public static final String CURRENT_VERSION_NAME = "0.1.9";

    private static final String[] VERSION_URLS = {
            "https://cdn.jsdelivr.net/gh/Sifat990/sboost@main/version.json",
            "https://raw.githubusercontent.com/Sifat990/sboost/main/version.json"
    };
    private static final String RELEASES_API =
            "https://api.github.com/repos/Sifat990/sboost/releases/latest";
    private static final String RELEASES_PAGE =
            "https://github.com/Sifat990/sboost/releases/latest";

    public static final class UpdateInfo {
        public boolean checked;        // at least one source answered
        public boolean updateAvailable;
        public int latestVersionCode = CURRENT_VERSION_CODE;
        public String latestVersionName = CURRENT_VERSION_NAME;
        public String apkUrl = RELEASES_PAGE;
        public String notes = "";
    }

    private Updater() {}

    private static String httpGet(String urlStr) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", "SBoostAI-Android");
            conn.setRequestProperty("Accept", "application/json");
            if (conn.getResponseCode() != 200) return null;
            StringBuilder sb = new StringBuilder();
            BufferedReader br = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), "UTF-8"));
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            return sb.toString();
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** Blocking check. Call from a background thread. */
    public static UpdateInfo checkBlocking() {
        UpdateInfo info = new UpdateInfo();

        for (String url : VERSION_URLS) {
            String body = httpGet(url);
            if (body == null) continue;
            try {
                JSONObject o = new JSONObject(body);
                info.checked = true;
                info.latestVersionCode = o.optInt("versionCode", CURRENT_VERSION_CODE);
                info.latestVersionName = o.optString("versionName", CURRENT_VERSION_NAME);
                info.apkUrl = o.optString("apkUrl", RELEASES_PAGE);
                info.notes = o.optString("notes", "");
                info.updateAvailable = info.latestVersionCode > CURRENT_VERSION_CODE;
                return info;
            } catch (Exception ignored) {
                // malformed JSON from this source - try the next one
            }
        }

        // last resort: GitHub Releases API, compare tag like "v0.2"
        String body = httpGet(RELEASES_API);
        if (body != null) {
            try {
                JSONObject o = new JSONObject(body);
                String tag = o.optString("tag_name", "");
                info.checked = true;
                info.latestVersionName = tag.replaceFirst("^v", "");
                info.apkUrl = o.optString("html_url", RELEASES_PAGE);
                info.updateAvailable = isNewerName(info.latestVersionName,
                        CURRENT_VERSION_NAME);
                return info;
            } catch (Exception ignored) {
            }
        }
        return info;
    }

    private static boolean isNewerName(String latest, String current) {
        try {
            String[] a = latest.split("\\.");
            String[] b = current.split("\\.");
            int n = Math.max(a.length, b.length);
            for (int i = 0; i < n; i++) {
                int av = i < a.length ? Integer.parseInt(a[i].replaceAll("[^0-9]", "")) : 0;
                int bv = i < b.length ? Integer.parseInt(b[i].replaceAll("[^0-9]", "")) : 0;
                if (av != bv) return av > bv;
            }
        } catch (Exception ignored) {
        }
        return false;
    }
}
