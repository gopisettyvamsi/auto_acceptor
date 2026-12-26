package com.edvenswa.autoaccept;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/**
 * Time, distance and fuel per driver app per day. Pure Java (no Android classes) so it is tested on a plain JVM.
 * Tracker: which app is "online" right now, closing stale sessions at the last time the app was seen.
 * Gps: distance accumulated from successive points, only fed while a session is active.
 * Row/finish/cards: the per-day totals, the fuel maths and the text the driver sees.
 * All thresholds (idle timeouts, minimum movement, maximum speed, fuel price, mileage) are passed in by the caller from settings.
 */
public final class AppDay {
    private AppDay() { }

    /** A closed stretch of time for one app. trip = time on a ride, otherwise time online. */
    public static final class Seg {
        public final String pkg; public final long start, end; public final boolean trip;
        Seg(String pkg, long start, long end, boolean trip) { this.pkg = pkg; this.start = start; this.end = Math.max(start, end); this.trip = trip; }
    }

    /** The part of a Seg that falls on one calendar day. */
    public static final class Piece {
        public final String day, pkg; public final long ms; public final boolean trip;
        Piece(String day, String pkg, long ms, boolean trip) { this.day = day; this.pkg = pkg; this.ms = ms; this.trip = trip; }
    }

    // ---------- days ----------
    public static String dayKey(long t, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz); c.setTimeInMillis(t);
        return String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    /** Start of the day containing t. */
    public static long dayStart(long t, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz); c.setTimeInMillis(t);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    /** Start of the next day (handles 23 and 25 hour days). */
    public static long nextDay(long t, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz); c.setTimeInMillis(dayStart(t, tz)); c.add(Calendar.DAY_OF_MONTH, 1);
        return c.getTimeInMillis();
    }

    /** Splits a segment at midnight, one piece per day it touches. */
    public static List<Piece> pieces(Seg s, TimeZone tz) {
        List<Piece> out = new ArrayList<>();
        long t = s.start;
        while (t < s.end) {
            long e = Math.min(s.end, nextDay(t, tz));
            out.add(new Piece(dayKey(t, tz), s.pkg, e - t, s.trip));
            t = e;
        }
        return out;
    }

    // ---------- sessions per app ----------
    /**
     * Open sessions per package. A session opens when the app is seen (or its duty label says online) and closes when the
     * label says offline, or when nothing was seen for the idle time (closed at the LAST time it was seen, never "now").
     * Once an app's own duty label has been read, that app uses the longer duty idle time (the app can sit in the background while online).
     */
    public static final class Tracker {
        private static final class S { long start, last, trip; }
        private final Map<String, S> open = new LinkedHashMap<>();
        private final Set<String> dutyPkgs = new LinkedHashSet<>();

        private void close(String pkg, S s, long at, List<Seg> out) {
            at = Math.max(at, s.start);
            if (s.trip > 0) out.add(new Seg(pkg, s.trip, Math.max(at, s.trip), true));
            out.add(new Seg(pkg, s.start, at, false));
        }

        /** Closes every session idle too long. idleMs for apps without a readable duty label, dutyIdleMs for those with one. 0 = never (not advised). */
        public List<Seg> sweep(long now, long idleMs, long dutyIdleMs) {
            List<Seg> out = new ArrayList<>();
            for (java.util.Iterator<Map.Entry<String, S>> it = open.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<String, S> e = it.next();
                long lim = dutyPkgs.contains(e.getKey()) ? dutyIdleMs : idleMs;
                if (lim > 0 && now - e.getValue().last >= lim) { close(e.getKey(), e.getValue(), e.getValue().last, out); it.remove(); }
            }
            return out;
        }

        /** The app was in the foreground / showed an event. Opens a session only for apps with no readable duty label. */
        public List<Seg> seen(String pkg, long now, long idleMs, long dutyIdleMs) {
            List<Seg> out = sweep(now, idleMs, dutyIdleMs);
            S s = open.get(pkg);
            if (s != null) s.last = Math.max(s.last, now);
            else if (!dutyPkgs.contains(pkg)) { s = new S(); s.start = s.last = now; open.put(pkg, s); }
            return out;
        }

        /** The app's own online/offline label was read. */
        public List<Seg> duty(String pkg, boolean online, long now, long idleMs, long dutyIdleMs) {
            List<Seg> out = sweep(now, idleMs, dutyIdleMs);
            dutyPkgs.add(pkg);
            S s = open.get(pkg);
            if (online) {
                if (s == null) { s = new S(); s.start = s.last = now; open.put(pkg, s); } else s.last = Math.max(s.last, now);
            } else if (s != null) { close(pkg, s, now, out); open.remove(pkg); }
            return out;
        }

        /** A ride started or ended in this app. Ignored when the app is not online. */
        public List<Seg> trip(String pkg, boolean on, long now) {
            List<Seg> out = new ArrayList<>();
            S s = open.get(pkg);
            if (s == null) return out;
            s.last = Math.max(s.last, now);
            if (on && s.trip == 0) s.trip = now;
            else if (!on && s.trip > 0) { out.add(new Seg(pkg, s.trip, Math.max(now, s.trip), true)); s.trip = 0; }
            return out;
        }

        /** Service stopping or driver pressed Stop: close everything, at the last time seen (atLast) or at now. */
        public List<Seg> closeAll(long now, boolean atLast) {
            List<Seg> out = new ArrayList<>();
            for (Map.Entry<String, S> e : open.entrySet()) close(e.getKey(), e.getValue(), atLast ? e.getValue().last : now, out);
            open.clear();
            return out;
        }

        public boolean isOpen(String pkg) { return open.containsKey(pkg); }
        public int openCount() { return open.size(); }

        /** Text form for SharedPreferences: "pkg,start,last,trip;...|pkg,pkg" (second part = apps whose duty label is known). */
        public String save() {
            StringBuilder b = new StringBuilder();
            for (Map.Entry<String, S> e : open.entrySet())
                b.append(b.length() > 0 ? ";" : "").append(e.getKey()).append(',').append(e.getValue().start).append(',').append(e.getValue().last).append(',').append(e.getValue().trip);
            b.append('|');
            boolean first = true;
            for (String p : dutyPkgs) { b.append(first ? "" : ",").append(p); first = false; }
            return b.toString();
        }

        public static Tracker load(String s) {
            Tracker t = new Tracker();
            if (s == null) return t;
            String[] parts = s.split("\\|", -1);
            for (String p : parts[0].split(";")) {
                String[] x = p.split(",");
                if (x.length != 4) continue;
                try {
                    S v = new S(); v.start = Long.parseLong(x[1]); v.last = Long.parseLong(x[2]); v.trip = Long.parseLong(x[3]);
                    if (!x[0].isEmpty()) t.open.put(x[0], v);
                } catch (NumberFormatException e) { /* skip a damaged entry */ }
            }
            if (parts.length > 1) for (String p : parts[1].split(",")) if (!p.isEmpty()) t.dutyPkgs.add(p);
            return t;
        }
    }

    // ---------- distance from location ----------
    /**
     * Adds up distance between successive points. A point closer than minMoveM to the last kept point is ignored (standing still
     * drifts), and a point that would need more than maxSpeedKmh is ignored (a jump, not driving). Call start() when a session opens
     * and stop feeding when it closes; nothing is accumulated outside a session.
     */
    public static final class Gps {
        private final double minMoveM, maxSpeedKmh;
        private boolean has; private double lat, lon; private long t;
        public double km;
        public Gps(double minMoveM, double maxSpeedKmh) { this.minMoveM = minMoveM; this.maxSpeedKmh = maxSpeedKmh; }

        public void start() { has = false; }

        /** Returns the km added by this point (0 if it was filtered out). */
        public double feed(double la, double lo, long time) {
            if (!has) { has = true; lat = la; lon = lo; t = time; return 0; }
            double m = meters(lat, lon, la, lo);
            long dt = time - t;
            if (dt <= 0 || m < minMoveM) return 0;
            if (maxSpeedKmh > 0 && m / 1000.0 / (dt / 3600000.0) > maxSpeedKmh) return 0;
            lat = la; lon = lo; t = time;
            km += m / 1000.0;
            return m / 1000.0;
        }

        static double meters(double la1, double lo1, double la2, double lo2) {
            double r = 6371000, p1 = Math.toRadians(la1), p2 = Math.toRadians(la2);
            double dp = p2 - p1, dl = Math.toRadians(lo2 - lo1);
            double a = Math.sin(dp / 2) * Math.sin(dp / 2) + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
            return 2 * r * Math.asin(Math.min(1, Math.sqrt(a)));
        }
    }

    // ---------- the day's totals ----------
    /** Km per litre for a ride type, from the driver's own settings. */
    public interface Mileage { double of(String type); }

    /** One accepted ride, as read from the offers table. */
    public static final class RideIn {
        public final double km, fare; public final int mins; public final String type;
        public RideIn(double km, double fare, int mins, String type) { this.km = km; this.fare = fare; this.mins = mins; this.type = type; }
    }

    /** One card: one app on one day. Times in ms, money in rupees. */
    public static final class Row {
        public String day, app;
        public long onlineMs, tripMs, tripEstMs;
        public double gpsKm, km, earned, fuelL, fuelCost;
        public int rides;
        public String kmSource = "none"; // "rides", "gps" or "none"
        public Row(String day, String app) { this.day = day; this.app = app; }
        /** Time on trips: the tracked time if there is any, otherwise the estimate from the rides' own minutes. */
        public long trip() { return tripMs > 0 ? tripMs : tripEstMs; }
    }

    /**
     * Fills km, rides, earned, fuel and source on the row. Km comes from the rides (pickup + drop) when there are any,
     * else from the location total, else it is 0. Fuel litres = km / mileage, cost = litres * price; with ride km each ride uses its own
     * type's mileage, with location km the day's most common ride type (defType if none).
     */
    public static void finish(Row r, List<RideIn> rides, Mileage m, double price, String defType) {
        double rk = 0, lit = 0, earn = 0; long est = 0;
        int n = 0;
        Map<String, Integer> types = new LinkedHashMap<>();
        for (RideIn x : rides) {
            n++; earn += x.fare; rk += x.km;
            if (x.mins > 0) est += x.mins * 60000L;
            double mi = m.of(x.type);
            if (mi > 0) lit += x.km / mi;
            Integer c = types.get(x.type); types.put(x.type, c == null ? 1 : c + 1);
        }
        r.rides = n; r.earned = earn; r.tripEstMs = est;
        if (rk > 0) { r.km = rk; r.kmSource = "rides"; r.fuelL = lit; }
        else if (r.gpsKm > 0) {
            String t = defType; int best = 0;
            for (Map.Entry<String, Integer> e : types.entrySet()) if (e.getValue() > best) { best = e.getValue(); t = e.getKey(); }
            double mi = m.of(t);
            r.km = r.gpsKm; r.kmSource = "gps"; r.fuelL = mi > 0 ? r.km / mi : 0;
        } else { r.km = 0; r.kmSource = "none"; r.fuelL = 0; }
        r.fuelCost = r.fuelL * price;
    }

    // ---------- what the driver sees ----------
    /** Card title: "Rapido" from "com.rapido.rider". Pass your own labeller to cards() for nicer names. */
    public static String label(String pkg) {
        String[] p = pkg == null ? new String[0] : pkg.split("\\.");
        String w = p.length > 1 ? p[1] : p.length == 1 ? p[0] : "?";
        return w.isEmpty() ? "?" : Character.toUpperCase(w.charAt(0)) + w.substring(1);
    }

    /** "Rapido: 5h 20m online, 3h 05m on trips, 62.4 km, 9 rides, Rs 1,240, fuel 1.4 L Rs 147". Km from location is marked "(GPS)". */
    public static String summary(Row r, String name) {
        StringBuilder b = new StringBuilder(name).append(": ").append(Sessions.dur(r.onlineMs)).append(" online");
        b.append(", ").append(Sessions.dur(r.trip())).append(" on trips");
        if (r.km > 0) b.append(", ").append(Engine1(r.km)).append(" km").append("gps".equals(r.kmSource) ? " (GPS)" : "");
        b.append(", ").append(r.rides).append(r.rides == 1 ? " ride" : " rides");
        b.append(", \u20b9").append(Math.round(r.earned));
        if (r.fuelL > 0) b.append(", fuel ").append(Engine1(r.fuelL)).append(" L \u20b9").append(Math.round(r.fuelCost));
        return b.toString();
    }

    private static String Engine1(double v) { return String.format(Locale.US, "%.1f", v); }

    /** A card the screen draws: heading (day + app) and the one-line text. */
    public static final class Card {
        public final Row row; public final String title, text;
        Card(Row row, String title, String text) { this.row = row; this.title = title; this.text = text; }
    }

    public interface Namer { String name(String pkg); }

    /** One card per app per day, newest day first, then by app name. Rows with nothing in them are skipped. */
    public static List<Card> cards(List<Row> rows, Namer namer) {
        List<Row> rs = new ArrayList<>();
        for (Row r : rows) if (r.onlineMs > 0 || r.trip() > 0 || r.km > 0 || r.rides > 0) rs.add(r);
        Collections.sort(rs, (a, b) -> a.day.equals(b.day) ? a.app.compareTo(b.app) : b.day.compareTo(a.day));
        List<Card> out = new ArrayList<>();
        for (Row r : rs) {
            String n = namer == null ? label(r.app) : namer.name(r.app);
            out.add(new Card(r, r.day + "  " + n, summary(r, n)));
        }
        return out;
    }
}
