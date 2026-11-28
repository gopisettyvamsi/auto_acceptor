package com.edvenswa.autoaccept;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Things that make a driver want to open the app: a streak of working days, this week against last, a personal best and
 * achievements with visible progress. Plain arithmetic over the saved rides, no Android classes, so it is tested on a JVM.
 * It never changes how rides are accepted.
 */
final class Engage {
    private Engage() { }

    static long dayStart(long ts) {
        Calendar c = Calendar.getInstance(); c.setTimeInMillis(ts);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    /** The start of the day `back` days before the day that starts at `day` (DST-safe). */
    static long daysBefore(long day, int back) {
        Calendar c = Calendar.getInstance(); c.setTimeInMillis(day);
        c.add(Calendar.DAY_OF_MONTH, -back);
        return c.getTimeInMillis();
    }

    static final class Stats {
        int rides, streak, bestStreak; double km, bestDay, today, thisWeek, lastWeek; long bestDayStart;
    }

    /** Builds everything from the rides (time, fare, km per ride). `now` decides what "today" is. */
    static Stats stats(long[] t, double[] fare, double[] km, long now) {
        Stats s = new Stats();
        Map<Long, Double> perDay = new HashMap<>();
        for (int i = 0; i < t.length; i++) {
            long d = dayStart(t[i]);
            Double v = perDay.get(d);
            perDay.put(d, (v == null ? 0 : v) + fare[i]);
            s.rides++; s.km += km[i];
        }
        long today = dayStart(now);
        Double td = perDay.get(today);
        s.today = td == null ? 0 : td;
        for (Map.Entry<Long, Double> e : perDay.entrySet()) if (e.getValue() > s.bestDay) { s.bestDay = e.getValue(); s.bestDayStart = e.getKey(); }
        for (int back = 0; back < 7; back++) {
            Double a = perDay.get(daysBefore(today, back)), b = perDay.get(daysBefore(today, back + 7));
            s.thisWeek += a == null ? 0 : a; s.lastWeek += b == null ? 0 : b;
        }
        // streak: consecutive days with a ride. It stays alive through today if yesterday had one (the day is not over yet).
        long cursor = perDay.containsKey(today) ? today : daysBefore(today, 1);
        while (perDay.containsKey(cursor)) { s.streak++; cursor = daysBefore(cursor, 1); }
        // best streak ever
        TreeSet<Long> days = new TreeSet<>(perDay.keySet());
        int run = 0; long prev = -1;
        for (long d : days) {
            run = prev != -1 && daysBefore(d, 1) == prev ? run + 1 : 1;
            if (run > s.bestStreak) s.bestStreak = run;
            prev = d;
        }
        return s;
    }

    static final class Badge {
        final String id, title, how; final double need; double have;
        Badge(String id, String title, String how, double need, double have) { this.id = id; this.title = title; this.how = how; this.need = need; this.have = Math.min(have, need); }
        boolean done() { return have >= need; }
        double progress() { return need <= 0 ? 1 : have / need; }
    }

    static List<Badge> badges(Stats s) {
        List<Badge> b = new ArrayList<>();
        b.add(new Badge("first", "First ride", "Accept your first ride", 1, s.rides));
        b.add(new Badge("rides10", "Getting going", "Accept 10 rides", 10, s.rides));
        b.add(new Badge("rides50", "Regular", "Accept 50 rides", 50, s.rides));
        b.add(new Badge("rides100", "Road warrior", "Accept 100 rides", 100, s.rides));
        b.add(new Badge("rides500", "Legend", "Accept 500 rides", 500, s.rides));
        b.add(new Badge("day1000", "Big day", "Earn ₹1,000 in one day", 1000, s.bestDay));
        b.add(new Badge("day2000", "Huge day", "Earn ₹2,000 in one day", 2000, s.bestDay));
        b.add(new Badge("streak3", "On a roll", "Work 3 days in a row", 3, s.bestStreak));
        b.add(new Badge("streak7", "Full week", "Work 7 days in a row", 7, s.bestStreak));
        b.add(new Badge("streak30", "Unstoppable", "Work 30 days in a row", 30, s.bestStreak));
        b.add(new Badge("km100", "First 100 km", "Drive 100 km on accepted rides", 100, s.km));
        b.add(new Badge("km1000", "1,000 km club", "Drive 1,000 km on accepted rides", 1000, s.km));
        return b;
    }

    /** The unfinished badge that is closest to done, or null when everything is done. */
    static Badge next(List<Badge> all) {
        Badge best = null;
        for (Badge b : all) if (!b.done() && (best == null || b.progress() > best.progress())) best = b;
        return best;
    }

    /** Ids of badges done now that were not in the comma-separated list of ones already celebrated. */
    static List<Badge> newlyDone(List<Badge> all, String seenCsv) {
        List<Badge> out = new ArrayList<>();
        String seen = "," + (seenCsv == null ? "" : seenCsv) + ",";
        for (Badge b : all) if (b.done() && !seen.contains("," + b.id + ",")) out.add(b);
        return out;
    }

    /** Percent change of this week over last, or Integer.MIN_VALUE when there is nothing to compare with. */
    static int weekChange(Stats s) {
        if (s.lastWeek <= 0) return Integer.MIN_VALUE;
        return (int) Math.round((s.thisWeek - s.lastWeek) / s.lastWeek * 100);
    }

    /** One encouraging, true sentence for the top of Home. goal = the driver's daily goal (0 = none). */
    static String nudge(Stats s, double goal) {
        if (s.rides == 0) return "Accept your first ride to start your streak.";
        if (goal > 0 && s.today >= goal) return "Goal reached today. Everything now is a bonus.";
        if (goal > 0 && s.today > 0 && goal - s.today <= goal * 0.25) return "Almost there: ₹" + Math.round(goal - s.today) + " to your daily goal.";
        if (s.today > 0 && s.bestDay > s.today && s.bestDay - s.today <= s.bestDay * 0.25) return "₹" + Math.round(s.bestDay - s.today) + " from your best day.";
        if (s.today == 0 && s.streak >= 2) return "Keep your " + s.streak + "-day streak alive with a ride today.";
        if (s.streak >= 3) return s.streak + " days in a row. Nice work.";
        if (s.today > 0) return "Good start today.";
        return "A fresh day. Your next ride starts a new streak.";
    }
}
