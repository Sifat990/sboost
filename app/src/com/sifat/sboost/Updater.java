package com.sifat.sboost;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.concurrent.atomic.AtomicBoolean;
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

    public static final int CURRENT_VERSION_CODE = 18;
    public static final String CURRENT_VERSION_NAME = "0.3.5";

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

    // ------------------------------------------------ in-app download
    public interface ProgressListener {
        /** done/total bytes (total -1 if unknown), speed bytes/sec. */
        void onProgress(long done, long total, long speedBps);
    }

    public static String formatBytes(long bytes) {
        if (bytes < 0) return "?";
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) {
            return String.format(java.util.Locale.ROOT, "%.0f KB", bytes / 1024.0);
        }
        if (bytes < 1024L * 1024 * 1024) {
            return String.format(java.util.Locale.ROOT, "%.2f MB",
                    bytes / (1024.0 * 1024.0));
        }
        return String.format(java.util.Locale.ROOT, "%.2f GB",
                bytes / (1024.0 * 1024.0 * 1024.0));
    }

    public static String formatSpeed(long bps) {
        if (bps < 1024) return bps + " B/s";
        if (bps < 1024 * 1024) {
            return String.format(java.util.Locale.ROOT, "%.0f KB/s", bps / 1024.0);
        }
        return String.format(java.util.Locale.ROOT, "%.2f MB/s",
                bps / (1024.0 * 1024.0));
    }

    /**
     * Download url to dest inside the app, following redirects manually
     * (GitHub release asset URLs redirect to a CDN). Blocking; call from
     * a background thread. Returns null on success, else an error message.
     * Progress fires about twice a second. Set cancel to abort.
     */
    public static String downloadBlocking(String urlStr, File dest,
            ProgressListener progress, AtomicBoolean cancel) {
        return downloadBlocking(urlStr, dest, progress, cancel, true);
    }

    /**
     * verifyZip: require PK zip header (APK/ROM/GApps zips). For .img
     * files pass false; an HTML page (captcha/login wall) is still
     * rejected so a web page is never saved as a flashable file.
     */
    public static String downloadBlocking(String urlStr, File dest,
            ProgressListener progress, AtomicBoolean cancel,
            boolean verifyZip) {
        HttpURLConnection conn = null;
        try {
            String current = urlStr;
            for (int hop = 0; hop <= 5; hop++) {
                URL url = new URL(current);
                conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                conn.setInstanceFollowRedirects(false);
                conn.setRequestProperty("User-Agent", "SBoostAI-Android");
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303
                        || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    conn.disconnect(); conn = null;
                    if (loc == null || loc.isEmpty()) return "Redirect without location";
                    current = new URL(url, loc).toString();
                    continue;
                }
                if (code != 200) return "HTTP " + code;
                long total = conn.getContentLengthLong();
                InputStream in = conn.getInputStream();
                File tmp = new File(dest.getParentFile(), dest.getName() + ".part");
                FileOutputStream out = new FileOutputStream(tmp);
                byte[] buf = new byte[65536];
                long done = 0;
                long windowStart = System.currentTimeMillis();
                long windowBytes = 0;
                long speed = 0;
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (cancel != null && cancel.get()) {
                        out.close(); in.close(); tmp.delete();
                        return "cancelled";
                    }
                    out.write(buf, 0, n);
                    done += n; windowBytes += n;
                    long now = System.currentTimeMillis();
                    if (now - windowStart >= 500) {
                        speed = windowBytes * 1000 / Math.max(1, now - windowStart);
                        windowStart = now; windowBytes = 0;
                        if (progress != null) progress.onProgress(done, total, speed);
                    }
                }
                out.flush(); out.close(); in.close();
                if (progress != null) progress.onProgress(done, total, speed);
                if (done <= 0) { tmp.delete(); return "Empty download"; }
                if (total > 0 && done < total) {
                    tmp.delete();
                    return "Incomplete: " + formatBytes(done) + " of "
                            + formatBytes(total);
                }
                // zips must start with PK\x03\x04; HTML (captcha page)
                // must never be saved as a flashable file
                FileInputStream head = new FileInputStream(tmp);
                byte[] magic = new byte[4];
                int got = head.read(magic);
                head.close();
                boolean isZip = got >= 4 && magic[0] == 'P' && magic[1] == 'K'
                        && magic[2] == 3 && magic[3] == 4;
                boolean isHtml = got >= 1 && magic[0] == '<';
                if ((verifyZip && !isZip) || isHtml) {
                    tmp.delete();
                    return "notzip";
                }
                if (dest.exists()) dest.delete();
                if (!tmp.renameTo(dest)) {
                    tmp.delete();
                    return "Could not save the downloaded file";
                }
                return null;
            }
            return "Too many redirects";
        } catch (Exception e) {
            String m = e.getMessage();
            return m == null || m.isEmpty() ? e.getClass().getSimpleName() : m;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
