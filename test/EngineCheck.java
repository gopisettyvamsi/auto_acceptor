package com.edvenswa.autoaccept;

import android.content.SharedPreferences;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * The rider's rule in Engine.decide (minimum fare, maximum pickup, maximum drop, minimum earning per km), the money formulas,
 * the rating and the one-line summary. Run: test/run.ps1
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

    static int checks = 0;

    static void eq(Object want, Object got, String what) {
        checks++;
        if (want == null ? got != null : !want.equals(got)) throw new AssertionError(what + ": wanted <" + want + "> but got <" + got + ">");
    }

    static void has(String reason, String part, String what) {
        checks++;
        if (reason == null || !reason.contains(part)) throw new AssertionError(what + ": reason <" + reason + "> should contain <" + part + ">");
    }

    /** A 100 rupee ride, 2 km pickup, 8 km drop. */
    static String r(Fake sp) { return Engine.decide(sp, 100.0, 2.0, 8.0); }

    public static void main(String[] a) {
        // no rule set: everything passes
        eq(null, r(new Fake()), "no rule");
        eq(null, Engine.decide(new Fake(), 5.0, null, null), "no rule, no distances");

        // minimum fare
        has(r(new Fake().set("fare", 120)), "below your minimum of \u20B9120", "min fare");
        eq(null, r(new Fake().set("fare", 100)), "fare equal to the minimum passes");

        // maximum pickup distance
        has(r(new Fake().set("dist", 1.5)), "Pickup 2 km is farther than your limit of 1.5 km", "pickup limit");
        eq(null, r(new Fake().set("dist", 2)), "pickup exactly on the limit");
        has(Engine.decide(new Fake().set("dist", 3), 100.0, null, 8.0), "Pickup distance not shown", "pickup unknown");

        // maximum drop distance
        has(r(new Fake().set("dropmax", 7)), "Drop 8 km is farther than your limit of 7 km", "drop limit");
        eq(null, r(new Fake().set("dropmax", 8)), "drop exactly on the limit");
        has(Engine.decide(new Fake().set("dropmax", 9), 100.0, 2.0, null), "Drop distance not shown", "drop unknown");

        // minimum earning per km: 100 / 10 km = 10
        has(r(new Fake().set("perkm", 11)), "Pays \u20B910.0 per km, below your minimum of \u20B911", "per km");
        eq(null, r(new Fake().set("perkm", 10)), "per km exactly on the minimum");
        has(Engine.decide(new Fake().set("perkm", 5), 100.0, null, null), "Distance not shown", "per km unknown");

        // all four together; the first failing rule names the reason
        Fake all = new Fake().set("fare", 30).set("dist", 3).set("dropmax", 15).set("perkm", 6);
        eq(null, Engine.decide(all, 80.0, 2.0, 8.0), "good ride");
        has(Engine.decide(all, 20.0, 2.0, 8.0), "Fare", "fare first");
        has(Engine.decide(all, 80.0, 4.0, 8.0), "Pickup", "pickup second");
        has(Engine.decide(all, 80.0, 2.0, 16.0), "Drop", "drop third");
        has(Engine.decide(all, 50.0, 2.0, 8.0), "per km", "per km last");

        // an empty or zero value means no limit; a removed setting from an older version is simply ignored
        eq(null, r(new Fake().set("fare", "").set("dist", 0).set("rejlo", 90).set("rejhi", 110).set("maxfare", 99).set("minprofit", 500)), "blank, zero and removed settings");

        // money
        Fake money = new Fake().set("petrol", 90).set("mile_Bike", 45).set("mile_Car", 15);
        eq(2.0, Engine.costPerKm(money, "Bike"), "bike fuel per km");
        eq(6.0, Engine.costPerKm(money, "Car"), "car fuel per km");
        eq(105.0 / 25.0, Engine.costPerKm(new Fake(), "Auto"), "default petrol and mileage");
        eq(0.0, Engine.costPerKm(new Fake().set("mile_Bike", 0), "Bike"), "no mileage, no division by zero");
        eq(10.0, Engine.perKm(100, 2.0, 8.0), "per km");
        eq(Double.NaN, Engine.perKm(100, null, null), "no distance");

        // rating against the rider's minimum per km (8 when none is set)
        eq(6.0, Engine.target(new Fake().set("perkm", 6)), "target is the minimum");
        eq(8.0, Engine.target(new Fake()), "default target");
        eq(2, Engine.verdict(8, 8), "worth it");
        eq(1, Engine.verdict(6, 8), "average at 75%");
        eq(0, Engine.verdict(5.9, 8), "low");

        // text
        eq("1.25 km", Engine.fmtDist(1.25), "km text");
        eq("3 km", Engine.fmtDist(3), "whole km text");
        eq("30", Engine.n(30), "whole number");
        eq("6.5", Engine.n(6.5), "one decimal");
        eq("", Engine.summary(new Fake()), "no rule, no summary");
        eq("\u2265 \u20B930, pickup \u2264 3 km, drop \u2264 15 km, \u2265 \u20B96/km", Engine.summary(all), "summary");
        eq("pickup \u2264 2 km", Engine.summary(new Fake().set("dist", 2)), "partial summary");

        System.out.println("Engine OK (" + checks + " checks)");
    }
}
