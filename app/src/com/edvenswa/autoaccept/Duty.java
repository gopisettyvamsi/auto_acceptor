package com.edvenswa.autoaccept;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Reads the driver app's duty switch label. Only whole labels count, so a sentence that mentions duty is ignored.
 * A label that offers to switch ("Go online") means the driver is currently off.
 */
public class Duty {
    static final Set<String> ON = new HashSet<>(Arrays.asList(
        "ON DUTY", "ONLINE", "YOU ARE ONLINE", "YOU'RE ONLINE", "YOU ARE ON DUTY", "YOU'RE ON DUTY", "GO OFFLINE", "GO OFF DUTY"));
    static final Set<String> OFF = new HashSet<>(Arrays.asList(
        "OFF DUTY", "OFFLINE", "YOU ARE OFFLINE", "YOU'RE OFFLINE", "YOU ARE OFF DUTY", "YOU'RE OFF DUTY", "GO ONLINE", "GO ON DUTY"));

    /** 1 = on duty, 0 = off duty, -1 = not a duty label. */
    public static int parse(String text) {
        if (text == null) return -1;
        String t = text.trim().replaceAll("\\s+", " ").replace('\u2019', '\'').toUpperCase(Locale.ROOT);
        if (ON.contains(t)) return 1;
        if (OFF.contains(t)) return 0;
        return -1;
    }
}
