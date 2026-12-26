package com.edvenswa.autoaccept;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Insights computed from the rider's own history, on the phone. Pure Java (no Android classes) so it runs in a JVM test.
 * Rides (what was accepted and earned) and offers (everything seen, with the reason it was skipped) come in as lists of Row.
 * Nothing here has a built-in threshold: minimum sample sizes, periods and the area rule are parameters. Anything that cannot
 * be worked out (no hours, no distance, too few rides) comes back as NaN or -1, never as a made-up number; use text() to show it.
 */
public final class Analytics {
    private Analytics() { }

    public static final int DAY = 0, WEEK = 1, MONTH = 2;

    /** One ride or one offer. Use NaN for an unknown distance, -1 for unknown minutes, "" for no area/reason. fuel = fuel + upkeep cost of the trip. */
    public static final class Row {
        public long ts; public String app = "", type = "Bike", reason = "", area = "";
        public double fare, pickupKm = Double.NaN, dropKm = Double.NaN, fuel; public int mins = -1; public boolean accepted;
        public Row() { }
        public Row(long ts, String app, String type, double fare, double pickupKm, double dropKm, int mins, double fuel, boolean accepted, String reason, String area) {
            this.ts = ts; this.app = app == null ? "" : app; this.type = type == null ? "Bike" : type; this.fare = fare; this.pickupKm = pickupKm;
            this.dropKm = dropKm; this.mins = mins; this.fuel = fuel; this.accepted = accepted; this.reason = reason == null ? "" : reason; this.area = area == null ? "" : area;
        }
        public double km() { return (Double.isNaN(pickupKm) ? 0 : pickupKm) + (Double.isNaN(dropKm) ? 0 : dropKm); }
    }

    /** Totals for one group of rides (an app, a day, an hour, an area). */
    public static final class Group {
        public String label = ""; public int rides, ridesWithMins; public double gross, fuel, km, rideMins, hours; public String hoursSource = "none";
        public double net() { return gross - fuel; }
        public double grossPerHour() { return hours > 0 ? gross / hours : Double.NaN; }
        public double netPerHour() { return hours > 0 ? net() / hours : Double.NaN; }
        public double grossPerKm() { return km > 0 ? gross / km : Double.NaN; }
        public double netPerKm() { return km > 0 ? net() / km : Double.NaN; }
        public double netPerRide() { return rides > 0 ? net() / rides : Double.NaN; }
        void add(Row r) {
            rides++; gross += r.fare; fuel += r.fuel; km += r.km();
            if (r.mins > 0) { rideMins += r.mins; ridesWithMins++; }
        }
        /** Hours: the phone's online time when given, else the minutes the rides themselves took (shorter than real working time). */
        void setHours(double online) {
            if (online > 0) { hours = online; hoursSource = "online"; }
            else if (rideMins > 0) { hours = rideMins / 60.0; hoursSource = "rides"; }
            else { hours = 0; hoursSource = "none"; }
        }
    }

    // ---------- earnings per hour and per km ----------

    public static Group total(List<Row> rides, double onlineHours) {
        Group g = new Group(); g.label = "All";
        for (Row r : rides) g.add(r);
        g.setHours(onlineHours);
        return g;
    }

    /** Start-of-period key: midnight, Monday midnight or the 1st of the month (local time). */
    public static long periodStart(long ts, int period) {
        Calendar c = Calendar.getInstance(); c.setTimeInMillis(ts);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        if (period == MONTH) c.set(Calendar.DAY_OF_MONTH, 1);
        else if (period == WEEK) c.add(Calendar.DAY_OF_YEAR, -((c.get(Calendar.DAY_OF_WEEK) + 5) % 7));
        return c.getTimeInMillis();
    }

    /**
     * Per day / week / month, oldest first. onlineMsByDay (day start -> online milliseconds, may be null) gives the real hours;
     * a period with none of it falls back to the rides' own minutes.
     */
    public static List<Group> byPeriod(List<Row> rides, int period, Map<Long, Long> onlineMsByDay) {
        TreeMap<Long, Group> m = new TreeMap<>();
        for (Row r : rides) {
            long k = periodStart(r.ts, period);
            Group g = m.get(k); if (g == null) { g = new Group(); g.label = String.valueOf(k); m.put(k, g); }
            g.add(r);
        }
        double[] online = new double[1];
        List<Group> out = new ArrayList<>();
        for (Map.Entry<Long, Group> e : m.entrySet()) {
            online[0] = 0;
            if (onlineMsByDay != null) for (Map.Entry<Long, Long> d : onlineMsByDay.entrySet())
                if (periodStart(d.getKey(), period) == e.getKey()) online[0] += d.getValue() / 3600000.0;
            e.getValue().setHours(online[0]);
            out.add(e.getValue());
        }
        return out;
    }

    // ---------- acceptance ----------

    /** Offered, accepted and the rate (NaN when nothing was offered). */
    public static final class Acceptance {
        public int offered, accepted; public double rate() { return offered > 0 ? 100.0 * accepted / offered : Double.NaN; }
    }

    public static Acceptance acceptance(List<Row> offers) {
        Acceptance a = new Acceptance();
        for (Row o : offers) { a.offered++; if (o.accepted) a.accepted++; }
        return a;
    }

    // ---------- showing numbers and exporting ----------

    /** "₹123", or "–" when the value is unknown. Never prints NaN or Infinity. */
    public static String money(double v) {
        return Double.isNaN(v) || Double.isInfinite(v) ? "–" : (v < 0 ? "-₹" : "₹") + Math.round(Math.abs(v));
    }

    public static String num(double v, int dp) {
        return Double.isNaN(v) || Double.isInfinite(v) ? "–" : String.format(Locale.US, "%." + dp + "f", v);
    }

    /** One CSV cell, RFC 4180 quoted when needed. Text starting with = + - @ (or a tab/CR) gets a leading ' so a spreadsheet cannot run it as a formula. */
    public static String cell(String s) {
        if (s == null) return "";
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0)
            s = "\"" + s.replace("\"", "\"\"") + "\"";
        return s;
    }

    private static String numCell(double v, int dp) { return Double.isNaN(v) || Double.isInfinite(v) ? "" : String.format(Locale.US, "%." + dp + "f", v); }

    /** The rides as CSV (header first), oldest or newest as given. Numbers are written as plain numbers (a negative net is not treated as a formula). */
    public static String csv(List<Row> rides, String dateFmtPattern) {
        StringBuilder b = new StringBuilder("time,app,type,fare,pickup_km,drop_km,minutes,fuel_cost,net,area\r\n");
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(dateFmtPattern, Locale.US);
        for (Row r : rides) {
            b.append(cell(f.format(new java.util.Date(r.ts)))).append(',').append(cell(r.app)).append(',').append(cell(r.type)).append(',')
             .append(numCell(r.fare, 2)).append(',').append(numCell(r.pickupKm, 2)).append(',').append(numCell(r.dropKm, 2)).append(',')
             .append(r.mins >= 0 ? String.valueOf(r.mins) : "").append(',').append(numCell(r.fuel, 2)).append(',').append(numCell(r.fare - r.fuel, 2)).append(',')
             .append(cell(r.area)).append("\r\n");
        }
        return b.toString();
    }
}
