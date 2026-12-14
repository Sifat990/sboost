package com.sifat.sboost;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Pull-based announcements (v0.3.8). No push server: Sifat publishes by
 * editing announcements.json in the GitHub repo; the app fetches it from
 * jsDelivr -> raw GitHub (same pattern as version.json), caches the last
 * good copy, and shows a bell badge for unread items.
 *
 * File format:
 * {"announcements":[{"id":"welcome-038","date":"2026-12-14",
 *   "title":"...","body":"...","url":"https://..."}]}
 * id must be unique and never reused; date is yyyy-MM-dd.
 *
 * Pure Java (no Android, no org.json) so it is unit-testable: a small
 * tolerant parser for exactly this shape, with JSON string unescaping.
 */
public final class Announcements {

    public static final String[] URLS = {
            "https://cdn.jsdelivr.net/gh/Sifat990/sboost@main/announcements.json",
            "https://raw.githubusercontent.com/Sifat990/sboost/main/announcements.json"
    };

    /** Minimum gap between network fetches (throttle). */
    public static final long FETCH_INTERVAL_MS = 30L * 60 * 1000;

    public static final class Item {
        public final String id;
        public final String date;
        public final String title;
        public final String body;
        public final String url;
        public Item(String id, String date, String title, String body,
                String url) {
            this.id = id; this.date = date; this.title = title;
            this.body = body; this.url = url;
        }
    }

    private Announcements() {}

    /** Parse announcements.json content; newest first. Never throws. */
    public static List<Item> parse(String json) {
        List<Item> out = new ArrayList<>();
        if (json == null) return out;
        try {
            int arr = json.indexOf('[');
            if (arr < 0) return out;
            int i = arr + 1;
            while (i < json.length()) {
                int open = json.indexOf('{', i);
                if (open < 0) break;
                int close = matchingBrace(json, open);
                if (close < 0) break;
                String obj = json.substring(open, close + 1);
                String id = field(obj, "id");
                String title = field(obj, "title");
                if (id != null && !id.isEmpty() && title != null
                        && !title.isEmpty()) {
                    out.add(new Item(id, nz(field(obj, "date")), title,
                            nz(field(obj, "body")), nz(field(obj, "url"))));
                }
                i = close + 1;
            }
        } catch (Exception ignored) {
            // malformed file: return whatever parsed cleanly
        }
        // newest first by date; stable for equal dates (file order kept,
        // so put newest at the top of the file for same-day posts)
        Collections.sort(out, new Comparator<Item>() {
            @Override public int compare(Item a, Item b) {
                return b.date.compareTo(a.date);
            }
        });
        return out;
    }

    private static String nz(String s) { return s == null ? "" : s; }

    /** Index of the '}' matching the '{' at open, string-aware. */
    private static int matchingBrace(String s, int open) {
        int depth = 0;
        boolean inStr = false, esc = false;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inStr) {
                if (esc) esc = false;
                else if (c == '\\') esc = true;
                else if (c == '"') inStr = false;
            } else if (c == '"') inStr = true;
            else if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return i;
        }
        return -1;
    }

    /** Value of "key":"value" in one object, JSON-unescaped, or null. */
    static String field(String obj, String key) {
        String needle = "\"" + key + "\"";
        int k = obj.indexOf(needle);
        if (k < 0) return null;
        int colon = obj.indexOf(':', k + needle.length());
        if (colon < 0) return null;
        int q = obj.indexOf('"', colon);
        if (q < 0) return null;
        StringBuilder sb = new StringBuilder();
        boolean esc = false;
        for (int i = q + 1; i < obj.length(); i++) {
            char c = obj.charAt(i);
            if (esc) {
                esc = false;
                switch (c) {
                    case 'n': sb.append('\n'); break;
                    case 't': sb.append('\t'); break;
                    case 'r': sb.append('\r'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'u':
                        if (i + 4 < obj.length()) {
                            try {
                                sb.append((char) Integer.parseInt(
                                        obj.substring(i + 1, i + 5), 16));
                                i += 4;
                            } catch (NumberFormatException e) {
                                sb.append('u');
                            }
                        } else sb.append('u');
                        break;
                    default: sb.append(c); break; // \" \\ \/ etc.
                }
            } else if (c == '\\') esc = true;
            else if (c == '"') return sb.toString();
            else sb.append(c);
        }
        return null; // unterminated string
    }

    // ------------------------------------------------------------ read ids
    public static Set<String> parseReadIds(String stored) {
        Set<String> out = new HashSet<>();
        if (stored == null || stored.isEmpty()) return out;
        for (String part : stored.split(",")) {
            String t = part.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    public static String serializeReadIds(Set<String> ids) {
        List<String> list = new ArrayList<>(ids);
        Collections.sort(list);
        StringBuilder sb = new StringBuilder();
        for (String id : list) {
            if (sb.length() > 0) sb.append(',');
            sb.append(id);
        }
        return sb.toString();
    }

    public static int unreadCount(List<Item> items, Set<String> readIds) {
        int n = 0;
        for (Item it : items) if (!readIds.contains(it.id)) n++;
        return n;
    }

    /** True when a network fetch is due (throttle check). */
    public static boolean fetchDue(long lastFetchMs, long nowMs) {
        return nowMs - lastFetchMs >= FETCH_INTERVAL_MS;
    }

    /** Synthetic id for the automatic new-version entry. */
    public static String updateEntryId(int versionCode) {
        return "update-" + versionCode;
    }
}
