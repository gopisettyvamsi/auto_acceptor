package com.edvenswa.autoaccept;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a ride card's price from its text lines: the base fare plus any "+ extra"
 * (a tip the customer added, or a boost), e.g. "₹80 + ₹5", "₹80" then "+₹5", or "80 + 10".
 * Only the card's header (everything above the first distance line) is read, so other numbers are never mistaken for the fare.
 */
final class FareParser {

    /** A number as printed on screen, with thousands commas ("13,482.01"). */
    static double num(String s) { return Double.parseDouble(s.replace(",", "")); }

    /** Returns {base, extra}, or null when the card shows no price. */
    static double[] parse(List<String> lines) {
        StringBuilder header = new StringBuilder();
        for (String s : lines) {
            if (s.length() <= 24 && Profile.cur.dist.matcher(s).find()) break; // distances start below the price
            header.append(s).append('\n');
        }
        String h = header.toString();
        Matcher m = Profile.cur.fare.matcher(h);
        if (m.find()) {
            double base = num(m.group(1)), extra = 0;
            Matcher p = Profile.cur.plus.matcher(h.substring(m.end()));
            while (p.find()) extra += num(p.group(1));
            return new double[]{base, extra};
        }
        for (String s : lines) { // no currency sign at all: "80 + 10"
            Matcher b = Profile.cur.bareSum.matcher(s);
            if (b.find()) return new double[]{Double.parseDouble(b.group(1)), Double.parseDouble(b.group(2))};
        }
        return null;
    }
}
