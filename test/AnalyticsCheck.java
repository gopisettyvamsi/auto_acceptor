package com.edvenswa.autoaccept;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class AnalyticsCheck {
    static boolean eq(double a, double b) { return Math.abs(a - b) < 1e-6; }

    static long at(int y, int mo, int d, int h) {
        Calendar c = Calendar.getInstance(); c.clear(); c.set(y, mo, d, h, 30, 0); return c.getTimeInMillis();
    }

    static Analytics.Row ride(long ts, String app, double fare, double pk, double dr, int mins, double fuel, String area) {
        return new Analytics.Row(ts, app, "Bike", fare, pk, dr, mins, fuel, true, "", area);
    }

    static Analytics.Row offer(boolean acc, String reason) {
        return new Analytics.Row(0, "Rapido", "Bike", 50, 1, 2, 10, 5, acc, reason, "");
    }

    public static void main(String[] a) {
        // per hour / per km, hours from online time vs from ride minutes
        List<Analytics.Row> rs = new ArrayList<>();
        rs.add(ride(at(2026, 0, 5, 9), "Rapido", 100, 1, 4, 30, 10, "Indiranagar"));   // Monday
        rs.add(ride(at(2026, 0, 5, 9), "Uber", 60, 1, 1, 30, 4, "Indiranagar"));
        Analytics.Group all = Analytics.total(rs, 0);
        assert eq(all.gross, 160) && eq(all.fuel, 14) && eq(all.net(), 146) && eq(all.km, 7);
        assert all.hoursSource.equals("rides") && eq(all.hours, 1.0) && eq(all.netPerHour(), 146) : "falls back to ride minutes";
        assert eq(all.grossPerKm(), 160 / 7.0) && eq(all.netPerKm(), 146 / 7.0);
        Analytics.Group on = Analytics.total(rs, 4);
        assert on.hoursSource.equals("online") && eq(on.netPerHour(), 36.5);

        // empty data: no NaN printed, no divide by zero
        Analytics.Group e = Analytics.total(new ArrayList<Analytics.Row>(), 0);
        assert e.hoursSource.equals("none") && Double.isNaN(e.netPerHour()) && Double.isNaN(e.netPerKm()) && Double.isNaN(e.netPerRide());
        assert Analytics.money(e.netPerHour()).equals("–") && Analytics.num(Double.NaN, 1).equals("–") && Analytics.money(Double.POSITIVE_INFINITY).equals("–");
        assert Double.isNaN(Analytics.acceptance(new ArrayList<Analytics.Row>()).rate());
        assert Analytics.byApp(new ArrayList<Analytics.Row>()).isEmpty() && Analytics.skipFamilies(new ArrayList<Analytics.Row>()).isEmpty();
        assert Analytics.bestHour(Analytics.byHour(new ArrayList<Analytics.Row>()), 3) == -1;
        assert Analytics.money(-12.4).equals("-₹12") && Analytics.money(99.6).equals("₹100");
        // rides without distance or minutes
        Analytics.Group bare = Analytics.total(java.util.Arrays.asList(ride(1, "A", 50, Double.NaN, Double.NaN, -1, 0, "")), 0);
        assert Double.isNaN(bare.grossPerKm()) && Double.isNaN(bare.grossPerHour()) && eq(bare.netPerRide(), 50);

        // by app, by period
        rs.add(ride(at(2026, 0, 7, 18), "Rapido", 50, 0, 5, 20, 5, "Koramangala"));   // Wednesday, same week
        rs.add(ride(at(2026, 0, 14, 18), "Rapido", 80, 0, 5, 20, 5, "Koramangala"));  // next week
        List<Analytics.Group> apps = Analytics.byApp(rs);
        assert apps.get(0).label.equals("Rapido") && apps.get(0).rides == 3 && eq(apps.get(0).net(), 100 + 50 + 80 - 20);
        assert apps.get(1).label.equals("Uber") && eq(apps.get(1).netPerRide(), 56);
        List<Analytics.Group> wk = Analytics.byPeriod(rs, Analytics.WEEK, null);
        assert wk.size() == 2 && wk.get(0).rides == 3 && wk.get(1).rides == 1 : "weeks start on Monday";
        assert Analytics.byPeriod(rs, Analytics.DAY, null).size() == 3;
        assert Analytics.byPeriod(rs, Analytics.MONTH, null).size() == 1;
        Map<Long, Long> online = new HashMap<>();
        online.put(Analytics.periodStart(at(2026, 0, 5, 9), Analytics.DAY), 2 * 3600000L);
        online.put(Analytics.periodStart(at(2026, 0, 7, 9), Analytics.DAY), 2 * 3600000L);
        List<Analytics.Group> wk2 = Analytics.byPeriod(rs, Analytics.WEEK, online);
        assert wk2.get(0).hoursSource.equals("online") && eq(wk2.get(0).hours, 4);
        assert wk2.get(1).hoursSource.equals("rides") : "a week with no online time falls back";

        // acceptance
        List<Analytics.Row> offers = new ArrayList<>();
        for (int i = 0; i < 3; i++) offers.add(offer(true, ""));
        String[] reasons = {
            "Fare ₹35 is below your minimum of ₹40", "Fare ₹29.5 is below your minimum of ₹40", "Fare ₹12 is below your minimum of ₹40",
            "Fare ₹45 is inside your reject range of ₹40 to ₹50", "Fare ₹500 is above your maximum of ₹300",
            "Trip 800 m is shorter than your minimum of 1 km", "Trip 20 km is longer than your limit of 15 km",
            "Ride takes 45 min, longer than your limit of 30", "Profit ₹12 after fuel is below your minimum of ₹20",
            "Profit ₹3.5 per km after fuel is below your minimum of ₹5", "Profit ₹90 per hour is below your minimum of ₹120",
            "Daily limit of 20 rides reached", "Daily limit of 50 km reached", "Daily goal reached, auto-accept paused",
            "Outside your shift hours (8:00 to 22:00)", "You have worked more than 10 hours today", "You are 12 km from your base, outside your 10 km area",
            "Ride score 40 is below your minimum of 60", "Pickup 3.5 km is farther than your limit of 3 km", "Drop 12 km is farther than your limit of 10 km",
            "Pays ₹6.5 per km, below your minimum of ₹8", "You are on a break", "Distance not shown, so trip length can't be checked",
            "Pickup distance not shown, so it can't be checked"};
        Analytics.Acceptance ac = Analytics.acceptance(offers);
        assert ac.offered == 3 && ac.accepted == 3 && eq(ac.rate(), 100);
        for (String r : reasons) offers.add(offer(false, r));
        ac = Analytics.acceptance(offers);
        assert ac.offered == 3 + reasons.length && eq(ac.rate(), 100.0 * 3 / (3 + reasons.length));

        // reason grouping on real Engine.decide strings
        assert Analytics.normalize("Fare ₹35 is below your minimum of ₹40").equals("Fare # is below your minimum of #");
        assert Analytics.normalize("Fare ₹29.5 is below your minimum of ₹40").equals(Analytics.normalize("Fare ₹35 is below your minimum of ₹40"));
        assert Analytics.normalize("Trip 800 m is shorter than your minimum of 1 km").equals(Analytics.normalize("Trip 2.5 km is shorter than your minimum of 3 km"));
        assert Analytics.family("Fare ₹35 is below your minimum of ₹40").equals("Minimum fare");
        assert Analytics.family("Fare ₹45 is inside your reject range of ₹40 to ₹50").equals("Reject fare range");
        assert Analytics.family("Fare ₹500 is above your maximum of ₹300").equals("Maximum fare");
        assert Analytics.family("Trip 20 km is longer than your limit of 15 km").equals("Trip length");
        assert Analytics.family("Ride takes 45 min, longer than your limit of 30").equals("Ride time");
        assert Analytics.family("Profit ₹12 after fuel is below your minimum of ₹20").equals("Minimum profit");
        assert Analytics.family("Profit ₹3.5 per km after fuel is below your minimum of ₹5").equals("Profit per km");
        assert Analytics.family("Profit ₹90 per hour is below your minimum of ₹120").equals("Profit per hour");
        assert Analytics.family("Pays ₹6.5 per km, below your minimum of ₹8").equals("Earnings per km");
        assert Analytics.family("Daily limit of 20 rides reached").equals("Daily limit");
        assert Analytics.family("Daily limit of 50 km reached").equals("Daily limit");
        assert Analytics.family("Daily goal reached, auto-accept paused").equals("Daily goal");
        assert Analytics.family("Outside your shift hours (8:00 to 22:00)").equals("Shift hours");
        assert Analytics.family("You have worked more than 10 hours today").equals("Hours worked");
        assert Analytics.family("You are 12 km from your base, outside your 10 km area").equals("Area from base");
        assert Analytics.family("Ride score 40 is below your minimum of 60").equals("Ride score");
        assert Analytics.family("Pickup 3.5 km is farther than your limit of 3 km").equals("Pickup distance");
        assert Analytics.family("Pickup 900 m is farther than your limit of 3 km").equals("Pickup distance");
        assert Analytics.family("Drop 12 km is farther than your limit of 10 km").equals("Drop distance");
        assert Analytics.family("You are on a break").equals("Break");
        assert Analytics.family("Distance not shown, so trip length can't be checked").equals("Distance not shown");
        assert Analytics.family("").equals("") && Analytics.family(null).equals("");
        assert Analytics.family("किराया ₹35 कम है").equals("किराया # कम है") : "an untranslated or translated reason groups by its own template";
        List<Analytics.Row> sk = new ArrayList<>(offers);
        for (int i = 0; i < 4; i++) sk.add(offer(false, "Fare ₹" + (20 + i) + " is below your minimum of ₹40"));
        List<Analytics.Count> fam = Analytics.skipFamilies(sk);
        assert fam.get(0).name.equals("Minimum fare") && fam.get(0).n == 3 + 4 : fam.get(0).name + fam.get(0).n;
        for (Analytics.Count c : fam) assert !c.name.isEmpty();

        // best hour with a minimum sample
        List<Analytics.Row> hr = new ArrayList<>();
        hr.add(ride(at(2026, 0, 5, 8), "A", 500, 1, 1, 10, 0, ""));   // one great ride at 8: below the sample
        for (int i = 0; i < 3; i++) hr.add(ride(at(2026, 0, 5, 18), "A", 80, 1, 1, 10, 10, ""));
        for (int i = 0; i < 3; i++) hr.add(ride(at(2026, 0, 5, 13), "A", 60, 1, 1, 10, 10, ""));
        Analytics.Group[] bh = Analytics.byHour(hr);
        assert Analytics.bestHour(bh, 3) == 18 : "a single outlier is not a best hour";
        assert Analytics.bestHour(bh, 1) == 8;
        assert Analytics.bestHour(bh, 4) == -1 : "not enough data says so";
        assert Analytics.bestHour(bh, 0) == 8 : "0 counts as 1, never as no minimum";
        assert Analytics.minSample("7", 5) == 7 && Analytics.minSample("", 5) == 5 && Analytics.minSample("x", 5) == 5 && Analytics.minSample("-2", 5) == 5 && Analytics.minSample(null, 5) == 5;

        // areas
        assert Analytics.area("12, MG Road, Indiranagar, Bengaluru, 560038, India", 2).equals("Indiranagar");
        assert Analytics.area("Indiranagar, Bengaluru", 2).equals("Indiranagar");
        assert Analytics.area("Bengaluru", 2).equals("Bengaluru");
        assert Analytics.area("", 2).equals("") && Analytics.area(null, 2).equals("") && Analytics.area("560038", 2).equals("");
        List<Analytics.Group> ar = Analytics.bestAreas(rs, 2);
        assert ar.size() == 2 : "areas under the sample are hidden";
        assert ar.get(0).label.equals("Koramangala") || ar.get(0).label.equals("Indiranagar");
        assert Analytics.bestAreas(rs, 3).isEmpty();
        assert Analytics.bestAreas(java.util.Arrays.asList(ride(1, "A", 5, 1, 1, 1, 0, "")), 1).isEmpty() : "no area stored, none invented";

        // net profit
        Analytics.Group np = Analytics.total(java.util.Arrays.asList(ride(1, "A", 30, 1, 1, 10, 40, "")), 0);
        assert eq(np.net(), -10) && eq(np.netPerRide(), -10);

        // CSV escaping and injection guard
        assert Analytics.cell("plain").equals("plain");
        assert Analytics.cell("a,b").equals("\"a,b\"");
        assert Analytics.cell("say \"hi\"").equals("\"say \"\"hi\"\"\"");
        assert Analytics.cell("line1\nline2").equals("\"line1\nline2\"");
        assert Analytics.cell("=SUM(A1)").equals("'=SUM(A1)");
        assert Analytics.cell("+1").equals("'+1") && Analytics.cell("-1").equals("'-1") && Analytics.cell("@x").equals("'@x");
        assert Analytics.cell("=a,b").equals("\"'=a,b\"");
        assert Analytics.cell(null).equals("") && Analytics.cell("").equals("");
        List<Analytics.Row> cs = new ArrayList<>();
        cs.add(ride(at(2026, 0, 5, 9), "=cmd|x", 30, 1, Double.NaN, -1, 40, "A, B"));
        String csv = Analytics.csv(cs, "yyyy-MM-dd HH:mm");
        String[] lines = csv.split("\r\n");
        assert lines.length == 2 && lines[0].startsWith("time,app,type,fare");
        assert lines[1].contains("'=cmd|x") && lines[1].contains(",-10.00,") : lines[1];
        assert !lines[1].contains("NaN") && lines[1].endsWith("\"A, B\"");
        assert Analytics.csv(new ArrayList<Analytics.Row>(), "yyyy-MM-dd").split("\r\n").length == 1;

        // text summary
        String t = Analytics.summaryText("Insights", all, ac, apps, fam, 18, 2);
        assert t.contains("Rides: 2") && t.contains("Net: ₹146") && t.contains("hours from rides") && t.contains("Best hour: 18:00") && t.contains("Skipped by Minimum fare: 7");
        String te = Analytics.summaryText("Insights", e, Analytics.acceptance(new ArrayList<Analytics.Row>()), new ArrayList<Analytics.Group>(), new ArrayList<Analytics.Count>(), -1, 3);
        assert !te.contains("NaN") && !te.contains("Infinity") && te.contains("not enough rides yet") && te.contains("Accepted: 0 of 0");
        System.out.println("AnalyticsCheck OK");
    }
}
