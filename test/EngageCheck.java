package com.edvenswa.autoaccept;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.List;

/** Streaks (including the grace for today), week comparison, best day, achievements and the nudge line. */
public class EngageCheck {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }
    static long at(int day, int hour) { return new GregorianCalendar(2026, Calendar.NOVEMBER, day, hour, 0).getTimeInMillis(); }
    static final long NOW = at(25, 12);   // Wednesday 25 Nov, noon

    static Engage.Stats st(long[] t, double[] f) {
        double[] km = new double[t.length];
        java.util.Arrays.fill(km, 5);
        return Engage.stats(t, f, km, NOW);
    }

    public static void main(String[] a) {
        // nothing yet
        Engage.Stats s = st(new long[0], new double[0]);
        ok(s.rides == 0 && s.streak == 0 && s.bestStreak == 0 && s.bestDay == 0, "empty");
        ok(Engage.nudge(s, 500).startsWith("Accept your first ride"), "empty nudge");

        // rides on 23, 24, 25 -> 3-day streak including today
        s = st(new long[]{at(23, 9), at(24, 9), at(24, 18), at(25, 9)}, new double[]{100, 200, 50, 300});
        ok(s.streak == 3 && s.bestStreak == 3, "three-day streak: " + s.streak);
        ok(s.rides == 4 && s.km == 20, "counts");
        ok(s.today == 300 && s.bestDay == 300, "today and best day");

        // today empty but yesterday and the day before had rides: the streak is still alive
        s = st(new long[]{at(23, 9), at(24, 9)}, new double[]{100, 100});
        ok(s.streak == 2, "streak survives until the day is over: " + s.streak);
        ok(Engage.nudge(s, 0).startsWith("Keep your 2-day streak"), "nudge to keep it alive");

        // a missed day breaks it, but the best streak is remembered
        s = st(new long[]{at(15, 9), at(16, 9), at(17, 9), at(18, 9), at(22, 9), at(25, 9)}, new double[]{1, 1, 1, 1, 1, 1});
        ok(s.streak == 1 && s.bestStreak == 4, "streak " + s.streak + " best " + s.bestStreak);
        s = st(new long[]{at(20, 9)}, new double[]{100});
        ok(s.streak == 0, "last ride three days ago: no streak");

        // week against last week (19-25 this week, 12-18 last week)
        s = st(new long[]{at(25, 9), at(20, 9), at(18, 9), at(12, 9), at(11, 9)}, new double[]{300, 200, 250, 250, 999});
        ok(s.thisWeek == 500 && s.lastWeek == 500, "week totals " + s.thisWeek + "/" + s.lastWeek);
        ok(Engage.weekChange(s) == 0, "no change");
        s = st(new long[]{at(25, 9), at(18, 9)}, new double[]{300, 200});
        ok(Engage.weekChange(s) == 50, "up 50%: " + Engage.weekChange(s));
        s = st(new long[]{at(25, 9)}, new double[]{300});
        ok(Engage.weekChange(s) == Integer.MIN_VALUE, "no last week: nothing to compare");

        // badges: progress, done, next, newly done
        s = st(new long[]{at(25, 9), at(24, 9), at(23, 9)}, new double[]{600, 500, 100});
        List<Engage.Badge> b = Engage.badges(s);
        ok(b.get(0).done() && !b.get(1).done(), "first ride done, ten rides not");
        ok(Math.abs(b.get(1).progress() - 0.3) < 1e-9, "3 of 10 rides");
        Engage.Badge streak3 = null;
        for (Engage.Badge x : b) if (x.id.equals("streak3")) streak3 = x;
        ok(streak3 != null && streak3.done(), "three-day streak badge");
        Engage.Badge nx = Engage.next(b);
        ok(nx != null && !nx.done() && nx.progress() >= 0.3, "next badge is the closest one: " + nx.id);
        ok(Engage.newlyDone(b, "").size() == 2, "two new badges: " + Engage.newlyDone(b, "").size());
        ok(Engage.newlyDone(b, "first,streak3").isEmpty(), "already celebrated badges are not shown again");
        ok(Engage.newlyDone(b, "first").size() == 1 && Engage.newlyDone(b, "first").get(0).id.equals("streak3"), "only the new one");
        ok(new Engage.Badge("x", "x", "x", 10, 99).have == 10, "progress is capped at the goal");

        // nudges
        s = st(new long[]{at(25, 9), at(24, 9)}, new double[]{450, 600});
        ok(Engage.nudge(s, 500).startsWith("Almost there: ₹50"), "close to the goal: " + Engage.nudge(s, 500));
        ok(Engage.nudge(s, 400).startsWith("Goal reached"), "goal reached");
        ok(Engage.nudge(s, 0).startsWith("₹150 from your best day"), "close to the best day: " + Engage.nudge(s, 0));
        s = st(new long[]{at(25, 9)}, new double[]{100});
        ok(Engage.nudge(s, 0).equals("Good start today."), "plain good start");

        System.out.println("Engage OK");
    }
}
