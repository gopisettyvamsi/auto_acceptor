package com.edvenswa.autoaccept;

/** Reads the driver app's duty switch label. Only the exact labels count, so a sentence that mentions duty is ignored. */
public class Duty {
    /** 1 = on duty, 0 = off duty, -1 = not a duty label. */
    public static int parse(String text) {
        if (text == null) return -1;
        String t = text.trim().replaceAll("\\s+", " ").toUpperCase(java.util.Locale.ROOT);
        if (t.equals("ON DUTY")) return 1;
        if (t.equals("OFF DUTY")) return 0;
        return -1;
    }
}
