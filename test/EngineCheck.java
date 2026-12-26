package com.edvenswa.autoaccept;

import android.content.SharedPreferences;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Every filter in Engine.decide: one case that must pass, one that must be turned away with the right reason, plus the money formulas.
 * Run: test/run.ps1   (or see its javac/java lines)
 */
public class EngineCheck {
    static class Fake implements SharedPreferences {
        final Map<String, Object> m = new HashMap<>();
        Fake set(String k, Object v) { m.put(k, v instanceof Boolean ? v : String.valueOf(v)); return this; }
        public Map<String, ?> getAll() { return new HashMap<>(m); }
        public String getString(String k, String d) { Object v = m.get(k); return v == null ? d : (String) v; }
        public Set<String> getStringSet(String k, Set<String> d) { return d; }
        public int getInt(String k, int d) { return d; }
        public long getLong(String k, long d) { return d; }
        public float getFloat(String k, float d) { return d; }
        public boolean getBoolean(String k, boolean d) { Object v = m.get(k); return v == null ? d : (Boolean) v; }
        public boolean contains(String k) { return m.containsKey(k); }
        public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }
        public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }
        public Editor edit() { throw new UnsupportedOperationException(); }
    }

    static final Calendar WED_NOON = new GregorianCalendar(2026, Calendar.NOVEMBER, 25, 12, 0);   // no time profile
    static final Calendar WED_8AM = new GregorianCalendar(2026, Calendar.NOVEMBER, 25, 8, 0);     // peak
    static final Calendar WED_11PM = new GregorianCalendar(2026, Calendar.NOVEMBER, 25, 23, 0);   // night
    static final Calendar SAT_NOON = new GregorianCalendar(2026, Calendar.NOVEMBER, 28, 12, 0);   // weekend
    static int checks = 0;

    static void eq(Object want, Object got, String what) {
        checks++;
        if (want == null ? got != null : !want.equals(got)) throw new AssertionError(what + ": wanted <" + want + "> but got <" + got + ">");
    }

    static String d(Fake sp, Double fare, Double pk, Double dr, int mins, String type, double away, Engine.Day day, Calendar now) {
        return Engine.decide(sp, fare, pk, dr, mins, type, away, () -> day, now);
    }

    /** A 100 rupee, 2 km pickup, 8 km drop bike ride at noon on a Wednesday, no day history. */
    static String r(Fake sp) { return d(sp, 100.0, 2.0, 8.0, 30, "Bike", -1, new Engine.Day(), WED_NOON); }

    static void has(String reason, String part, String what) {
        checks++;
        if (reason == null || !reason.contains(part)) throw new AssertionError(what + ": reason <" + reason + "> should contain <" + part + ">");
    }

    public static void main(String[] a) {
        // no filters set: everything passes
        eq(null, r(new Fake()), "no filters");
        has(r(new Fake().set("break_on", true)), "break", "break mode");

        // minimum fare, and OR mode (fare OR earnings per km)
        has(r(new Fake().set("fare", 120)), "below your minimum of ₹120", "min fare");
        eq(null, r(new Fake().set("fare", 100)), "fare equal to the minimum passes");
        eq(null, r(new Fake().set("fare", 120).set("perkm", 9).set("or_mode", true)), "OR: 10/km beats 9/km although fare is low");
        has(r(new Fake().set("fare", 120).set("perkm", 11).set("or_mode", true)), "below your minimum of ₹120", "OR: neither passes");

        // reject range, max fare
        has(r(new Fake().set("rejlo", 90).set("rejhi", 110)), "reject range", "reject range");
        eq(null, r(new Fake().set("rejlo", 101).set("rejhi", 110)), "outside the reject range");
        has(r(new Fake().set("maxfare", 99)), "above your maximum", "max fare");

        // trip length
        has(r(new Fake().set("mintrip", 11)), "shorter than your minimum", "min trip");
        has(r(new Fake().set("maxtrip", 9)), "longer than your limit", "max trip");
        eq(null, r(new Fake().set("mintrip", 10).set("maxtrip", 10)), "trip exactly on both limits");
        has(d(new Fake().set("mintrip", 1), 100.0, null, null, 30, "Bike", -1, new Engine.Day(), WED_NOON), "Distance not shown", "no distance");

        // ride minutes: unknown (-1) never blocks
        has(r(new Fake().set("maxmins", 20)), "longer than your limit of 20", "max minutes");
        eq(null, d(new Fake().set("maxmins", 20), 100.0, 2.0, 8.0, -1, "Bike", -1, new Engine.Day(), WED_NOON), "unknown minutes");

        // profit after fuel: bike 105/45 = 2.333/km, 10 km -> 23.3, net 76.7
        has(r(new Fake().set("minprofit", 80)), "Profit ₹77 after fuel", "min profit");
        eq(null, r(new Fake().set("minprofit", 76)), "profit above minimum");
        has(r(new Fake().set("minnetkm", 8)), "per km after fuel", "profit per km");
        has(r(new Fake().set("minhr", 200)), "per hour", "profit per hour");   // 76.7 / 0.5 h = 153
        eq(null, r(new Fake().set("minhr", 150)), "profit per hour ok");

        // maintenance per km is part of the cost
        eq(2.3333, Math.round(Engine.costPerKm(new Fake(), "Bike") * 10000) / 10000.0, "bike cost per km");
        eq(3.3333, Math.round(Engine.costPerKm(new Fake().set("maint", 1), "Bike") * 10000) / 10000.0, "maintenance added");
        eq(7.0, Engine.costPerKm(new Fake(), "Car"), "car cost per km");
        eq(2.3333, Math.round(Engine.costPerKm(new Fake(), "Spaceship") * 10000) / 10000.0, "unknown type counts as Bike");

        // daily limits and goal
        Engine.Day busy = new Engine.Day(); busy.rides = 5; busy.km = 40; busy.earned = 900; busy.first = WED_NOON.getTimeInMillis() - 11 * 3600000L;
        has(d(new Fake().set("dayrides", 5), 100.0, 2.0, 8.0, 30, "Bike", -1, busy, WED_NOON), "Daily limit of 5 rides", "daily rides");
        has(d(new Fake().set("daykm", 40), 100.0, 2.0, 8.0, 30, "Bike", -1, busy, WED_NOON), "Daily limit of 40 km", "daily km");
        eq(null, d(new Fake().set("dayrides", 6).set("daykm", 41), 100.0, 2.0, 8.0, 30, "Bike", -1, busy, WED_NOON), "under the daily limits");
        has(d(new Fake().set("goal", 900).set("goal_stop", true), 100.0, 2.0, 8.0, 30, "Bike", -1, busy, WED_NOON), "Daily goal reached", "goal");
        eq(null, d(new Fake().set("goal", 900), 100.0, 2.0, 8.0, 30, "Bike", -1, busy, WED_NOON), "goal without stop switch");
        has(d(new Fake().set("maxhrs", 10), 100.0, 2.0, 8.0, 30, "Bike", -1, busy, WED_NOON), "more than 10 hours", "max working hours");
        eq(null, d(new Fake().set("maxhrs", 12), 100.0, 2.0, 8.0, 30, "Bike", -1, busy, WED_NOON), "under max working hours");
        eq(null, d(new Fake().set("maxhrs", 1), 100.0, 2.0, 8.0, 30, "Bike", -1, new Engine.Day(), WED_NOON), "no rides yet today");

        // shift hours, including one that crosses midnight, and a typo
        has(r(new Fake().set("shift_from", 13).set("shift_to", 20)), "Outside your shift hours", "before shift");
        eq(null, r(new Fake().set("shift_from", 9).set("shift_to", 20)), "inside shift");
        eq(null, d(new Fake().set("shift_from", 20).set("shift_to", 6), 100.0, 2.0, 8.0, 30, "Bike", -1, new Engine.Day(), WED_11PM), "overnight shift, 11 PM");
        has(r(new Fake().set("shift_from", 20).set("shift_to", 6)), "Outside your shift hours", "overnight shift, noon");
        eq(null, r(new Fake().set("shift_from", "abc").set("shift_to", 6)), "typo means no limit");

        // base radius: unknown location never blocks
        has(d(new Fake().set("radius", 3), 100.0, 2.0, 8.0, 30, "Bike", 5.0, new Engine.Day(), WED_NOON), "outside your", "radius");
        eq(null, d(new Fake().set("radius", 3), 100.0, 2.0, 8.0, 30, "Bike", -1, new Engine.Day(), WED_NOON), "unknown location");
        eq(null, d(new Fake().set("radius", 3), 100.0, 2.0, 8.0, 30, "Bike", 3.0, new Engine.Day(), WED_NOON), "exactly on the radius");

        // ride score: net 7.67/km, target 8 -> 47
        eq(47, Engine.score(new Fake(), 100, 10, "Bike"), "score");
        eq(-1, Engine.score(new Fake(), 100, 0, "Bike"), "score without distance");
        has(r(new Fake().set("minscore", 60)), "Ride score 47", "min score");
        eq(null, r(new Fake().set("minscore", 47)), "score equal to the minimum");

        // pickup and drop limits, unknown distances
        has(r(new Fake().set("dist", 1.5)), "Pickup 2 km is farther than your limit of 1.5 km", "max pickup");
        has(d(new Fake().set("dist", 1.5), 100.0, null, 8.0, 30, "Bike", -1, new Engine.Day(), WED_NOON), "Pickup distance not shown", "pickup unknown");
        has(r(new Fake().set("dropmax", 7)), "Drop 8 km is farther", "max drop");
        has(d(new Fake().set("dropmax", 7), 100.0, 2.0, null, 30, "Bike", -1, new Engine.Day(), WED_NOON), "Drop distance not shown", "drop unknown");
        has(r(new Fake().set("dist", 1.5).set("dist_unit", "m")), "2000 m is farther than your limit of 1500 m", "metres are shown when chosen");

        // earnings per km: 100 / 10 km = 10
        has(r(new Fake().set("perkm", 11)), "Pays ₹10.0 per km", "min per km");
        eq(null, r(new Fake().set("perkm", 10)), "per km equal to the minimum");
        has(d(new Fake().set("perkm", 5), 100.0, null, null, 30, "Bike", -1, new Engine.Day(), WED_NOON), "Distance not shown", "per km unknown");
        eq(null, r(new Fake().set("fare", 90).set("perkm", 11).set("or_mode", true)), "OR: fare passes so per km is not needed");

        // time profiles: a blank override falls back to the base value
        Fake tp = new Fake().set("fare", 120).set("tp_peak_fare", 80).set("tp_weekend_fare", 150);
        eq(null, d(tp, 100.0, 2.0, 8.0, 30, "Bike", -1, new Engine.Day(), WED_8AM), "peak override lowers the minimum");
        has(d(tp, 100.0, 2.0, 8.0, 30, "Bike", -1, new Engine.Day(), WED_NOON), "below your minimum of ₹120", "normal hours use the base value");
        has(d(tp, 100.0, 2.0, 8.0, 30, "Bike", -1, new Engine.Day(), SAT_NOON), "below your minimum of ₹150", "weekend override");
        eq("weekend", Engine.slot(SAT_NOON), "slot weekend");
        eq("night", Engine.slot(WED_11PM), "slot night");
        eq("peak", Engine.slot(WED_8AM), "slot peak");
        eq("", Engine.slot(WED_NOON), "slot none");
        eq(120.0, Engine.eff(new Fake().set("fare", 120).set("tp_night_fare", ""), "fare", 0, WED_11PM), "blank override falls back");

        // verdict and distance text
        eq(2, Engine.verdict(8, 8), "verdict worth it");
        eq(1, Engine.verdict(6, 8), "verdict average at 75%");
        eq(0, Engine.verdict(5.9, 8), "verdict low");
        eq(Double.NaN, Engine.perKm(100, null, null), "no distance");
        eq("1.25 km", Engine.fmtDist(new Fake(), 1.25), "km text");
        eq("1250 m", Engine.fmtDist(new Fake().set("dist_unit", "m"), 1.25), "metre text");

        System.out.println("Engine OK (" + checks + " checks)");
    }
}
