package com.edvenswa.autoaccept;

/** When auto-accept must hold off whatever the filters say. No Android classes. */
final class Guards {
    private Guards() { }

    static final int NONE = 0, BATTERY = 1, NETWORK = 2, TRIP = 3;

    /**
     * @param battery   percent 0-100, or -1 if unknown (never blocks)
     * @param minBattery the driver's limit in percent; 0 turns the check off. A charging phone is never blocked.
     * @param holdMs    how long after an accepted ride a new one is held back; 0 turns it off
     * @param sinceAccept ms since the last accepted ride, or a negative number if none
     */
    static int check(int battery, boolean charging, double minBattery, boolean online, boolean needNetwork, long sinceAccept, long holdMs) {
        if (minBattery > 0 && battery >= 0 && !charging && battery < minBattery) return BATTERY;
        if (needNetwork && !online) return NETWORK;
        if (holdMs > 0 && sinceAccept >= 0 && sinceAccept < holdMs) return TRIP;
        return NONE;
    }

    /** The accept delay the driver chose, kept between the allowed minimum and maximum. */
    static long delayMs(double chosen, double min, double max) {
        if (max < min) max = min;
        return (long) Math.max(min, Math.min(max, chosen));
    }
}
