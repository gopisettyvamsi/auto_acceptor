package com.edvenswa.autoaccept;

/** The card-reading health history: window size, the "too few to say" rule and the warning threshold. */
public class HealthCheck {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }

    public static void main(String[] a) {
        String r = "";
        for (int i = 0; i < 9; i++) r = Health.push(r, false);
        ok(Health.readRate(r) == -1 && !Health.needsAttention(r), "nine bad cards are too few to warn");
        r = Health.push(r, false);
        ok(Health.readRate(r) == 0 && Health.needsAttention(r), "ten bad cards warn");
        for (int i = 0; i < 40; i++) r = Health.push(r, true);
        ok(r.length() == Health.WINDOW && Health.readRate(r) == 1 && !Health.needsAttention(r), "the window forgets old cards");
        String half = "";
        for (int i = 0; i < 10; i++) half = Health.push(half, i % 2 == 0);
        ok(Health.readRate(half) == 0.5 && !Health.needsAttention(half), "exactly half is not a warning");
        ok(Health.push(null, true).equals("f") && Health.readRate(null) == -1, "no history");
        System.out.println("Health OK");
    }
}
