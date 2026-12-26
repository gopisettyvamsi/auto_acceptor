package com.edvenswa.autoaccept;

/** The PIN formats (new, and the two older ones), the wrong-try lock, and what a restore may and may not write. */
public class SafetyCheck {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }

    public static void main(String[] a) {
        // new format: salted, so the same PIN gives different text, and both verify
        String p1 = Safety.make("4821"), p2 = Safety.make("4821");
        ok(p1.startsWith("v2$") && !p1.equals(p2), "salted");
        ok(Safety.check("4821", p1) && Safety.check("4821", p2), "right PIN");
        ok(!Safety.check("4822", p1) && !Safety.check("", p1), "wrong PIN");
        ok(!Safety.needsUpgrade(p1), "new format needs no upgrade");
        ok(!Safety.check("4821", "v2$zz"), "malformed stored value is refused, not a crash");

        // older formats still open once, and are marked for upgrade
        String legacy = Safety.sha256("1234");
        ok(Safety.check("1234", legacy) && !Safety.check("1235", legacy) && Safety.needsUpgrade(legacy), "legacy SHA-256");
        ok(Safety.check("1234", "1234") && !Safety.check("12345", "1234") && Safety.needsUpgrade("1234"), "legacy plain PIN");
        ok(Safety.check("anything", "") && !Safety.needsUpgrade(""), "no PIN set");

        // lock: 5 wrong tries lock for 30 s, then it opens again; a right PIN resets the count
        Safety.Lock l = new Safety.Lock();
        long t = 1_000_000;
        for (int i = 0; i < 4; i++) l.failed(t);
        ok(!l.locked(t), "four tries do not lock");
        l.failed(t);
        ok(l.locked(t) && l.secondsLeft(t) == 30, "fifth locks for 30 s");
        ok(l.locked(t + 29_999) && !l.locked(t + 30_000), "lock ends after 30 s");
        l.ok(); ok(!l.locked(t) && l.fails == 0, "reset");

        // restore: secrets and odd names are refused, plain values are accepted
        ok(!Safety.restoreKey("pin", "x") && !Safety.restoreKey("dump", "x"), "pin and dump are never restored");
        ok(!Safety.restoreKey("../x", "x") && !Safety.restoreKey("A", "x") && !Safety.restoreKey("", "x") && !Safety.restoreKey(null, "x"), "bad names");
        ok(!Safety.restoreKey("fare", new Object()) && !Safety.restoreKey("fare", null), "non-plain values");
        ok(!Safety.restoreKey("hist", new String(new char[Safety.MAX_VALUE + 1])), "oversized value");
        ok(Safety.restoreKey("fare", "60") && Safety.restoreKey("on", true) && Safety.restoreKey("chip_size", 2), "normal entries");

        // types: the settings the app reads as numbers or switches keep that type, the rest become text
        ok(Safety.coerce("chip_size", "2").equals(2) && Safety.coerce("chip_size", 2.0).equals(2), "number setting from text or JSON number");
        ok(Safety.coerce("chip_size", "big") == null, "number setting with junk is skipped");
        ok(Safety.coerce("on", "true").equals(true) && Safety.coerce("on", true).equals(true), "switch setting");
        ok(Safety.coerce("on", "maybe") == null && Safety.coerce("on", 1) == null, "switch setting with junk is skipped");
        ok(Safety.coerce("fare", 60.0).equals("60") && Safety.coerce("fare", 60).equals("60") && Safety.coerce("petrol", 104.5).equals("104.5"), "text settings");
        ok(Safety.coerce("hist", "a|b").equals("a|b"), "text stays text");

        System.out.println("Safety OK");
    }
}
