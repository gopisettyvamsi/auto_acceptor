package com.edvenswa.autoaccept;

import android.content.SharedPreferences;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * The decision and money rules, with no screens and no services, so they can be tested on a plain JVM.
 * Moved here unchanged from AcceptService.decide and MainActivity; both still call these through one-line forwards.
 * Everything time- or location-dependent is passed in.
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

    static boolean meters(SharedPreferences sp) { return "m".equals(sp.getString("dist_unit", "km")); }
    static String fmtDist(SharedPreferences sp, double km) { return meters(sp) ? Math.round(km * 1000) + " m" : num(km, 2) + " km"; }

    // ---------- money ----------
    static final String[] TYPES = {"Bike", "Auto", "Car"};
    static final double[] DEF_MILEAGE = {45, 25, 15}; // km per litre

    /** Earnings per km over the whole trip (pickup + drop). NaN if unknown. */
    static double perKm(double fare, Double pickup, Double drop) {
        double km = (pickup == null ? 0 : pickup) + (drop == null ? 0 : drop);
        return km > 0 ? fare / km : Double.NaN;
    }

    /** Fuel cost per km for a ride type = fuel price / mileage, plus the maintenance per km the driver entered. */
    static double costPerKm(SharedPreferences sp, String type) {
        int i = Math.max(0, Arrays.asList(TYPES).indexOf(type));
        double mileage = pref(sp, "mile_" + TYPES[i], DEF_MILEAGE[i]);
        return (mileage > 0 ? pref(sp, "petrol", 105) / mileage : 0) + pref(sp, "maint", 0);
    }

    static double targetFor(SharedPreferences sp, String type) {
        return pref(sp, "target_" + type, pref(sp, "target", 8));
    }

    /** 2 = worth it, 1 = average, 0 = low, relative to the user's target. */
    static int verdict(double perKm, double target) {
        return perKm >= target ? 2 : perKm >= target * 0.75 ? 1 : 0;
    }

    /** 0-100: profit per km after costs against twice the driver's own target (so the target itself scores 50). -1 if no distance. */
    static int score(SharedPreferences sp, double fare, double trip, String type) {
        if (trip <= 0) return -1;
        double net = (fare - costPerKm(sp, type) * trip) / trip, t = targetFor(sp, type);
        return (int) Math.max(0, Math.min(100, t > 0 ? 100 * net / (2 * t) : 0));
    }

    // ---------- time profiles: Weekend > Night (22-5) > Peak (7-10, 17-21) > normal ----------
    static String slot(Calendar c) {
        int d = c.get(Calendar.DAY_OF_WEEK), h = c.get(Calendar.HOUR_OF_DAY);
        if (d == Calendar.SATURDAY || d == Calendar.SUNDAY) return "weekend";
        if (h >= 22 || h < 5) return "night";
        if ((h >= 7 && h < 10) || (h >= 17 && h < 21)) return "peak";
        return "";
    }

    /** A filter value for the given time: the time profile's override if set, else the base value. */
    static double eff(SharedPreferences sp, String k, double def, Calendar now) {
        String sl = slot(now);
        if (!sl.isEmpty()) try { String v = sp.getString("tp_" + sl + "_" + k, ""); if (!v.isEmpty()) return Double.parseDouble(v); } catch (Exception e) { /* use base */ }
        return pref(sp, k, def);
    }

    /** What the driver has done so far today, read from the saved rides. */
    static final class Day {
        int rides; double km, earned; long first = Long.MAX_VALUE;
    }

    /**
     * Returns a plain-language reason the ride does not meet the filters, or null if it does.
     * awayKm is the distance from the driver's base (-1 = unknown, which never blocks a ride).
     */
    static String decide(SharedPreferences sp, Double fare, Double km, Double drop, int mins, String type,
                         double awayKm, Supplier<Day> today, Calendar now) {
        if (sp.getBoolean("break_on", false)) return I18n.t(sp, "You are on a break");
        double minFare = eff(sp, "fare", 0, now);
        boolean orMode = sp.getBoolean("or_mode", false); // ponytail: OR covers fare vs earnings-per-km only, the pair drivers actually trade off
        double pkMin = eff(sp, "perkm", 0, now), pkNow = perKm(fare, km, drop);
        boolean pkOk = pkMin > 0 && !Double.isNaN(pkNow) && pkNow >= pkMin;
        if (fare < minFare && !(orMode && pkOk))
            return String.format(Locale.US, I18n.t(sp, "Fare ₹%s is below your minimum of ₹%s"), n(fare), n(minFare));
        double rejLo = pref(sp, "rejlo", 0), rejHi = pref(sp, "rejhi", 0);
        if (rejHi > 0 && fare >= rejLo && fare <= rejHi) // ponytail: fare range only, add per-filter ranges if needed
            return String.format(Locale.US, I18n.t(sp, "Fare ₹%s is inside your reject range of ₹%s to ₹%s"), n(fare), n(rejLo), n(rejHi));
        double trip = (km == null ? 0 : km) + (drop == null ? 0 : drop);
        double maxFare = pref(sp, "maxfare", 0);
        if (maxFare > 0 && fare > maxFare)
            return String.format(Locale.US, I18n.t(sp, "Fare ₹%s is above your maximum of ₹%s"), n(fare), n(maxFare));
        double minTrip = pref(sp, "mintrip", 0), maxTrip = pref(sp, "maxtrip", 0);
        if ((minTrip > 0 || maxTrip > 0) && trip == 0) return I18n.t(sp, "Distance not shown, so trip length can't be checked");
        if (minTrip > 0 && trip < minTrip)
            return String.format(Locale.US, I18n.t(sp, "Trip %s is shorter than your minimum of %s"), fmtDist(sp, trip), fmtDist(sp, minTrip));
        if (maxTrip > 0 && trip > maxTrip)
            return String.format(Locale.US, I18n.t(sp, "Trip %s is longer than your limit of %s"), fmtDist(sp, trip), fmtDist(sp, maxTrip));
        double maxMins = pref(sp, "maxmins", 0);
        if (maxMins > 0 && mins >= 0 && mins > maxMins)
            return String.format(Locale.US, I18n.t(sp, "Ride takes %s min, longer than your limit of %s"), String.valueOf(mins), n(maxMins));
        double net = fare - costPerKm(sp, type) * trip; // fuel plus the maintenance per km, if the driver entered one
        double minProfit = pref(sp, "minprofit", 0);
        if (minProfit > 0 && net < minProfit)
            return String.format(Locale.US, I18n.t(sp, "Profit ₹%s after fuel is below your minimum of ₹%s"), n(Math.round(net)), n(minProfit));
        double minNetKm = pref(sp, "minnetkm", 0);
        if (minNetKm > 0) {
            if (trip == 0) return I18n.t(sp, "Distance not shown, so profit per km can't be checked");
            if (net / trip < minNetKm)
                return String.format(Locale.US, I18n.t(sp, "Profit ₹%s per km after fuel is below your minimum of ₹%s"), String.format(Locale.US, "%.1f", net / trip), n(minNetKm));
        }
        double minHr = pref(sp, "minhr", 0);
        if (minHr > 0 && mins > 0 && net / (mins / 60.0) < minHr)
            return String.format(Locale.US, I18n.t(sp, "Profit ₹%s per hour is below your minimum of ₹%s"), n(Math.round(net / (mins / 60.0))), n(minHr));
        double dayRides = pref(sp, "dayrides", 0), dayKm = pref(sp, "daykm", 0);
        if (dayRides > 0 || dayKm > 0) {
            Day d = today.get();
            if (dayRides > 0 && d.rides >= dayRides) return String.format(Locale.US, I18n.t(sp, "Daily limit of %s rides reached"), n(dayRides));
            if (dayKm > 0 && d.km >= dayKm) return String.format(Locale.US, I18n.t(sp, "Daily limit of %s reached"), fmtDist(sp, dayKm));
        }
        double goal = pref(sp, "goal", 0);
        if (goal > 0 && sp.getBoolean("goal_stop", false) && today.get().earned >= goal)
            return I18n.t(sp, "Daily goal reached, auto-accept paused");
        String sf = sp.getString("shift_from", ""), st = sp.getString("shift_to", "");
        if (!sf.isEmpty() && !st.isEmpty()) try {
            int a = Integer.parseInt(sf), b = Integer.parseInt(st), hr = now.get(Calendar.HOUR_OF_DAY);
            boolean inside = a == b || (a < b ? hr >= a && hr < b : hr >= a || hr < b);
            if (!inside) return String.format(Locale.US, I18n.t(sp, "Outside your shift hours (%s:00 to %s:00)"), sf, st);
        } catch (Exception e) { /* bad hour typed: no shift limit */ }
        double maxHrs = pref(sp, "maxhrs", 0);
        if (maxHrs > 0) {
            long first = today.get().first;
            if (first != Long.MAX_VALUE && now.getTimeInMillis() - first > maxHrs * 3600000L)
                return String.format(Locale.US, I18n.t(sp, "You have worked more than %s hours today"), n(maxHrs));
        }
        double radius = pref(sp, "radius", 0);
        if (radius > 0 && awayKm >= 0 && awayKm > radius) // unknown location (-1) never blocks a ride
            return String.format(Locale.US, I18n.t(sp, "You are %s from your base, outside your %s area"), fmtDist(sp, awayKm), fmtDist(sp, radius));
        double minScore = pref(sp, "minscore", 0);
        if (minScore > 0) {
            int sc = score(sp, fare, trip, type);
            if (sc < 0) return I18n.t(sp, "Distance not shown, so the ride score can't be checked");
            if (sc < minScore)
                return String.format(Locale.US, I18n.t(sp, "Ride score %s is below your minimum of %s"), String.valueOf(sc), n(minScore));
        }
        double maxKm = eff(sp, "dist", 0, now);
        if (maxKm > 0) {
            if (km == null) return I18n.t(sp, "Pickup distance not shown, so it can't be checked");
            if (km > maxKm)
                return String.format(Locale.US, I18n.t(sp, "Pickup %s is farther than your limit of %s"), fmtDist(sp, km), fmtDist(sp, maxKm));
        }
        double maxDrop = pref(sp, "dropmax", 0);
        if (maxDrop > 0) {
            if (drop == null) return I18n.t(sp, "Drop distance not shown, so it can't be checked");
            if (drop > maxDrop)
                return String.format(Locale.US, I18n.t(sp, "Drop %s is farther than your limit of %s"), fmtDist(sp, drop), fmtDist(sp, maxDrop));
        }
        double minPk = eff(sp, "perkm", 0, now);
        if (minPk > 0 && !(orMode && minFare > 0 && fare >= minFare)) {
            double pk = perKm(fare, km, drop);
            if (Double.isNaN(pk)) return I18n.t(sp, "Distance not shown, so earnings per km can't be checked");
            if (pk < minPk)
                return String.format(Locale.US, I18n.t(sp, "Pays ₹%s per km, below your minimum of ₹%s"), String.format(Locale.US, "%.1f", pk), n(minPk));
        }
        return null;
    }
}
