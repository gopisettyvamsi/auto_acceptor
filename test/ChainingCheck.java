package com.edvenswa.autoaccept;

import java.util.List;

/** Distance, hour matching, the minimum-pickups rule and the ranking of areas near a point. */
public class ChainingCheck {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }

    static String rows(double lat, double lon, double fare, int hour, String name, int times) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < times; i++) sb.append(lat).append('|').append(lon).append('|').append(fare).append('|').append(hour).append('|').append(name).append('\n');
        return sb.toString();
    }

    public static void main(String[] a) {
        ok(Math.abs(Chaining.km(17.385, 78.4867, 17.385, 78.4867)) < 1e-9, "same point");
        ok(Math.abs(Chaining.km(17.0, 78.0, 18.0, 78.0) - 111.19) < 0.5, "one degree of latitude is about 111 km");
        ok(Chaining.nearHour(23, 0) && Chaining.nearHour(8, 9) && !Chaining.nearHour(8, 10), "hours wrap around midnight");

        // near+good, near+one-off, far+great, near+wrong-hour
        String z = rows(17.400, 78.480, 120, 9, "Madhapur", 4)
            + rows(17.405, 78.485, 300, 9, "Lucky one-off", 1)
            + rows(17.700, 78.480, 200, 9, "Far away", 5)
            + rows(17.410, 78.490, 150, 20, "Evening only", 4)
            + rows(17.395, 78.470, 80, 9, "Closer but cheaper", 3);
        List<Chaining.Area> r = Chaining.rank(z, 17.39, 78.48, 9, 5, 2, 3);
        ok(r.size() == 2, "two areas qualify, got " + r.size());
        ok(r.get(0).name.equals("Madhapur") && r.get(0).count == 4 && Math.abs(r.get(0).avgFare - 120) < 1e-9, "Madhapur first");
        ok(r.get(1).name.equals("Closer but cheaper"), "then the cheaper one");
        ok(Chaining.rank(z, 17.39, 78.48, 20, 5, 2, 3).get(0).name.equals("Evening only"), "at 8 PM the evening area is first");
        ok(Chaining.rank(z, 17.39, 78.48, -1, 5, 2, 10).size() == 3, "any hour: the three nearby areas with 2 or more pickups (not the far one, not the one-off)");
        ok(Chaining.rank(z, 17.39, 78.48, 9, 100, 2, 10).stream().anyMatch(x -> x.name.equals("Far away")), "a bigger radius reaches the far area");
        ok(Chaining.rank("", 17.39, 78.48, 9, 5, 2, 3).isEmpty() && Chaining.rank(null, 0, 0, 9, 5, 2, 3).isEmpty(), "no history");
        ok(Chaining.rank("garbage\n1|2|3\nx|y|z|9|n", 17.39, 78.48, 9, 5, 1, 3).isEmpty(), "bad rows are skipped");
        ok(Chaining.rank(z, 17.39, 78.48, 9, 5, 2, 1).size() == 1, "limit");
        System.out.println("Chaining OK");
    }
}
