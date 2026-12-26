package com.edvenswa.autoaccept;

import java.util.LinkedHashMap;
import java.util.Map;

public class PresetsCheck {
    public static void main(String[] a) {
        Map<String, Map<String, String>> p = Defaults.parse(
            "[Cautious]\nfare=50\nneed_network=true\nminprofit=25\ndist=2\n[Balanced]\nfare=30\nneed_network=true\nminprofit=0\ndist=3\n");
        Map<String, String> cur = new LinkedHashMap<>();
        cur.put("fare", "30"); cur.put("dist", "3.0"); cur.put("need_network", "true");
        assert Presets.detect(cur, p).equals("Balanced") : "missing setting counts as 0, 3.0 equals 3";
        cur.put("fare", "31");
        assert Presets.detect(cur, p).equals(Presets.CUSTOM);

        Presets.Result r = Presets.apply(cur, p.get("Cautious"));
        assert r.values.get("fare").equals("50") && r.previous.get("fare").equals("31");
        assert r.absent.contains("minprofit") && !r.previous.containsKey("minprofit");
        String text = Presets.toText(r);
        Map<String, String> back = Presets.fromText(text);
        assert back.get("fare").equals("31") && back.containsKey("minprofit") && back.get("minprofit") == null : text;

        Map<String, String> now = new LinkedHashMap<>(cur);
        now.putAll(r.values);
        assert Presets.detect(now, p).equals("Cautious");
        for (Map.Entry<String, String> e : back.entrySet()) { if (e.getValue() == null) now.remove(e.getKey()); else now.put(e.getKey(), e.getValue()); }
        assert now.equals(cur) : "undo restores exactly";
        assert Presets.detect(cur, new LinkedHashMap<String, Map<String, String>>()).equals(Presets.CUSTOM);
        assert Presets.fromText(null).isEmpty() && Presets.fromText("").isEmpty();
        System.out.println("Presets OK");
    }
}
