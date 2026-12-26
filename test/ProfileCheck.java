package com.edvenswa.autoaccept;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;

/** Reads app/assets/apps.txt (run from the project root). Other checks call load() to get the same patterns the service uses. */
public class ProfileCheck {
    static Profile.Set load() {
        try {
            Profile.Set s = Profile.parse(new String(Files.readAllBytes(Paths.get("app/assets/apps.txt")), "UTF-8"), "en");
            Profile.cur = s.get("*");
            return s;
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    public static void main(String[] a) {
        Profile.Set s = load();
        assert s.errors == 0 : "bad lines in apps.txt: " + s.errors;
        Profile g = s.get("*");
        // Rapido regression: the bundled generic profile is exactly what the code used before the config existed
        assert g.fare.pattern().equals("(?:₹|Rs\\.?|INR)\\s*([0-9]+(?:\\.[0-9]+)?)");
        assert g.plus.pattern().equals("\\+\\s*(?:₹|Rs\\.?|INR)?\\s*([0-9]+(?:\\.[0-9]+)?)");
        assert g.bareSum.pattern().equals("^\\s*([0-9]+(?:\\.[0-9]+)?)\\s*\\+\\s*(?:₹|Rs\\.?|INR)?\\s*([0-9]+(?:\\.[0-9]+)?)\\s*$");
        assert g.dist.pattern().equals("^\\s*([0-9]+(?:\\.[0-9]+)?)\\s*(km|m)\\b");
        assert g.km.pattern().equals("([0-9]+(?:\\.[0-9]+)?)\\s*km");
        assert g.mins.pattern().equals("([0-9]+)\\s*min");
        assert Arrays.equals(g.accept, new String[]{"Accept", "Accept ride", "Accept order", "Accept trip"});
        assert Arrays.equals(g.reject, new String[]{"Reject", "Decline", "Skip"});
        assert s.get("com.rapido.rider") == g && s.get("com.unknown.app") == g : "unlisted apps use the generic profile";

        // Uber India card as seen in a screenshot (not a captured screen): comma fare, "Match", time and distance on one line
        Profile u = s.get("com.ubercab.driver");
        assert Profile.isLabel("Match", u.accept) && Profile.isLabel("Accept", u.accept);
        Profile.cur = u;
        double[] f = FareParser.parse(Arrays.asList("Go Intercity - 0% tax", "₹13,482.01", "₹500.00 allowance included", "2 min • 0.3 km", "Kaushambi, Gate 1"));
        assert f != null && f[0] == 13482.01 : Arrays.toString(f);
        assert u.dist.matcher("2 min • 0.3 km").find() && u.dist.matcher("17 hr 26 min • 1100.5 km").find() && !u.dist.matcher("2 min").find()
            && u.dist.matcher("6 min (1.0 km)").find() && u.dist.matcher("8 hr 28 min (609.9 km)").find();
        Profile.cur = g;
        assert FareParser.parse(Arrays.asList("₹60", "0.9 km")) [0] == 60 : "Rapido unchanged";

        // per-app override: only the listed keys change, the rest is inherited; language labels are added only for that language
        Profile.Set o = Profile.parse("[*]\naccept = Accept\nfare = ₹([0-9]+)\n[com.x]\naccept = Confirm | Match\naccept.hi = स्वीकार\n[com.y]\nfare = \\$([0-9.]+)\n", "hi");
        assert Arrays.equals(o.get("com.x").accept, new String[]{"Confirm", "Match", "स्वीकार"});
        assert Arrays.equals(o.get("com.y").accept, new String[]{"Accept"}) && o.get("com.y").fare.matcher("$12.5").find();
        assert o.get("com.x").fare.pattern().equals("₹([0-9]+)") && o.get("com.other").accept[0].equals("Accept");
        assert Profile.parse("[*]\naccept = A\nfare = (\n", "en").errors == 1 : "a bad regex is counted and skipped";
        assert Profile.isLabel(" accept ", g.accept) && !Profile.isLabel("Accepted", g.accept);

        // redaction keeps what the parser needs and nothing personal
        String raw = "pkg=x cards=1\ncard fare=60.0 pickup=0.9\n\nandroid.widget.TextView | Ravi Kumar | null\nandroid.widget.TextView | ₹60 | null\n"
            + "android.widget.TextView | 0.9 km | null\nandroid.widget.TextView | 9876543210 | null\nandroid.widget.Button | Accept | null | clickable\n"
            + "android.widget.TextView | 12 Some Street, Hitech City, 500081 | null\nandroid.widget.TextView | call me@x.com | null";
        String r = Redact.dump(raw, g);
        assert r.contains("| ₹60 |") && r.contains("| 0.9 km |") && r.contains("| Accept |") && r.contains("card fare=60.0 pickup=0.9");
        assert !r.contains("Ravi") && !r.contains("9876") && !r.contains("Street") && !r.contains("me@x");
        System.out.println("Profile OK");
    }
}
