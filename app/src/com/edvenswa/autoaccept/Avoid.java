package com.edvenswa.autoaccept;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Areas the driver does not want to accept rides in, picked on the map. Stored in the "avoid" setting as lines
 * "lat,lon,radiusMeters,name". Pure Java so it can be tested without a phone.
 */
public class Avoid {
    public static final int MAX = 30;

    public static class Zone {
        public final double lat, lon, radius;
        public final String name;
        Zone(double lat, double lon, double radius, String name) { this.lat = lat; this.lon = lon; this.radius = radius; this.name = name; }
    }

    public static List<Zone> parse(String s) {
        List<Zone> out = new ArrayList<>();
        if (s == null) return out;
        for (String ln : s.split("\n")) {
            String[] p = ln.split(",", 4);
            if (p.length < 4) continue;
            try {
                double la = Double.parseDouble(p[0]), lo = Double.parseDouble(p[1]), r = Double.parseDouble(p[2]);
                if (Math.abs(la) > 90 || Math.abs(lo) > 180 || r < 50 || r > 50_000) continue; // damaged or silly entry
                String name = p[3].replace('\n', ' ').trim();
                out.add(new Zone(la, lo, r, name.isEmpty() ? "Area" : name));
            } catch (NumberFormatException e) { /* skip */ }
        }
        return out;
    }

    public static String add(String s, double lat, double lon, double radius, String name) {
        StringBuilder b = new StringBuilder(s == null ? "" : s.trim());
        if (b.length() > 0) b.append('\n');
        b.append(String.format(Locale.ROOT, "%.6f,%.6f,%d,", lat, lon, Math.round(radius))).append(name == null ? "" : name.replace(',', ' ').replace('\n', ' ').trim());
        List<Zone> z = parse(b.toString());
        while (z.size() > MAX) z.remove(0);
        return join(z);
    }

    public static String remove(String s, int index) {
        List<Zone> z = parse(s);
        if (index >= 0 && index < z.size()) z.remove(index);
        return join(z);
    }

    static String join(List<Zone> z) {
        StringBuilder b = new StringBuilder();
        for (Zone x : z) {
            if (b.length() > 0) b.append('\n');
            b.append(String.format(Locale.ROOT, "%.6f,%.6f,%d,", x.lat, x.lon, Math.round(x.radius))).append(x.name.replace(',', ' '));
        }
        return b.toString();
    }

    /** Name of the first area that contains the point, or null. */
    public static String hit(List<Zone> zones, double lat, double lon) {
        for (Zone z : zones) if (meters(z.lat, z.lon, lat, lon) <= z.radius) return z.name;
        return null;
    }

    /** Name of the first area whose name appears in the address text (instant, needs no network), or null. */
    public static String nameHit(List<Zone> zones, String address) {
        for (Zone z : zones) if (!z.name.equals("Area") && AreaMatch.hasAny(address, z.name)) return z.name;
        return null;
    }

    static double meters(double la1, double lo1, double la2, double lo2) {
        double r = 6371000, p1 = Math.toRadians(la1), p2 = Math.toRadians(la2), dp = p2 - p1, dl = Math.toRadians(lo2 - lo1);
        double a = Math.sin(dp / 2) * Math.sin(dp / 2) + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return 2 * r * Math.asin(Math.min(1, Math.sqrt(a)));
    }
}
