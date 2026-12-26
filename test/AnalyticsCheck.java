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
        assert Analytics.money(-12.4).equals("-₹12") && Analytics.money(99.6).equals("₹100");
        // rides without distance or minutes
        Analytics.Group bare = Analytics.total(java.util.Arrays.asList(ride(1, "A", 50, Double.NaN, Double.NaN, -1, 0, "")), 0);
        assert Double.isNaN(bare.grossPerKm()) && Double.isNaN(bare.grossPerHour()) && eq(bare.netPerRide(), 50);

        // by period
        rs.add(ride(at(2026, 0, 7, 18), "Rapido", 50, 0, 5, 20, 5, "Koramangala"));   // Wednesday, same week
        rs.add(ride(at(2026, 0, 14, 18), "Rapido", 80, 0, 5, 20, 5, "Koramangala"));  // next week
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
        Analytics.Acceptance ac = Analytics.acceptance(offers);
        assert ac.offered == 3 && ac.accepted == 3 && eq(ac.rate(), 100);
        for (int i = 0; i < 4; i++) offers.add(offer(false, "Fare \u20B9" + (20 + i) + " is below your minimum of \u20B940"));
        ac = Analytics.acceptance(offers);
        assert ac.offered == 7 && eq(ac.rate(), 100.0 * 3 / 7);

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

        System.out.println("AnalyticsCheck OK");
    }
}
