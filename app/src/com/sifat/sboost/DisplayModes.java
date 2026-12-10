package com.sifat.sboost;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Display refresh-rate helpers. The app primarily uses the Android
 * Display API (getSupportedModes/getRefreshRate, no root); this parser
 * reads `dumpsys display` output as a cross-check/fallback and is
 * unit-tested in tests/.
 */
public final class DisplayModes {

    private DisplayModes() {}

    // matches e.g. "refreshRate=120.00001" or "fps=120.0" or "120.00 Hz"
    private static final Pattern RATE = Pattern.compile(
            "(?:refreshRate|fps)\\s*=\\s*([0-9]+(?:\\.[0-9]+)?)"
            + "|([0-9]+(?:\\.[0-9]+)?)\\s*Hz");

    /** Distinct supported rates (Hz, rounded), ascending. Empty if none. */
    public static List<Integer> parseSupportedRates(String dumpsysDisplay) {
        Set<Integer> rates = new LinkedHashSet<>();
        if (dumpsysDisplay != null) {
            Matcher m = RATE.matcher(dumpsysDisplay);
            while (m.find()) {
                String g = m.group(1) != null ? m.group(1) : m.group(2);
                try {
                    int hz = Math.round(Float.parseFloat(g));
                    if (hz >= 24 && hz <= 360) rates.add(hz);
                } catch (NumberFormatException ignored) {
                }
            }
        }
        List<Integer> out = new ArrayList<>(rates);
        Collections.sort(out);
        return out;
    }

    public static int maxRate(List<Integer> rates) {
        int max = 0;
        if (rates != null) {
            for (int r : rates) if (r > max) max = r;
        }
        return max;
    }

    /** "60 / 90 / 120 Hz" style label. */
    public static String formatRates(List<Integer> rates) {
        if (rates == null || rates.isEmpty()) return "—";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < rates.size(); i++) {
            if (i > 0) sb.append(" / ");
            sb.append(rates.get(i));
        }
        return sb.append(" Hz").toString();
    }
}
