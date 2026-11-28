package com.edvenswa.autoaccept;

import android.content.SharedPreferences;

/**
 * Watches how well ride cards are being read, on the phone only. A driver app that changes its screen shows up here first:
 * cards start arriving without distances. Never blocks anything; the Home screen just says so.
 *
 * "h_recent" holds the outcome of the last 40 distinct cards, newest last: 'f' = fare and both distances read, 'p' = something missing.
 */
final class Health {
    private Health() { }
    static final int WINDOW = 40, MIN_FOR_WARNING = 10;
    static final double WARN_BELOW = 0.5;   // fewer than half the recent cards fully read

    /** Applies one outcome to the stored history. Pure, so it can be tested. */
    static String push(String recent, boolean full) {
        String s = (recent == null ? "" : recent) + (full ? 'f' : 'p');
        return s.length() > WINDOW ? s.substring(s.length() - WINDOW) : s;
    }

    /** Share of recent cards that were read fully, or -1 when there are too few to say. */
    static double readRate(String recent) {
        if (recent == null || recent.length() < MIN_FOR_WARNING) return -1;
        int f = 0;
        for (int i = 0; i < recent.length(); i++) if (recent.charAt(i) == 'f') f++;
        return f / (double) recent.length();
    }

    static boolean needsAttention(String recent) { double r = readRate(recent); return r >= 0 && r < WARN_BELOW; }

    /** Called once per new card. */
    static void record(SharedPreferences sp, Double pickup, Double drop) {
        try {
            sp.edit().putString("h_recent", push(sp.getString("h_recent", ""), pickup != null && drop != null))
                .putString("h_last", String.valueOf(System.currentTimeMillis())).apply();
        } catch (Exception e) { /* counters are optional */ }
    }
}
