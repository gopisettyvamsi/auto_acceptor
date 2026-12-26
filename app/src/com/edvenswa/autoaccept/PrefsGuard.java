package com.edvenswa.autoaccept;

import android.content.SharedPreferences;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Protects the app from settings saved by older versions under the same name but a different type
 * (an old build saved a number as text, the current one reads it as a number, and the mismatch crashed the app).
 * Settings of removed features are simply never read again, so they stay harmlessly in storage.
 * A wrong-typed setting is removed so its default applies, instead of throwing.
 */
final class PrefsGuard {
    static final Set<String> INTS = new HashSet<>(Arrays.asList("text_scale", "bx", "by"));
    static final Set<String> BOOLEANS = new HashSet<>(Arrays.asList(
        "on", "run", "batt_ok", "batt_hide", "need_network", "diag", "duty_seen", "chip", "alert", "bubble", "notif", "dark", "onboarded"));

    /** Removes every known setting whose stored type is not the type the app expects. */
    static void sanitize(SharedPreferences sp) {
        SharedPreferences.Editor ed = null;
        for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
            String k = e.getKey();
            Object v = e.getValue();
            boolean bad = (INTS.contains(k) && !(v instanceof Integer)) || (BOOLEANS.contains(k) && !(v instanceof Boolean));
            if (bad) {
                if (ed == null) ed = sp.edit();
                ed.remove(k);
            }
        }
        if (ed != null) ed.apply();
    }

    /** Reads a number setting; a value stored as another type counts as missing. */
    static int getInt(SharedPreferences sp, String key, int def) {
        try {
            return sp.getInt(key, def);
        } catch (ClassCastException ex) {
            sp.edit().remove(key).apply();
            return def;
        }
    }
}
