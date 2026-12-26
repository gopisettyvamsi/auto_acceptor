package com.edvenswa.autoaccept;

import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

public class AppDayCheck {
    static final long MIN = 60000, H = 60 * MIN;
    static final TimeZone UTC = TimeZone.getTimeZone("UTC");
    static final long IDLE = 15 * MIN, DIDLE = 60 * MIN;

    static long total(List<AppDay.Seg> l, String pkg, boolean trip) {
        long s = 0;
        for (AppDay.Seg g : l) if (g.pkg.equals(pkg) && g.trip == trip) s += g.end - g.start;
        return s;
    }

    public static void main(String[] a) {
        long t0 = AppDay.dayStart(1_700_000_000_000L, UTC) + 9 * H; // 09:00

        // open / close per app, no duty label: idle close at last seen
        AppDay.Tracker t = new AppDay.Tracker();
        assert t.seen("rapido", t0, IDLE, DIDLE).isEmpty() && t.isOpen("rapido");
        t.seen("uber", t0 + 5 * MIN, IDLE, DIDLE);
        t.seen("rapido", t0 + 10 * MIN, IDLE, DIDLE);
        assert t.openCount() == 2;
        List<AppDay.Seg> c = t.sweep(t0 + 20 * MIN, IDLE, DIDLE); // rapido quiet 10m, uber quiet 15m
        assert c.size() == 1 && c.get(0).pkg.equals("uber") && c.get(0).end == t0 + 5 * MIN && c.get(0).start == t0 + 5 * MIN : "closed at last seen";
        c = t.sweep(t0 + 26 * MIN, IDLE, DIDLE);
        assert c.size() == 1 && c.get(0).pkg.equals("rapido") && c.get(0).end == t0 + 10 * MIN : "not at now";
        assert t.openCount() == 0;

        // returning after idle: old session closed at last seen, a new one opens
        t = new AppDay.Tracker();
        t.seen("rapido", t0, IDLE, DIDLE);
        c = t.seen("rapido", t0 + 3 * H, IDLE, DIDLE);
        assert c.size() == 1 && c.get(0).end == t0 && t.isOpen("rapido");

        // duty label: online/offline, longer idle, trips
        t = new AppDay.Tracker();
        t.duty("rapido", true, t0, IDLE, DIDLE);
        assert t.seen("rapido", t0 + MIN, IDLE, DIDLE).isEmpty();
        assert t.sweep(t0 + 40 * MIN, IDLE, DIDLE).isEmpty() : "duty apps use the longer idle time";
        t.trip("rapido", true, t0 + 41 * MIN);
        t.trip("rapido", true, t0 + 42 * MIN); // twice is harmless
        c = t.trip("rapido", false, t0 + 61 * MIN);
        assert total(c, "rapido", true) == 20 * MIN;
        c = t.duty("rapido", false, t0 + 2 * H, IDLE, DIDLE);
        assert c.size() == 1 && !c.get(0).trip && c.get(0).end == t0 + 2 * H;
        // after offline, merely seeing the app does not open a session (its label is trusted)
        assert t.seen("rapido", t0 + 3 * H, IDLE, DIDLE).isEmpty() && !t.isOpen("rapido");
        assert t.trip("rapido", true, t0 + 3 * H).isEmpty();

        // killed with a trip open: trip closes with the session
        t = new AppDay.Tracker();
        t.duty("uber", true, t0, IDLE, DIDLE);
        t.trip("uber", true, t0 + 10 * MIN);
        t.seen("uber", t0 + 30 * MIN, IDLE, DIDLE);
        c = t.sweep(t0 + 5 * H, IDLE, DIDLE);
        assert total(c, "uber", false) == 30 * MIN && total(c, "uber", true) == 20 * MIN;

        // restart recovery: save, load, sweep
        t = new AppDay.Tracker();
        t.duty("rapido", true, t0, IDLE, DIDLE);
        t.seen("ola", t0 + 2 * MIN, IDLE, DIDLE); t.seen("ola", t0 + 8 * MIN, IDLE, DIDLE);
        t.trip("rapido", true, t0 + 3 * MIN);
        String saved = t.save();
        AppDay.Tracker r = AppDay.Tracker.load(saved);
        assert r.save().equals(saved) : saved + " vs " + r.save();
        c = r.sweep(t0 + 10 * H, IDLE, DIDLE); // phone was off all day
        assert r.openCount() == 0 && c.size() == 3;
        assert total(c, "ola", false) == 6 * MIN : "ola closed at its last seen";
        assert total(c, "rapido", false) == 3 * MIN : "rapido closed at its last seen";
        r = AppDay.Tracker.load(saved);
        assert r.sweep(t0 + 10 * MIN, IDLE, DIDLE).isEmpty() && r.openCount() == 2 : "quick restart keeps the session";
        assert AppDay.Tracker.load("junk;;|,,").openCount() == 0 && AppDay.Tracker.load(null).openCount() == 0 && AppDay.Tracker.load("").openCount() == 0;
        // closeAll
        c = r.closeAll(t0 + 99 * H, true);
        assert total(c, "ola", false) == 6 * MIN && r.openCount() == 0;
        t = new AppDay.Tracker(); t.seen("x", t0, IDLE, DIDLE);
        assert total(t.closeAll(t0 + H, false), "x", false) == H;

        // midnight split
        long mid = AppDay.nextDay(t0, UTC);
        List<AppDay.Piece> ps = AppDay.pieces(new AppDay.Seg("rapido", mid - 2 * H, mid + 3 * H, false), UTC);
        assert ps.size() == 2 && ps.get(0).ms == 2 * H && ps.get(1).ms == 3 * H && !ps.get(0).day.equals(ps.get(1).day);
        assert ps.get(0).day.equals(AppDay.dayKey(t0, UTC));
        ps = AppDay.pieces(new AppDay.Seg("rapido", mid - H, mid + 48 * H, false), UTC);
        assert ps.size() == 3 && ps.get(1).ms == 24 * H : "three days";
        assert AppDay.pieces(new AppDay.Seg("x", t0, t0, false), UTC).isEmpty();
        // a 23-hour day (daylight saving) still splits at local midnight
        TimeZone ny = TimeZone.getTimeZone("America/New_York");
        long d = AppDay.dayStart(1_710_000_000_000L, ny); // 2024-03-09 local
        long n1 = AppDay.nextDay(d, ny), n2 = AppDay.nextDay(n1, ny);
        assert n2 - n1 == 23 * H : "spring-forward day";

        // fuel maths and km source
        AppDay.Mileage m = ty -> ty.equals("Bike") ? 40 : ty.equals("Car") ? 10 : 0;
        List<AppDay.RideIn> rides = new ArrayList<>();
        rides.add(new AppDay.RideIn(10, 100, 30, "Bike"));
        rides.add(new AppDay.RideIn(5, 120, 20, "Car"));
        AppDay.Row row = new AppDay.Row("2026-01-01", "rapido");
        row.gpsKm = 99;
        AppDay.finish(row, rides, m, 100, "Bike");
        assert row.kmSource.equals("rides") && row.km == 15 : "ride km beat gps";
        assert Math.abs(row.fuelL - (10 / 40.0 + 5 / 10.0)) < 1e-9 && Math.abs(row.fuelCost - 75) < 1e-9 : row.fuelL;
        assert row.rides == 2 && row.earned == 220 && row.tripEstMs == 50 * MIN && row.trip() == 50 * MIN;
        row.tripMs = 70 * MIN;
        assert row.trip() == 70 * MIN : "tracked trip time wins";

        row = new AppDay.Row("2026-01-01", "uber"); row.gpsKm = 20;
        AppDay.finish(row, new ArrayList<>(), m, 100, "Bike");
        assert row.kmSource.equals("gps") && row.km == 20 && Math.abs(row.fuelL - 0.5) < 1e-9 && Math.abs(row.fuelCost - 50) < 1e-9;
        List<AppDay.RideIn> noKm = new ArrayList<>();
        noKm.add(new AppDay.RideIn(0, 50, -1, "Car"));
        row = new AppDay.Row("d", "uber"); row.gpsKm = 20;
        AppDay.finish(row, noKm, m, 100, "Bike");
        assert row.kmSource.equals("gps") && Math.abs(row.fuelL - 2.0) < 1e-9 : "gps fuel uses the day's ride type";
        row = new AppDay.Row("d", "uber");
        AppDay.finish(row, new ArrayList<>(), m, 100, "Bike");
        assert row.kmSource.equals("none") && row.km == 0 && row.fuelCost == 0;
        row = new AppDay.Row("d", "uber");
        AppDay.finish(row, java.util.Collections.singletonList(new AppDay.RideIn(8, 60, 10, "Auto")), m, 100, "Bike");
        assert row.km == 8 && row.fuelL == 0 : "unknown mileage (0) means no fuel figure, never a divide by zero";

        // GPS filter: ~111 m per 0.001 degree of latitude
        AppDay.Gps g = new AppDay.Gps(20, 120);
        g.start();
        long gt = 0;
        assert g.feed(12.0, 77.0, gt) == 0 : "first point only anchors";
        assert g.feed(12.0001, 77.0, gt += 10_000) == 0 : "11 m is under the minimum";
        double k = g.feed(12.001, 77.0, gt += 10_000); // 111 m in 10 s = 40 km/h
        assert Math.abs(k - 0.111) < 0.002 : k;
        assert g.feed(12.05, 77.0, gt += 10_000) == 0 : "5.5 km in 10 s is a jump, not driving";
        assert Math.abs(g.km - k) < 1e-9;
        assert g.feed(12.002, 77.0, gt += 10_000) > 0.1 : "next sane point continues from the last kept one";
        assert g.feed(12.002, 77.0, gt) == 0 : "same time is ignored";
        g.start();
        assert g.feed(13.0, 78.0, gt += 99_000_000) == 0 : "a new session re-anchors, no phantom distance";

        // cards and text
        AppDay.Row r1 = new AppDay.Row("2026-01-02", "com.rapido.rider"), r2 = new AppDay.Row("2026-01-02", "com.ubercab.driver"),
            r3 = new AppDay.Row("2026-01-01", "com.rapido.rider"), empty = new AppDay.Row("2026-01-03", "com.x.y");
        r1.onlineMs = 5 * H + 20 * MIN; r1.tripMs = 3 * H + 5 * MIN; r1.km = 62.4; r1.rides = 9; r1.earned = 1240; r1.fuelL = 1.4; r1.fuelCost = 147; r1.kmSource = "rides";
        r2.onlineMs = H; r2.km = 10; r2.kmSource = "gps"; r2.rides = 1; r2.earned = 80;
        r3.onlineMs = MIN;
        List<AppDay.Row> rows = new ArrayList<>();
        rows.add(r3); rows.add(r2); rows.add(empty); rows.add(r1);
        List<AppDay.Card> cards = AppDay.cards(rows, null);
        assert cards.size() == 3 : "empty rows are skipped";
        assert cards.get(0).row == r1 && cards.get(1).row == r2 && cards.get(2).row == r3 : "newest day first, then app";
        assert cards.get(0).text.equals("Rapido: 5h 20m online, 3h 05m on trips, 62.4 km, 9 rides, \u20b91240, fuel 1.4 L \u20b9147") : cards.get(0).text;
        assert cards.get(1).text.contains("(GPS)") && cards.get(1).text.contains("1 ride,") : cards.get(1).text;
        assert cards.get(1).title.equals("2026-01-02  Ubercab");
        assert AppDay.cards(rows, p -> "N").get(0).title.endsWith("N");
        System.out.println("AppDayCheck OK");
    }
}
