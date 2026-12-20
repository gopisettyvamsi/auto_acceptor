package com.edvenswa.autoaccept;

/** Only whole duty labels are recognised. */
public class DutyCheck {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }

    public static void main(String[] a) {
        ok(Duty.parse("ON DUTY") == 1 && Duty.parse("  On Duty ") == 1 && Duty.parse("Online") == 1 && Duty.parse("You\u2019re online") == 1, "on");
        ok(Duty.parse("OFF DUTY") == 0 && Duty.parse("off  duty") == 0 && Duty.parse("Offline") == 0, "off");
        ok(Duty.parse("Go online") == 0 && Duty.parse("Go offline") == 1, "a switch offer means the opposite state");
        ok(Duty.parse("Go on duty to get rides") == -1 && Duty.parse("Online payments") == -1, "a sentence is not a label");
        ok(Duty.parse("Duty") == -1 && Duty.parse("") == -1 && Duty.parse(null) == -1, "others");
    }
}
