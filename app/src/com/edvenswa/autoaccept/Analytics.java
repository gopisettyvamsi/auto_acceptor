package com.edvenswa.autoaccept;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Insights computed from the driver's own history, on the phone. Pure Java (no Android classes) so it runs in a JVM test.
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

    /** Per app. The phone only tracks online time overall, not per app, so each app uses its ride minutes. */
    public static List<Group> byApp(List<Row> rides) {
        Map<String, Group> m = new LinkedHashMap<>();
        for (Row r : rides) {
            String k = r.app.isEmpty() ? "?" : r.app;
            Group g = m.get(k); if (g == null) { g = new Group(); g.label = k; m.put(k, g); }
            g.add(r);
        }
        List<Group> out = new ArrayList<>(m.values());
        for (Group g : out) g.setHours(0);
        Collections.sort(out, (a, b) -> Double.compare(b.net(), a.net()));
        return out;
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

    // ---------- acceptance and the rules that skip rides ----------

    /** Offered, accepted and the rate (NaN when nothing was offered). */
    public static final class Acceptance {
        public int offered, accepted; public double rate() { return offered > 0 ? 100.0 * accepted / offered : Double.NaN; }
    }

    public static Acceptance acceptance(List<Row> offers) {
        Acceptance a = new Acceptance();
        for (Row o : offers) { a.offered++; if (o.accepted) a.accepted++; }
        return a;
    }

    /** The reason with its numbers removed: "Fare ₹35 is below your minimum of ₹40" becomes "Fare ₹# is below your minimum of ₹#". */
    public static String normalize(String reason) {
        if (reason == null) return "";
        String s = reason.replaceAll("₹?\\d+(?:[.,:]\\d+)*(?:\\s?(?:km|min|m|h)\\b)?", "#");
        return s.replaceAll("\\s+", " ").trim();
    }

    /** The rule family of a reason: a short English name for the known reasons, else the normalised text itself. */
    public static String family(String reason) {
        String n = normalize(reason), l = n.toLowerCase(Locale.ROOT);
        if (l.isEmpty()) return "";
        if (l.contains("break")) return "Break";
        if (l.contains("not shown")) return "Distance not shown";
        if (l.startsWith("fare") && l.contains("reject range")) return "Reject fare range";
        if (l.startsWith("fare") && l.contains("above")) return "Maximum fare";
        if (l.startsWith("fare")) return "Minimum fare";
        if (l.contains("per hour")) return "Profit per hour";
        if (l.contains("per km") && l.startsWith("profit")) return "Profit per km";
        if (l.startsWith("profit")) return "Minimum profit";
        if (l.contains("pays") && l.contains("per km")) return "Earnings per km";
        if (l.contains("earnings per km")) return "Earnings per km";
        if (l.startsWith("trip") || l.contains("trip length")) return "Trip length";
        if (l.startsWith("ride takes")) return "Ride time";
        if (l.contains("daily limit")) return "Daily limit";
        if (l.contains("daily goal")) return "Daily goal";
        if (l.contains("shift hours")) return "Shift hours";
        if (l.contains("worked more")) return "Hours worked";
        if (l.contains("from your base")) return "Area from base";
        if (l.contains("ride score")) return "Ride score";
        if (l.startsWith("pickup")) return "Pickup distance";
        if (l.startsWith("drop")) return "Drop distance";
        return n;
    }

    public static final class Count { public final String name; public final int n; Count(String name, int n) { this.name = name; this.n = n; } }

    /** Skipped offers grouped by rule family, the most frequent first. Offers that were accepted or have no reason are not counted. */
    public static List<Count> skipFamilies(List<Row> offers) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (Row o : offers) {
            if (o.accepted || o.reason.isEmpty()) continue;
            String f = family(o.reason);
            Integer c = m.get(f); m.put(f, c == null ? 1 : c + 1);
        }
        List<Count> out = new ArrayList<>();
        for (Map.Entry<String, Integer> e : m.entrySet()) out.add(new Count(e.getKey(), e.getValue()));
        Collections.sort(out, (a, b) -> b.n - a.n);
        return out;
    }

    // ---------- best hours and areas ----------

    /** Rides grouped by hour of the day (24 groups, label "0".."23"). Hours come from the rides' minutes. */
    public static Group[] byHour(List<Row> rides) {
        Group[] g = new Group[24];
        for (int i = 0; i < 24; i++) { g[i] = new Group(); g[i].label = String.valueOf(i); }
        Calendar c = Calendar.getInstance();
        for (Row r : rides) { c.setTimeInMillis(r.ts); g[c.get(Calendar.HOUR_OF_DAY)].add(r); }
        for (Group x : g) x.setHours(0);
        return g;
    }

    /** The hour with the best net per ride, or -1 when no hour has at least minSample rides. Net per ride needs no time data, so it ranks fairly. */
    public static int bestHour(Group[] byHour, int minSample) {
        int best = -1;
        for (int h = 0; h < byHour.length; h++) {
            if (byHour[h].rides < Math.max(1, minSample)) continue;
            if (best < 0 || byHour[h].netPerRide() > byHour[best].netPerRide()) best = h;
        }
        return best;
    }

    /**
     * A pickup area from a saved address: the comma-separated part that sits `fromEnd` places from the end, after dropping
     * pin codes, "India" and house numbers (e.g. fromEnd 2 on "12, MG Road, Indiranagar, Bengaluru, 560038" gives "Indiranagar"... see tests).
     * The app only keeps the address text shown on the card, so this is a best guess at the locality; "" when there is nothing usable.
     */
    public static String area(String addr, int fromEnd) {
        if (addr == null || addr.trim().isEmpty()) return "";
        List<String> parts = new ArrayList<>();
        for (String p : addr.split(",")) {
            String t = p.trim();
            if (t.isEmpty() || t.matches("[\\d\\s-]+") || t.equalsIgnoreCase("india")) continue;
            parts.add(t);
        }
        if (parts.isEmpty()) return "";
        int i = parts.size() - Math.max(1, fromEnd);
        return parts.get(Math.max(0, i));
    }

    /** Areas with at least minSample rides, best net per ride first. Rides with no area are left out (and not counted). */
    public static List<Group> bestAreas(List<Row> rides, int minSample) {
        Map<String, Group> m = new LinkedHashMap<>();
        for (Row r : rides) {
            if (r.area.isEmpty()) continue;
            Group g = m.get(r.area); if (g == null) { g = new Group(); g.label = r.area; m.put(r.area, g); }
            g.add(r);
        }
        List<Group> out = new ArrayList<>();
        for (Group g : m.values()) if (g.rides >= Math.max(1, minSample)) { g.setHours(0); out.add(g); }
        Collections.sort(out, (a, b) -> Double.compare(b.netPerRide(), a.netPerRide()));
        return out;
    }

    /** The sample size setting ("insight_min" as saved text) or the fallback when it is empty or not a number. */
    public static int minSample(String setting, int fallback) {
        try { int v = Integer.parseInt(setting.trim()); return v > 0 ? v : fallback; } catch (Exception e) { return fallback; }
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

    /** A plain-text summary that is safe to share (no addresses, no names). */
    public static String summaryText(String title, Group all, Acceptance acc, List<Group> apps, List<Count> skips, int bestHour, int topSkips) {
        StringBuilder b = new StringBuilder(title).append('\n');
        b.append("Rides: ").append(all.rides).append("  Earned: ").append(money(all.gross)).append("  Fuel: ").append(money(all.fuel))
         .append("  Net: ").append(money(all.net())).append('\n');
        b.append("Per hour: ").append(money(all.netPerHour())).append(" net (hours from ").append(all.hoursSource).append(")  Per km: ").append(money(all.netPerKm())).append(" net\n");
        b.append("Accepted: ").append(acc.accepted).append(" of ").append(acc.offered).append(acc.offered > 0 ? " (" + num(acc.rate(), 0) + "%)" : "").append('\n');
        for (Group g : apps) b.append(g.label).append(": ").append(g.rides).append(" rides, net ").append(money(g.net())).append(", ").append(money(g.netPerKm())).append("/km\n");
        for (int i = 0; i < skips.size() && i < topSkips; i++) b.append("Skipped by ").append(skips.get(i).name).append(": ").append(skips.get(i).n).append('\n');
        b.append(bestHour >= 0 ? "Best hour: " + bestHour + ":00\n" : "Best hour: not enough rides yet\n");
        return b.toString();
    }
}
