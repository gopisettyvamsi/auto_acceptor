package com.edvenswa.autoaccept;

import android.content.SharedPreferences;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Error counts the driver can share when something breaks. A line is only a time, a place in the code and an exception class:
 * never a message, address, name or number from the screen.
 */
final class Diag {
    private Diag() { }

    static final int MAX_CHARS = 6000;
    static SharedPreferences sp;
    private static String lastTag = ""; private static long lastAt;

    static void init(SharedPreferences s) { sp = s; }

    static void err(String tag, Throwable e) {
        SharedPreferences s = sp;
        long now = System.currentTimeMillis();
        if (s == null || (tag.equals(lastTag) && now - lastAt < 1000)) return; // one burst is one line
        lastTag = tag; lastAt = now;
        s.edit().putString("diag_log", append(s.getString("diag_log", ""), now, tag, e == null ? "-" : e.getClass().getSimpleName())).apply();
    }

    static String append(String log, long ts, String tag, String cls) {
        String all = log + ts + "|" + tag.replace('|', ' ') + "|" + cls + "\n";
        if (all.length() > MAX_CHARS) all = all.substring(all.indexOf('\n', all.length() - MAX_CHARS) + 1);
        return all;
    }

    static String report(String log, String version, int sdk, long now) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        String[] lines = log.isEmpty() ? new String[0] : log.split("\n");
        for (String l : lines) { String[] p = l.split("\\|"); if (p.length >= 3) counts.merge(p[1] + " (" + p[2] + ")", 1, Integer::sum); }
        StringBuilder b = new StringBuilder("Vamsify diagnostics\nversion: ").append(version).append("\nandroid: ").append(sdk)
            .append("\nerrors recorded: ").append(lines.length).append("\n\ncounts:\n");
        if (counts.isEmpty()) b.append("none\n");
        for (Map.Entry<String, Integer> e : counts.entrySet()) b.append(e.getValue()).append("  ").append(e.getKey()).append('\n');
        b.append("\nlatest:\n");
        for (int i = Math.max(0, lines.length - 20); i < lines.length; i++) {
            String[] p = lines[i].split("\\|");
            if (p.length >= 3) b.append(String.format(Locale.US, "%d min ago  %s  %s\n", Math.max(0, (now - Long.parseLong(p[0])) / 60000), p[1], p[2]));
        }
        return b.toString();
    }
}
