package com.edvenswa.autoaccept;

import java.util.ArrayList;
import java.util.List;

/**
 * Work sessions: one "in,out" pair per stretch on duty, kept as "in,out;in,out;..."
 * (out = 0 while the session is still open). Gross hours = first in to last out of a day, effective hours = the
 * sum of the in-to-out times. Pure Java so it can be tested without a phone.
 */
public class Sessions {
    /** Hours (as typed in Settings) to milliseconds; 0 or less means no limit. */
    public static long cap(double hours) { return hours > 0 ? Math.round(hours * 3600_000) : 0; }
    static final int MAX = 400; // ponytail: oldest pairs fall off; export if long-term history is ever wanted

    /** Day summary. rows are {in, out} clipped to the day, out = now for an open session. */
    public static class Day {
        public final List<long[]> rows = new ArrayList<>();
        public long gross, effective;
        public boolean open;
        public boolean overCap(long capMs) { return capMs > 0 && effective >= capMs; }
    }

    static List<long[]> parse(String s) {
        List<long[]> r = new ArrayList<>();
        if (s == null) return r;
        for (String p : s.split(";")) {
            String[] x = p.split(",");
            if (x.length != 2) continue;
            try { r.add(new long[]{Long.parseLong(x[0].trim()), Long.parseLong(x[1].trim())}); }
            catch (NumberFormatException e) { /* skip a damaged entry */ }
        }
        return r;
    }

    /** New value of the list after auto-accept went on or off. Safe to call twice with the same state. */
    public static String mark(String s, boolean on, long now) {
        List<long[]> r = parse(s);
        long[] last = r.isEmpty() ? null : r.get(r.size() - 1);
        boolean open = last != null && last[1] == 0;
        if (on && !open) r.add(new long[]{now, 0});
        else if (!on && open) last[1] = Math.max(now, last[0]);
        else return s == null ? "" : s;
        while (r.size() > MAX) r.remove(0);
        StringBuilder b = new StringBuilder();
        for (long[] x : r) b.append(b.length() > 0 ? ";" : "").append(x[0]).append(',').append(x[1]);
        return b.toString();
    }

    /**
     * Closes an open last session that cannot still be running: the service is not connected, or the driver app was last seen more than idleMs ago.
     * It ends at drvLast (the last time the driver app was seen); if that is 0 or not after the start, the session never really happened and is dropped.
     */
    public static String repair(String s, long now, boolean connected, long drvLast, long idleMs) {
        List<long[]> r = parse(s);
        if (r.isEmpty()) return s == null ? "" : s;
        long[] last = r.get(r.size() - 1);
        if (last[1] != 0) return s;
        boolean plausible = connected && drvLast > 0 && drvLast >= last[0] && (idleMs <= 0 || now - drvLast < idleMs);
        if (plausible) return s;
        if (drvLast > last[0]) last[1] = drvLast; else r.remove(r.size() - 1);
        StringBuilder b = new StringBuilder();
        for (long[] x : r) b.append(b.length() > 0 ? ";" : "").append(x[0]).append(',').append(x[1]);
        return b.toString();
    }

    public static Day day(String s, long start, long end, long now) { return day(s, start, end, now, 0, 0); }

    /** As above, but an open session never counts past drvLast + idleMs (the last sign of life plus the idle limit); idleMs 0 = no such limit. */
    public static Day day(String s, long start, long end, long now, long drvLast, long idleMs) {
        Day d = new Day();
        long first = 0, lastOut = 0;
        for (long[] x : parse(s)) {
            boolean op = x[1] == 0;
            long until = now;
            if (op && idleMs > 0) until = Math.min(now, Math.max(x[0], drvLast >= x[0] ? drvLast + idleMs : x[0]));
            long in = Math.max(x[0], start), out = Math.min(op ? until : x[1], end);
            if (out <= in) continue;
            d.rows.add(new long[]{in, out});
            d.effective += out - in;
            if (first == 0) first = in;
            lastOut = out;
            if (op && x[0] < end) d.open = true;
        }
        d.gross = first == 0 ? 0 : lastOut - first;
        return d;
    }

    /** "2h 05m", "45m", "0m". */
    public static String dur(long ms) {
        long m = Math.round(ms / 60000.0);
        return m >= 60 ? (m / 60) + "h " + String.format("%02d", m % 60) + "m" : m + "m";
    }
}
