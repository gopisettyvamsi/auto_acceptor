package com.edvenswa.autoaccept;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Busy-hour forecast, earnings range, what-if replay and suggestions, on made-up offers whose answers are known. */
public class IntelCheck {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }
    static long at(int day, int hour) { return new GregorianCalendar(2026, Calendar.NOVEMBER, day, hour, 5).getTimeInMillis(); }

    public static void main(String[] a) {
        Calendar wed = new GregorianCalendar(2026, Calendar.NOVEMBER, 25, 12, 0);

        // ten days: 2 offers at 8, 2 at 9, 1 at 18 every day
        List<Intel.Offer> offers = new ArrayList<>();
        for (int day = 10; day <= 19; day++) {
            offers.add(new Intel.Offer(at(day, 8), 100, 2.0, 6.0, 25, "Bike", null, true));
            offers.add(new Intel.Offer(at(day, 8), 100, 2.0, 6.0, 25, "Bike", null, false));
            offers.add(new Intel.Offer(at(day, 9), 100, 2.0, 6.0, 25, "Bike", null, false));
            offers.add(new Intel.Offer(at(day, 9), 100, 2.0, 6.0, 25, "Bike", null, false));
            offers.add(new Intel.Offer(at(day, 18), 40, 3.0, 5.0, 25, "Bike", "x", false));
        }
        Intel.Demand d = Intel.demand(offers, wed);
        ok(d.enough && d.days == 10, "enough data after 10 days");
        ok(d.sameWeekdayDays == 2, "two Wednesdays in the data, got " + d.sameWeekdayDays);
        ok(Math.abs(d.offers[8] - 2.0) < 1e-9 && Math.abs(d.offers[18] - 1.0) < 1e-9 && d.offers[3] == 0, "expected offers per hour");
        ok(d.best(3).equals(java.util.Arrays.asList(8, 9, 18)), "best hours " + d.best(3));
        ok(Math.abs(d.fare[8] - 100) < 1e-9 && Math.abs(d.fare[18] - 40) < 1e-9, "average fare per hour");
        ok(!Intel.demand(offers.subList(0, 8), wed).enough, "too little data stays quiet");
        ok(!Intel.demand(new ArrayList<Intel.Offer>(), wed).enough && Intel.demand(new ArrayList<Intel.Offer>(), wed).best(3).isEmpty(), "no data");

        // earnings range
        Map<Long, Double> days = new HashMap<>();
        days.put(Intel.dayStart(at(11, 12)), 1000.0); days.put(Intel.dayStart(at(18, 12)), 1200.0); days.put(Intel.dayStart(at(12, 12)), 100.0);
        double[] e = Intel.earnings(days, wed);
        ok(e != null && e[0] == 1000 && Math.abs(e[1] - 1080) < 1e-9 && e[2] == 1200, "same-weekday forecast: " + java.util.Arrays.toString(e));
        Map<Long, Double> few = new HashMap<>();
        few.put(Intel.dayStart(at(11, 12)), 1000.0); few.put(Intel.dayStart(at(12, 12)), 100.0);
        ok(Intel.earnings(few, wed) == null, "under 3 days: no forecast");
        Map<Long, Double> mixed = new HashMap<>();
        mixed.put(Intel.dayStart(at(10, 12)), 500.0); mixed.put(Intel.dayStart(at(12, 12)), 600.0); mixed.put(Intel.dayStart(at(13, 12)), 700.0);
        double[] m = Intel.earnings(mixed, wed);
        ok(m[0] == 500 && Math.abs(m[1] - 604) < 1e-9 && m[2] == 700, "all-days forecast: " + java.util.Arrays.toString(m));

        // what if + suggestions: 30 rides at 12.5/km and 10 at 5/km
        List<Intel.Offer> mix = new ArrayList<>();
        for (int i = 0; i < 30; i++) mix.add(new Intel.Offer(at(10 + i % 9, 10), 100, 2.0, 6.0, 20, "Bike", null, false));
        for (int i = 0; i < 10; i++) mix.add(new Intel.Offer(at(10 + i % 9, 11), 30, 2.0, 4.0, 20, "Bike", null, false));
        EngineCheck.Fake sp = new EngineCheck.Fake();
        Intel.Result base = Intel.replay(sp, new HashMap<String, String>(), mix);
        ok(base.offers == 40 && base.accepted == 40, "no rules: everything is taken");
        ok(Math.abs(base.perKm() - 3300.0 / 300) < 1e-9 || Math.abs(base.perKm() - 3300.0 / 320) < 1e-9, "earnings per km " + base.perKm());
        Map<String, String> ch = new HashMap<>(); ch.put("fare", "50");
        Intel.Result r50 = Intel.replay(sp, ch, mix);
        ok(r50.accepted == 30 && r50.fare == 3000, "minimum fare 50 drops the ten cheap rides");
        ok(Intel.replay(sp.set("fare", 80), new HashMap<String, String>(), mix).accepted == 30, "uses the saved settings as the starting point");
        ok(sp.m.get("fare").equals("80") && sp.m.size() == 1, "replay does not write settings");
        ok(Intel.replay(new EngineCheck.Fake().set("break_on", true), new HashMap<String, String>(), mix).accepted == 40, "a break does not blank the replay");

        List<Intel.Suggestion> s = Intel.suggest(new EngineCheck.Fake(), mix);
        ok(s.size() == 2, "a suggestion for each setting, got " + s.size());
        Intel.Suggestion pk = s.get(0);
        ok(pk.key.equals("perkm") && pk.to == 12.5 && pk.after.accepted == 30 && pk.before.accepted == 40, "per km suggestion " + pk.to);
        ok(Intel.suggest(new EngineCheck.Fake(), mix.subList(0, 20)).isEmpty(), "too few offers: no suggestion");
        List<Intel.Offer> same = new ArrayList<>();
        for (int i = 0; i < 40; i++) same.add(new Intel.Offer(at(10, 10), 100, 2.0, 6.0, 20, "Bike", null, false));
        ok(Intel.suggest(new EngineCheck.Fake(), same).isEmpty(), "all offers alike: nothing to improve");
        ok(Intel.suggest(new EngineCheck.Fake().set("perkm", 13).set("fare", 120), mix).isEmpty() || Intel.suggest(new EngineCheck.Fake().set("perkm", 13).set("fare", 120), mix).get(0).to > 13, "never suggests lowering");

        System.out.println("Intel OK");
    }
}
