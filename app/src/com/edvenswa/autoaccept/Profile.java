package com.edvenswa.autoaccept;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * What the service looks for on a driver app's screen: button labels and the fare, distance and time patterns.
 * Read from the text file app/assets/apps.txt (a copy in the app's private files folder replaces it, so it can be
 * updated without a rebuild). Section [*] is the generic fallback; a [package.name] section changes only the keys it lists.
 *
 * Keys:  accept, reject      labels separated by |        (accept.hi = extra labels used only when the app language is hi)
 *        fare, plus, baresum, dist, km, mins   regular expressions (see the defaults in apps.txt for the capture groups)
 * No Android classes, so it is tested on a plain JVM.
 */
final class Profile {
    String[] accept = {}, reject = {};
    Pattern fare, plus, bareSum, dist, km, mins;

    /** The profile of the app being read right now. The service reads one screen at a time on the main thread. */
    static volatile Profile cur = new Profile();

    Profile copy() {
        Profile p = new Profile();
        p.accept = accept; p.reject = reject; p.fare = fare; p.plus = plus; p.bareSum = bareSum; p.dist = dist; p.km = km; p.mins = mins;
        return p;
    }

    /** Result of reading the file: the profiles by package ("*" = generic) and how many lines could not be used. */
    static final class Set {
        final Map<String, Profile> byPkg = new HashMap<>();
        int errors;
        Profile get(String pkg) { Profile p = byPkg.get(pkg); return p != null ? p : byPkg.get("*"); }
    }

    static Set parse(String text, String lang) {
        Set out = new Set();
        Profile base = new Profile();
        out.byPkg.put("*", base);
        Profile at = base;
        Map<String, Profile> raw = out.byPkg;
        for (String line : text.split("\\r?\\n")) {
            String s = line.trim();
            if (s.isEmpty() || s.startsWith("#")) continue;
            if (s.startsWith("[") && s.endsWith("]")) {
                String name = s.substring(1, s.length() - 1).trim();
                at = name.equals("*") ? base : raw.computeIfAbsent(name, k -> base.copy());
                continue;
            }
            int eq = s.indexOf('=');
            if (eq < 0) { out.errors++; continue; }
            String key = s.substring(0, eq).trim(), val = s.substring(eq + 1).trim();
            try {
                String k = key, l = "";
                int dot = key.indexOf('.');
                if (dot > 0) { k = key.substring(0, dot); l = key.substring(dot + 1); }
                switch (k) {
                    case "accept": if (l.isEmpty()) at.accept = list(val); else if (l.equals(lang)) at.accept = join(at.accept, list(val)); break;
                    case "reject": if (l.isEmpty()) at.reject = list(val); else if (l.equals(lang)) at.reject = join(at.reject, list(val)); break;
                    case "fare": at.fare = Pattern.compile(val, Pattern.CASE_INSENSITIVE); break;
                    case "plus": at.plus = Pattern.compile(val, Pattern.CASE_INSENSITIVE); break;
                    case "baresum": at.bareSum = Pattern.compile(val, Pattern.CASE_INSENSITIVE); break;
                    case "dist": at.dist = Pattern.compile(val, Pattern.CASE_INSENSITIVE); break;
                    case "km": at.km = Pattern.compile(val, Pattern.CASE_INSENSITIVE); break;
                    case "mins": at.mins = Pattern.compile(val, Pattern.CASE_INSENSITIVE); break;
                    default: out.errors++;
                }
            } catch (PatternSyntaxException e) { out.errors++; }
        }
        return out;
    }

    private static String[] list(String v) {
        String[] p = v.split("\\|");
        int n = 0;
        for (int i = 0; i < p.length; i++) { p[i] = p[i].trim(); if (!p[i].isEmpty()) p[n++] = p[i]; }
        return java.util.Arrays.copyOf(p, n);
    }

    private static String[] join(String[] a, String[] b) {
        String[] r = java.util.Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    /** True when the text is one of the labels (whole text, ignoring case and outer spaces). */
    static boolean isLabel(CharSequence s, String[] labels) {
        if (s == null) return false;
        String t = s.toString().trim();
        for (String l : labels) if (t.equalsIgnoreCase(l)) return true;
        return false;
    }
}
