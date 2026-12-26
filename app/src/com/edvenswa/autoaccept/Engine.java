package com.edvenswa.autoaccept;

import android.content.SharedPreferences;
import java.util.Arrays;
import java.util.Locale;

/**
 * The decision and money rules, with no screens and no services, so they can be tested on a plain JVM.
 * The rider's rule is four numbers: minimum fare, maximum pickup distance, maximum drop distance, minimum earning per km.
 * A value of 0 (or empty) means "no limit" for that number.
 */
final class Engine {
    private Engine() { }

    // ---------- number helpers ----------
    static double pref(SharedPreferences sp, String k, double def) {
        try { return Double.parseDouble(sp.getString(k, String.valueOf(def))); } catch (Exception e) { return def; }
    }

    /** Whole numbers without decimals, otherwise one decimal. */
    static String n(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.US, "%.1f", v); }

    /** At most dp decimals, no trailing zeros. */
    static String num(double v, int dp) {
        String s = String.format(Locale.US, "%." + dp + "f", v);
        return s.contains(".") ? s.replaceAll("0+$", "").replaceAll("\\.$", "") : s;
    }

    static String fmtDist(double km) { return num(km, 2) + " km"; }

    // ---------- money ----------
    static final String[] TYPES = {"Bike", "Auto", "Car"};
    static final double[] DEF_MILEAGE = {45, 25, 15}; // km per litre

    /** Earnings per km over the whole trip (pickup + drop). NaN if unknown. */
    static double perKm(double fare, Double pickup, Double drop) {
        double km = (pickup == null ? 0 : pickup) + (drop == null ? 0 : drop);
        return km > 0 ? fare / km : Double.NaN;
    }

    /** Fuel cost per km for a ride type = fuel price / mileage. */
    static double costPerKm(SharedPreferences sp, String type) {
        int i = Math.max(0, Arrays.asList(TYPES).indexOf(type));
        double mileage = pref(sp, "mile_" + TYPES[i], DEF_MILEAGE[i]);
        return mileage > 0 ? pref(sp, "petrol", 105) / mileage : 0;
    }

    /** The earning per km the rider wants: their own minimum, or 8 if they set none. Chips are coloured against it. */
    static double target(SharedPreferences sp) {
        double t = pref(sp, "perkm", 0);
        return t > 0 ? t : 8;
    }

    /** 2 = worth it, 1 = average, 0 = low, relative to the rider's target. */
    static int verdict(double perKm, double target) {
        return perKm >= target ? 2 : perKm >= target * 0.75 ? 1 : 0;
    }

    /** A plain sentence of the rule, for the Home screen. Empty when nothing is set. */
    static String summary(SharedPreferences sp) {
        double f = pref(sp, "fare", 0), d = pref(sp, "dist", 0), m = pref(sp, "dropmax", 0), p = pref(sp, "perkm", 0);
        StringBuilder b = new StringBuilder();
        if (f > 0) b.append("\u2265 \u20B9").append(n(f));
        if (d > 0) b.append(b.length() > 0 ? ", " : "").append("pickup \u2264 ").append(fmtDist(d));
        if (m > 0) b.append(b.length() > 0 ? ", " : "").append("drop \u2264 ").append(fmtDist(m));
        if (p > 0) b.append(b.length() > 0 ? ", " : "").append("\u2265 \u20B9").append(n(p)).append("/km");
        return b.toString();
    }

    /**
     * Returns a plain-language reason the ride does not meet the rider's rule, or null if it does.
     * A distance the card did not show never passes a distance rule that is set (it cannot be checked).
     */
    static String decide(SharedPreferences sp, Double fare, Double km, Double drop) {
        double minFare = pref(sp, "fare", 0);
        if (fare < minFare)
            return String.format(Locale.US, I18n.t(sp, "Fare \u20B9%s is below your minimum of \u20B9%s"), n(fare), n(minFare));
        double maxKm = pref(sp, "dist", 0);
        if (maxKm > 0) {
            if (km == null) return I18n.t(sp, "Pickup distance not shown, so it can't be checked");
            if (km > maxKm)
                return String.format(Locale.US, I18n.t(sp, "Pickup %s is farther than your limit of %s"), fmtDist(km), fmtDist(maxKm));
        }
        double maxDrop = pref(sp, "dropmax", 0);
        if (maxDrop > 0) {
            if (drop == null) return I18n.t(sp, "Drop distance not shown, so it can't be checked");
            if (drop > maxDrop)
                return String.format(Locale.US, I18n.t(sp, "Drop %s is farther than your limit of %s"), fmtDist(drop), fmtDist(maxDrop));
        }
        double minPk = pref(sp, "perkm", 0);
        if (minPk > 0) {
            double pk = perKm(fare, km, drop);
            if (Double.isNaN(pk)) return I18n.t(sp, "Distance not shown, so earnings per km can't be checked");
            if (pk < minPk)
                return String.format(Locale.US, I18n.t(sp, "Pays \u20B9%s per km, below your minimum of \u20B9%s"), String.format(Locale.US, "%.1f", pk), n(minPk));
        }
        return null;
    }
}
