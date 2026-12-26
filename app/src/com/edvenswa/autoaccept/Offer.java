package com.edvenswa.autoaccept;

/** A ride offer the rider saw. reason is why the rule turned it away (null = it passed). */
final class Offer {
    long ts; double fare; Double pickup, drop; int mins = -1; String type = "Bike"; String reason; boolean accepted;
    Offer(long ts, double fare, Double pickup, Double drop, int mins, String type, String reason, boolean accepted) {
        this.ts = ts; this.fare = fare; this.pickup = pickup; this.drop = drop; this.mins = mins; this.type = type; this.reason = reason; this.accepted = accepted;
    }
    double km() { return (pickup == null ? 0 : pickup) + (drop == null ? 0 : drop); }
}
