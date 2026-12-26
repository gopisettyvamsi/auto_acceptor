package com.edvenswa.autoaccept;

/** Address cache: key normalising, LRU cap, expiry, save and load. */
public class GeoCacheCheck {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }

    public static void main(String[] a) {
        ok(GeoCache.norm("  Gate-A,  Madhapur,\nHyderabad ").equals("gate a madhapur hyderabad"), "norm: " + GeoCache.norm("  Gate-A,  Madhapur,\nHyderabad "));
        ok(GeoCache.norm(null).isEmpty() && GeoCache.norm(" ,, ").isEmpty(), "norm of nothing");

        long t = 1_000_000L, hour = 3_600_000L;
        GeoCache c = new GeoCache(3, 10 * hour, hour);
        ok(c.get("Madhapur", t) == null, "unknown address");
        c.put("Madhapur, Hyderabad", 17.4486, 78.3908, t);
        double[] g = c.get("madhapur  hyderabad", t + 1);
        ok(g != null && g.length == 2 && Math.abs(g[0] - 17.4486) < 1e-9, "same address in other spelling is a hit");

        c.putMiss("Nowhere Land", t);
        double[] m = c.get("nowhere land", t + 1);
        ok(m != null && m.length == 0, "a miss is remembered");
        ok(c.get("nowhere land", t + hour + 1) == null, "a miss expires sooner than a hit");
        ok(c.get("madhapur hyderabad", t + hour + 1) != null, "a hit is still there");
        ok(c.get("madhapur hyderabad", t + 10 * hour + 1) == null, "a hit expires too");

        c = new GeoCache(3, 10 * hour, hour);
        c.put("a", 1, 1, t); c.put("b", 2, 2, t); c.put("c", 3, 3, t);
        c.get("a", t); // a is now the most recently used, b the least
        c.put("d", 4, 4, t);
        ok(c.size() == 3 && c.get("b", t) == null && c.get("a", t) != null && c.get("d", t) != null, "least recently used goes first");

        String s = c.save();
        GeoCache d = new GeoCache(3, 10 * hour, hour);
        d.load(s, t);
        double[] x = d.get("d", t);
        ok(d.size() == 3 && x != null && Math.abs(x[0] - 4) < 1e-9 && Math.abs(x[1] - 4) < 1e-9, "save and load round trip");
        c.putMiss("z", t);
        d.load(c.save(), t);
        ok(d.get("z", t) != null && d.get("z", t).length == 0, "a miss survives save and load");

        GeoCache small = new GeoCache(2, 10 * hour, hour);
        small.load(c.save(), t);
        ok(small.size() == 2 && small.get("z", t) != null, "load keeps only the newest entries");

        GeoCache e = new GeoCache(5, hour, hour);
        e.load("garbage\n1\t2\n12\tx\ty\tbad\n" + t + "\t95.0\t10.0\ttoo far\n" + (t - 5 * hour) + "\t1.0\t1.0\told\n" + t + "\t5.5\t6.5\tgood", t);
        ok(e.size() == 1 && e.get("good", t) != null, "damaged, impossible and expired lines are dropped: " + e.size());
        e.load(null, t);
        ok(e.size() == 0, "null clears");

        GeoCache one = new GeoCache(0, 0, 0);
        one.put("a", 1, 1, t); one.put("b", 1, 1, t);
        ok(one.size() == 1, "limits are never below one");
        one.put("   ", 1, 1, t);
        ok(one.size() == 1, "a blank address is not stored");
    }
}
