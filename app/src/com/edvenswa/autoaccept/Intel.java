package com.edvenswa.autoaccept;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The driver's own numbers turned into guidance: busy hours, an earnings range, "what if I changed this rule" and rule suggestions.
 * Everything here works on the driver's saved offers and rides on the phone. It is plain arithmetic, not a trained model, and it only
 * speaks once there is enough data. It never changes a setting by itself.
 */
final class Intel {
    private Intel() { }

    /** An offer the driver saw. reason is why the filters turned it away (null = it passed). */
    static final class Offer {
        long ts; double fare; Double pickup, drop; int mins = -1; String type = "Bike"; String reason; boolean accepted;
        Offer() { }
        Offer(long ts, double fare, Double pickup, Double drop, int mins, String type, String reason, boolean accepted) {
            this.ts = ts; this.fare = fare; this.pickup = pickup; this.drop = drop; this.mins = mins; this.type = type; this.reason = reason; this.accepted = accepted;
        }
        double km() { return (pickup == null ? 0 : pickup) + (drop == null ? 0 : drop); }
    }

    static long dayStart(long ts) {
        Calendar c = Calendar.getInstance(); c.setTimeInMillis(ts);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    // ---------- demand: how many offers, and what fares, to expect in each hour ----------
    static final int MIN_DAYS = 3, MIN_OFFERS = 20;

    static final class Demand {
        final double[] offers = new double[24], fare = new double[24];   // expected offers in that hour, average fare
        int days, sameWeekdayDays; boolean enough;
        /** The hours with the most offers, best first (at most n, only hours with some offers). */
        List<Integer> best(int n) {
            Integer[] hs = new Integer[24];
            for (int i = 0; i < 24; i++) hs[i] = i;
            Arrays.sort(hs, (a, b) -> Double.compare(offers[b], offers[a]));
            List<Integer> out = new ArrayList<>();
            for (int i = 0; i < n && offers[hs[i]] > 0; i++) out.add(hs[i]);
            return out;
        }
    }

    /**
     * Expected offers per hour for the weekday of `today`: the same weekday's history, blended with all days
     * (the same weekday counts for more as it has more days behind it). Only days the app saw at least one offer count as days.
     * Offers are only seen while the app is on, so this is "offers you tend to get", not the city's real demand.
     */
    static Demand demand(List<Offer> offers, Calendar today) {
        Demand d = new Demand();
        Map<Long, int[]> perDay = new HashMap<>();            // day -> offers per hour
        Map<Long, double[]> fareDay = new HashMap<>();        // day -> fare per hour
        Calendar c = Calendar.getInstance();
        for (Offer o : offers) {
            long day = dayStart(o.ts);
            c.setTimeInMillis(o.ts);
            int h = c.get(Calendar.HOUR_OF_DAY);
            int[] n = perDay.get(day); if (n == null) { n = new int[24]; perDay.put(day, n); fareDay.put(day, new double[24]); }
            n[h]++; fareDay.get(day)[h] += o.fare;
        }
        d.days = perDay.size();
        d.enough = d.days >= MIN_DAYS && offers.size() >= MIN_OFFERS;
        int wd = today.get(Calendar.DAY_OF_WEEK);
        double[] allN = new double[24], allF = new double[24], wdN = new double[24], wdF = new double[24];
        for (Map.Entry<Long, int[]> e : perDay.entrySet()) {
            c.setTimeInMillis(e.getKey());
            boolean same = c.get(Calendar.DAY_OF_WEEK) == wd;
            if (same) d.sameWeekdayDays++;
            for (int h = 0; h < 24; h++) {
                allN[h] += e.getValue()[h]; allF[h] += fareDay.get(e.getKey())[h];
                if (same) { wdN[h] += e.getValue()[h]; wdF[h] += fareDay.get(e.getKey())[h]; }
            }
        }
        if (d.days == 0) return d;
        double w = d.sameWeekdayDays;
        for (int h = 0; h < 24; h++) {
            double rateAll = allN[h] / d.days, rateWd = w > 0 ? wdN[h] / w : 0;
            d.offers[h] = (w * rateWd + 2 * rateAll) / (w + 2);
            double fAll = allN[h] > 0 ? allF[h] / allN[h] : 0, fWd = wdN[h] > 0 ? wdF[h] / wdN[h] : fAll;
            d.fare[h] = wdN[h] > 0 ? (wdN[h] * fWd + 2 * fAll) / (wdN[h] + 2) : fAll;
        }
        return d;
    }

    // ---------- earnings forecast ----------
    /** low / expected / high for a day, from past daily totals (today excluded by the caller). Null when there are fewer than 3 days. */
    static double[] earnings(Map<Long, Double> perDay, Calendar today) {
        if (perDay.size() < 3) return null;
        int wd = today.get(Calendar.DAY_OF_WEEK);
        List<Double> same = new ArrayList<>(), all = new ArrayList<>();
        Calendar c = Calendar.getInstance();
        for (Map.Entry<Long, Double> e : new TreeMap<>(perDay).entrySet()) {   // oldest first
            all.add(e.getValue());
            c.setTimeInMillis(e.getKey());
            if (c.get(Calendar.DAY_OF_WEEK) == wd) same.add(e.getValue());
        }
        List<Double> use = same.size() >= 2 ? same : all;
        if (use.size() > 6) use = use.subList(use.size() - 6, use.size());
        double ew = use.get(0), lo = use.get(0), hi = use.get(0);
        for (int i = 1; i < use.size(); i++) { ew = 0.4 * use.get(i) + 0.6 * ew; lo = Math.min(lo, use.get(i)); hi = Math.max(hi, use.get(i)); }
        return new double[]{lo, ew, hi};
    }

    // ---------- what if: the saved offers, run through the same rules with some settings changed ----------
    /** Settings with a few values replaced; never writes. */
    static final class Overlay implements SharedPreferences {
        final SharedPreferences base; final Map<String, Object> over = new HashMap<>();
        Overlay(SharedPreferences base) { this.base = base; }
        Overlay with(String k, Object v) { over.put(k, v instanceof Boolean ? v : String.valueOf(v)); return this; }
        public Map<String, ?> getAll() { Map<String, Object> m = new HashMap<>(base.getAll()); m.putAll(over); return m; }
        public String getString(String k, String d) { return over.containsKey(k) ? (String) over.get(k) : base.getString(k, d); }
        public Set<String> getStringSet(String k, Set<String> d) { return base.getStringSet(k, d); }
        public int getInt(String k, int d) { return base.getInt(k, d); }
        public long getLong(String k, long d) { return base.getLong(k, d); }
        public float getFloat(String k, float d) { return base.getFloat(k, d); }
        public boolean getBoolean(String k, boolean d) { return over.containsKey(k) ? (Boolean) over.get(k) : base.getBoolean(k, d); }
        public boolean contains(String k) { return over.containsKey(k) || base.contains(k); }
        public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }
        public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }
        public Editor edit() { throw new UnsupportedOperationException("what-if never writes settings"); }
    }

    static final class Result {
        int offers, accepted; double fare, km;
        double perKm() { return km > 0 ? fare / km : 0; }
        double acceptedShare() { return offers == 0 ? 0 : accepted / (double) offers; }
    }

    /**
     * How many of these offers the rules would take, and what they would pay. Daily limits, working hours, the base radius and a break
     * are not replayed (they depend on the day, not on the offer); the Go To / Stay In priority only orders offers, so it is not replayed either.
     */
    static Result replay(SharedPreferences sp, Map<String, String> changes, List<Offer> offers) {
        Overlay o = new Overlay(sp).with("break_on", false).with("goal_stop", false);
        for (String k : new String[]{"dayrides", "daykm", "maxhrs", "radius"}) o.with(k, "0");
        for (Map.Entry<String, String> e : changes.entrySet()) {
            o.with(e.getKey(), e.getValue());
            for (String s : Engine_SLOTS) o.with("tp_" + s + "_" + e.getKey(), e.getValue());   // the change applies in every time profile
        }
        Result r = new Result();
        Calendar c = Calendar.getInstance();
        for (Offer x : offers) {
            r.offers++;
            c.setTimeInMillis(x.ts);
            if (Engine.decide(o, x.fare, x.pickup, x.drop, x.mins, x.type, -1, Engine.Day::new, c) == null) { r.accepted++; r.fare += x.fare; r.km += x.km(); }
        }
        return r;
    }
    private static final String[] Engine_SLOTS = {"peak", "night", "weekend"};

    // ---------- suggestions ----------
    static final class Suggestion {
        String key, label; double from, to; Result before, after;
    }

    static final int MIN_OFFERS_TO_SUGGEST = 30;

    /**
     * Tries raising the minimum fare and the minimum earnings per km to values taken from the driver's own offers, and proposes the
     * one that raises earnings per km the most while still taking at least 75% of the rides and 85% of the fare. At most one per setting.
     */
    static List<Suggestion> suggest(SharedPreferences sp, List<Offer> offers) {
        List<Suggestion> out = new ArrayList<>();
        if (offers.size() < MIN_OFFERS_TO_SUGGEST) return out;
        Result now = replay(sp, new HashMap<String, String>(), offers);
        if (now.accepted < 10 || now.perKm() <= 0) return out;
        String[][] knobs = {{"perkm", "Minimum earnings per km (₹)"}, {"fare", "Minimum fare (₹)"}};
        for (String[] knob : knobs) {
            boolean perKm = knob[0].equals("perkm");
            List<Double> vals = new ArrayList<>();
            for (Offer x : offers) {
                double v = perKm ? (x.km() > 0 ? x.fare / x.km() : Double.NaN) : x.fare;
                if (!Double.isNaN(v)) vals.add(v);
            }
            if (vals.size() < MIN_OFFERS_TO_SUGGEST) continue;
            Collections.sort(vals);
            double current = Engine.pref(sp, knob[0], 0), step = perKm ? 0.5 : 5;
            Suggestion best = null;
            for (int p = 10; p <= 50; p += 10) {
                double cand = Math.round(vals.get(Math.min(vals.size() - 1, vals.size() * p / 100)) / step) * step;
                if (cand <= current) continue;
                Map<String, String> ch = new HashMap<>();
                ch.put(knob[0], Engine.num(cand, 1));
                Result r = replay(sp, ch, offers);
                boolean keeps = r.accepted >= 0.75 * now.accepted && r.fare >= 0.85 * now.fare;
                boolean better = r.perKm() >= now.perKm() * 1.05;
                if (keeps && better && (best == null || r.perKm() > best.after.perKm())) {
                    best = new Suggestion(); best.key = knob[0]; best.label = knob[1]; best.from = current; best.to = cand; best.before = now; best.after = r;
                }
            }
            if (best != null) out.add(best);
        }
        return out;
    }
}
