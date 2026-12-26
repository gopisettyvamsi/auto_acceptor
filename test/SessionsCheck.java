package com.edvenswa.autoaccept;

import java.util.Calendar;
import java.util.GregorianCalendar;

/** In/out pairs, gross vs effective hours, clipping to a day, the 4 hour cap. */
public class SessionsCheck {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }
    static final long H = 3600_000, M = 60_000;
    static long at(int day, int h, int m) { return new GregorianCalendar(2026, Calendar.NOVEMBER, day, h, m).getTimeInMillis(); }

    public static void main(String[] a) {
        long ds = at(25, 0, 0), de = at(26, 0, 0);
        // the screenshot pattern: in 9:17, out 11:25, in 11:27, out 11:43
        String s = "";
        s = Sessions.mark(s, true, at(25, 9, 17));
        s = Sessions.mark(s, true, at(25, 9, 30));   // repeat: no second session
        ok(s.split(";").length == 1, "double on ignored");
        s = Sessions.mark(s, false, at(25, 11, 25));
        s = Sessions.mark(s, false, at(25, 11, 30)); // repeat off ignored
        s = Sessions.mark(s, true, at(25, 11, 27));
        s = Sessions.mark(s, false, at(25, 11, 43));
        Sessions.Day d = Sessions.day(s, ds, de, at(25, 12, 0));
        ok(d.rows.size() == 2 && !d.open, "two rows");
        ok(d.effective == 2 * H + 8 * M + 16 * M, "effective " + d.effective);          // 2h08 + 16m
        ok(d.gross == 2 * H + 26 * M, "gross " + d.gross);                                // 9:17 -> 11:43
        ok(d.gross >= d.effective, "gross is never smaller");
        ok(!d.overCap(Sessions.cap(4)), "under the cap");

        // an open session counts up to now and trips the cap
        s = Sessions.mark(s, true, at(25, 12, 0));
        d = Sessions.day(s, ds, de, at(25, 14, 0));
        ok(d.open && d.rows.size() == 3, "open row");
        ok(d.effective == 4 * H + 24 * M && d.overCap(Sessions.cap(4)), "4h reached: " + Sessions.dur(d.effective));

        // a session across midnight is split between the two days
        String n = Sessions.mark("", true, at(25, 23, 0));
        n = Sessions.mark(n, false, at(26, 1, 0));
        ok(Sessions.day(n, ds, de, at(26, 2, 0)).effective == H, "before midnight");
        ok(Sessions.day(n, de, at(27, 0, 0), at(26, 2, 0)).effective == H, "after midnight");
        ok(Sessions.day(n, at(24, 0, 0), ds, at(26, 2, 0)).rows.isEmpty(), "day before is empty");

        // damaged data never throws
        ok(Sessions.day("x;1,2,3;a,b;5,9", ds, de, at(25, 12, 0)).rows.isEmpty(), "garbage ignored");
        ok(Sessions.day(null, ds, de, 0).gross == 0, "null");

        ok(!d.overCap(Sessions.cap(0)) && Sessions.cap(0) == 0 && Sessions.cap(-1) == 0 && Sessions.cap(2.5) == 150 * M, "no limit when 0");
        ok(Sessions.dur(125 * M).equals("2h 05m") && Sessions.dur(45 * M).equals("45m") && Sessions.dur(0).equals("0m"), "dur");
    }
}
