package com.edvenswa.autoaccept;

import java.util.LinkedHashMap;
import java.util.Map;

/** One-tap rule sets (Cautious, Balanced, Busy) and "which one is on now". Values come from assets/presets.txt. No Android classes. */
final class Presets {
    private Presets() { }

    static final String CUSTOM = "Custom";

    /** What applying a preset changes: the values to write, and what they were before (for Undo). */
    static final class Result {
        final Map<String, String> values = new LinkedHashMap<>(), previous = new LinkedHashMap<>();
        /** Keys that had no value before; Undo removes them. */
        final java.util.List<String> absent = new java.util.ArrayList<>();
    }

    static Result apply(Map<String, String> current, Map<String, String> preset) {
        Result r = new Result();
        for (Map.Entry<String, String> e : preset.entrySet()) {
            r.values.put(e.getKey(), e.getValue());
            if (current.containsKey(e.getKey())) r.previous.put(e.getKey(), current.get(e.getKey())); else r.absent.add(e.getKey());
        }
        return r;
    }

    /** Plain text for the pref "preset_undo": "key=value" lines, and a bare "key" line for a setting that was not set. */
    static String toText(Result r) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : r.previous.entrySet()) b.append(e.getKey()).append('=').append(e.getValue().replace('\n', ' ')).append('\n');
        for (String k : r.absent) b.append(k).append('\n');
        return b.toString();
    }

    /** Reads toText back: key -> old value, or key -> null for a setting that was not set before. */
    static Map<String, String> fromText(String text) {
        Map<String, String> m = new LinkedHashMap<>();
        if (text == null) return m;
        for (String line : text.split("\\r?\\n")) {
            String s = line.trim();
            if (s.isEmpty()) continue;
            int eq = s.indexOf('=');
            if (eq > 0) m.put(s.substring(0, eq), s.substring(eq + 1)); else if (eq < 0) m.put(s, null);
        }
        return m;
    }

    private static boolean same(String have, String want) {
        if (have == null) have = "";
        if (have.trim().equals(want.trim())) return true;
        try { return Math.abs(Double.parseDouble(have.trim().isEmpty() ? "0" : have.trim()) - Double.parseDouble(want.trim())) < 0.0001; }
        catch (NumberFormatException e) { return false; }
    }

    /** The name of the preset whose every value matches the current settings, else "Custom". A missing setting counts as 0. */
    static String detect(Map<String, String> current, Map<String, Map<String, String>> presets) {
        for (Map.Entry<String, Map<String, String>> p : presets.entrySet()) {
            if (p.getKey().isEmpty() || p.getValue().isEmpty()) continue;
            boolean all = true;
            for (Map.Entry<String, String> e : p.getValue().entrySet())
                if (!same(current.get(e.getKey()), e.getValue())) { all = false; break; }
            if (all) return p.getKey();
        }
        return CUSTOM;
    }
}
