package com.edvenswa.autoaccept;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/** Reads assets/defaults.txt: "[section]" headers and key=value lines. No Android classes. */
final class Defaults {
    private Defaults() { }

    static Map<String, Map<String, String>> parse(String text) {
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        Map<String, String> at = new LinkedHashMap<>();
        out.put("", at);
        for (String line : text.split("\\r?\\n")) {
            String s = line.trim();
            if (s.isEmpty() || s.startsWith("#")) continue;
            if (s.startsWith("[") && s.endsWith("]")) { at = out.computeIfAbsent(s.substring(1, s.length() - 1).trim(), k -> new LinkedHashMap<>()); continue; }
            int eq = s.indexOf('=');
            if (eq > 0) at.put(s.substring(0, eq).trim(), s.substring(eq + 1).trim());
        }
        return out;
    }

    /** The wanted settings that the driver has never set. */
    static Map<String, String> missing(Collection<String> have, Map<String, String> want) {
        Map<String, String> r = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : want.entrySet()) if (!have.contains(e.getKey())) r.put(e.getKey(), e.getValue());
        return r;
    }
}
