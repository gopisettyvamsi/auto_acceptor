package com.edvenswa.autoaccept;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Remembers where an address is, so the phone's Geocoder is asked about each address once. Least recently used entries
 * go first when it is full; entries expire after a time limit. "Found nothing" is remembered too (a miss), but only for
 * a shorter time. Pure Java: saved to and loaded from one string (a setting). Not thread safe; use from one thread.
 */
public class GeoCache {
    static final class E { long at; double lat, lon; boolean miss; }

    final int max;
    final long ttlMs, missTtlMs;
    final LinkedHashMap<String, E> map = new LinkedHashMap<>(16, 0.75f, true); // access order: eldest = least recently used

    public GeoCache(int max, long ttlMs, long missTtlMs) {
        this.max = Math.max(1, max);
        this.ttlMs = Math.max(1, ttlMs);
        this.missTtlMs = Math.max(1, missTtlMs);
    }

    /** Same place written with different case, spacing or punctuation gives the same key. */
    public static String norm(String a) {
        if (a == null) return "";
        StringBuilder b = new StringBuilder();
        boolean gap = false;
        for (int i = 0; i < a.length(); i++) {
            char ch = a.charAt(i);
            if (Character.isLetterOrDigit(ch)) {
                if (gap && b.length() > 0) b.append(' ');
                gap = false;
                b.append(Character.toLowerCase(ch));
            } else gap = true;
        }
        return b.toString();
    }

    boolean expired(E e, long now) { return now - e.at > (e.miss ? missTtlMs : ttlMs) || e.at > now + 86_400_000L; }

    /** null = not known (never looked up, or expired); an empty array = looked up and not found; else {lat, lon}. */
    public double[] get(String addr, long now) {
        String k = norm(addr);
        E e = map.get(k);
        if (e == null) return null;
        if (expired(e, now)) { map.remove(k); return null; }
        return e.miss ? new double[0] : new double[]{e.lat, e.lon};
    }

    public void put(String addr, double lat, double lon, long now) { set(addr, lat, lon, false, now); }

    public void putMiss(String addr, long now) { set(addr, 0, 0, true, now); }

    void set(String addr, double lat, double lon, boolean miss, long now) {
        String k = norm(addr);
        if (k.isEmpty()) return;
        E e = new E(); e.at = now; e.lat = lat; e.lon = lon; e.miss = miss;
        map.remove(k);
        map.put(k, e);
        while (map.size() > max) { Iterator<String> it = map.keySet().iterator(); it.next(); it.remove(); }
    }

    public int size() { return map.size(); }

    /** One entry per line, least recently used first: time, lat, lon (or "-" for a miss), key. */
    public String save() {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, E> x : map.entrySet()) {
            E e = x.getValue();
            if (b.length() > 0) b.append('\n');
            b.append(e.at).append('\t');
            if (e.miss) b.append("-\t-\t");
            else b.append(String.format(Locale.ROOT, "%.6f\t%.6f\t", e.lat, e.lon));
            b.append(x.getKey());
        }
        return b.toString();
    }

    /** Replaces the contents; damaged lines are skipped, expired ones dropped, and only the newest {@code max} are kept. */
    public void load(String s, long now) {
        map.clear();
        if (s == null || s.isEmpty()) return;
        List<String[]> rows = new ArrayList<>();
        for (String ln : s.split("\n")) {
            String[] p = ln.split("\t", 4);
            if (p.length == 4 && !p[3].isEmpty()) rows.add(p);
        }
        int from = Math.max(0, rows.size() - max);
        for (int i = from; i < rows.size(); i++) {
            String[] p = rows.get(i);
            try {
                E e = new E();
                e.at = Long.parseLong(p[0]);
                e.miss = p[1].equals("-");
                if (!e.miss) {
                    e.lat = Double.parseDouble(p[1]); e.lon = Double.parseDouble(p[2]);
                    if (Math.abs(e.lat) > 90 || Math.abs(e.lon) > 180 || Double.isNaN(e.lat) || Double.isNaN(e.lon)) continue;
                }
                if (expired(e, now)) continue;
                map.put(p[3], e);
            } catch (NumberFormatException ex) { /* skip */ }
        }
    }
}
