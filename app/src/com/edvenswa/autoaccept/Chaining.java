package com.edvenswa.autoaccept;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Where the driver's own past pickups were good, near a point: used for "where to wait now" (the point is the driver)
 * and for ride chaining (the point is the drop of the ride just accepted).
 * Works on the saved pickup areas ("lat|lon|fare|hour|name" per line); it only suggests, it never steers anything.
 */
final class Chaining {
    private Chaining() { }

    static final class Area {
        String name; double lat, lon, avgFare, distKm, score; int count;
    }

    static double km(double la1, double lo1, double la2, double lo2) {
        double r = 6371, p1 = Math.toRadians(la1), p2 = Math.toRadians(la2), dp = p2 - p1, dl = Math.toRadians(lo2 - lo1);
        double a = Math.sin(dp / 2) * Math.sin(dp / 2) + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return 2 * r * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    static boolean nearHour(int a, int b) { int d = Math.abs(a - b); return Math.min(d, 24 - d) <= 1; }

    /**
     * The best areas within radiusKm of the point, around this hour (hour = -1 for any time), best first.
     * An area needs at least minCount saved pickups, so one lucky ride never makes a "hotspot".
     * Score: average fare, times how often (capped at 5), shrunk by distance: the closer a good area is, the better.
     */
    static List<Area> rank(String zones, double lat, double lon, int hour, double radiusKm, int minCount, int limit) {
        Map<String, double[]> cells = new HashMap<>();   // count, fare sum, lat sum, lon sum
        Map<String, String> names = new HashMap<>();
        for (String row : zones == null ? new String[0] : zones.split("\n")) {
            String[] r = row.split("\\|", 5);
            if (r.length < 5) continue;
            try {
                double la = Double.parseDouble(r[0]), lo = Double.parseDouble(r[1]), f = Double.parseDouble(r[2]);
                if (hour >= 0 && !nearHour(Integer.parseInt(r[3]), hour)) continue;
                String k = Math.round(la * 100) + "," + Math.round(lo * 100);
                double[] a = cells.get(k);
                if (a == null) { a = new double[4]; cells.put(k, a); names.put(k, r[4]); }
                a[0]++; a[1] += f; a[2] += la; a[3] += lo;
            } catch (Exception e) { /* skip a bad record */ }
        }
        List<Area> out = new ArrayList<>();
        for (Map.Entry<String, double[]> e : cells.entrySet()) {
            double[] a = e.getValue();
            if (a[0] < minCount) continue;
            Area x = new Area();
            x.name = names.get(e.getKey()); x.count = (int) a[0]; x.avgFare = a[1] / a[0]; x.lat = a[2] / a[0]; x.lon = a[3] / a[0];
            x.distKm = km(lat, lon, x.lat, x.lon);
            if (x.distKm > radiusKm) continue;
            x.score = x.avgFare * Math.min(a[0], 5) / (1 + 0.15 * x.distKm);
            out.add(x);
        }
        Collections.sort(out, (p, q) -> Double.compare(q.score, p.score));
        return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
    }
}
