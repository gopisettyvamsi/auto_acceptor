package com.edvenswa.autoaccept;

/** Only the exact duty labels are recognised. */
public class DutyCheck {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }

    public static void main(String[] a) {
        ok(Duty.parse("ON DUTY") == 1 && Duty.parse("  On Duty ") == 1 && Duty.parse("on\u00a0duty".replace('\u00a0', ' ')) == 1, "on");
        ok(Duty.parse("OFF DUTY") == 0 && Duty.parse("off  duty") == 0, "off");
        ok(Duty.parse("Go on duty to get rides") == -1, "a sentence is not a label");
        ok(Duty.parse("Duty") == -1 && Duty.parse("") == -1 && Duty.parse(null) == -1, "others");
    }
}
