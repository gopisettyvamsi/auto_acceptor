package com.edvenswa.autoaccept;

import java.util.Arrays;
import java.util.Map;

public class GuardsCheck {
    public static void main(String[] a) {
        long hold = 600000;
        assert Guards.check(80, false, 20, true, true, -1, hold) == Guards.NONE;
        assert Guards.check(15, false, 20, true, true, -1, hold) == Guards.BATTERY;
        assert Guards.check(15, true, 20, true, true, -1, hold) == Guards.NONE : "charging is fine";
        assert Guards.check(-1, false, 20, true, true, -1, hold) == Guards.NONE : "unknown battery never blocks";
        assert Guards.check(5, false, 0, true, true, -1, hold) == Guards.NONE : "limit 0 = off";
        assert Guards.check(80, false, 20, false, true, -1, hold) == Guards.NETWORK;
        assert Guards.check(80, false, 20, false, false, -1, hold) == Guards.NONE;
        assert Guards.check(80, false, 20, true, true, 60000, hold) == Guards.TRIP;
        assert Guards.check(80, false, 20, true, true, 700000, hold) == Guards.NONE;
        assert Guards.check(80, false, 20, true, true, 60000, 0) == Guards.NONE : "hold 0 = off";
        assert Guards.delayMs(0, 500, 5000) == 500 && Guards.delayMs(1500, 500, 5000) == 1500 && Guards.delayMs(99999, 500, 5000) == 5000;
        assert Guards.delayMs(100, 800, 300) == 800 : "max below min uses min";

        Map<String, Map<String, String>> d = Defaults.parse("# c\nx=1\n[always]\ndelay = 1500\n[new]\nfare=30\n");
        assert d.get("always").get("delay").equals("1500") && d.get("new").get("fare").equals("30") && d.get("").get("x").equals("1");
        Map<String, String> m = Defaults.missing(Arrays.asList("fare"), d.get("new"));
        assert m.isEmpty() : "a setting the driver already has is never replaced";
        assert Defaults.missing(Arrays.asList("other"), d.get("new")).size() == 1;

        String log = Diag.append("", 1000, "svc:gone", "RuntimeException");
        log = Diag.append(log, 2000, "svc:gone", "RuntimeException");
        log = Diag.append(log, 3000, "map|x", "IOException");
        String r = Diag.report(log, "1.0", 34, 61000);
        assert r.contains("2  svc:gone (RuntimeException)") && r.contains("1  map x (IOException)") && r.contains("errors recorded: 3") : r;
        String big = "";
        for (int i = 0; i < 2000; i++) big = Diag.append(big, i, "t", "E");
        assert big.length() <= Diag.MAX_CHARS && big.endsWith("1999|t|E\n") : "log is capped, newest kept";
        System.out.println("Guards OK");
    }
}
