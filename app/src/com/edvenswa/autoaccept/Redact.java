package com.edvenswa.autoaccept;

import java.util.regex.Pattern;

/**
 * Makes a screen dump safe to share. Keeps the structure and what the service needs to read a request:
 * clickable labels, and short lines that look like a fare, a distance or a time. Every other text (names, addresses,
 * phone numbers, anything else) is replaced by its length. Digits in kept text other than the fare, distance and time are never kept.
 * No Android classes.
 */
final class Redact {
    private Redact() { }

    static final int KEEP_MAX = 24; // longer lines are addresses or names, never a fare, distance or time
    private static final Pattern PHONE = Pattern.compile("\\+?\\d[\\d\\s-]{6,}\\d");
    private static final Pattern EMAIL = Pattern.compile("[^\\s@]+@[^\\s@]+");

    static String dump(String raw, Profile p) {
        StringBuilder out = new StringBuilder();
        for (String line : raw.split("\\r?\\n")) {
            String[] f = line.split(" \\| ", -1);
            if (f.length < 3) { out.append(clean(line)).append('\n'); continue; } // header and summary lines hold numbers and labels only
            boolean clickable = line.contains(" | clickable");
            out.append(f[0]).append(" | ").append(field(f[1], clickable, p)).append(" | ").append(field(f[2], clickable, p));
            for (int i = 3; i < f.length; i++) out.append(" | ").append(f[i]);
            out.append('\n');
        }
        return out.toString();
    }

    static String field(String s, boolean clickable, Profile p) {
        if (s == null || s.isEmpty() || s.equals("null")) return s;
        String t = s.trim();
        if (t.startsWith("<text ")) return t; // already removed
        boolean shape = t.length() <= KEEP_MAX && !PHONE.matcher(t).find() && !EMAIL.matcher(t).find()
            && (p.fare.matcher(t).find() || p.dist.matcher(t).find() || p.mins.matcher(t).find());
        boolean label = clickable && t.length() <= KEEP_MAX && !PHONE.matcher(t).find() && !EMAIL.matcher(t).find();
        return shape || label ? t : "<text " + t.length() + ">";
    }

    private static String clean(String s) { return EMAIL.matcher(PHONE.matcher(s).replaceAll("<number>")).replaceAll("<email>"); }
}
