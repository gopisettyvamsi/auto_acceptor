package com.edvenswa.autoaccept;

import java.util.List;

/** Saved areas to avoid: storage, circle hit test, name match. */
public class AvoidCheck {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }

    public static void main(String[] a) {
        String s = "";
        s = Avoid.add(s, 17.4486, 78.3908, 800, "Madhapur");
        s = Avoid.add(s, 17.5000, 78.4000, 500, "Kukat, pally"); // a comma in a name must not break the format
        List<Avoid.Zone> z = Avoid.parse(s);
        ok(z.size() == 2 && z.get(1).name.equals("Kukat  pally"), "two zones saved: " + z.size());

        ok("Madhapur".equals(Avoid.hit(z, 17.4490, 78.3912)), "a point 50 m from the centre is inside");
        ok(Avoid.hit(z, 17.4486, 78.4100) == null, "a point 2 km away is outside");
        ok(Math.abs(Avoid.meters(17.0, 78.0, 17.0, 78.0)) < 1e-6 && Math.abs(Avoid.meters(17.0, 78.0, 18.0, 78.0) - 111195) < 300, "distance");

        ok("Madhapur".equals(Avoid.nameHit(z, "Gate A, Madhapur Silicon Valley, Hyderabad")), "name found in the address");
        ok(Avoid.nameHit(z, "Gachibowli, Hyderabad") == null, "other places do not match");
        ok(Avoid.nameHit(Avoid.parse(Avoid.add("", 1, 1, 500, "")), "Area 51") == null, "an unnamed zone never matches by name");

        s = Avoid.remove(s, 0);
        ok(Avoid.parse(s).size() == 1 && Avoid.parse(s).get(0).name.startsWith("Kukat"), "remove");
        ok(Avoid.parse("x\n1,2\nabc,1,500,Bad\n95,10,500,TooFar\n10,10,5,TooSmall").isEmpty(), "damaged lines are ignored");
        String many = "";
        for (int i = 0; i < 40; i++) many = Avoid.add(many, 17 + i * 0.001, 78, 500, "Z" + i);
        ok(Avoid.parse(many).size() == Avoid.MAX && Avoid.parse(many).get(Avoid.MAX - 1).name.equals("Z39"), "capped, newest kept");
    }
}
