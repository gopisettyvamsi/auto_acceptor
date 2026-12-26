package com.edvenswa.autoaccept;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import android.graphics.Bitmap;

public class MainActivity extends Activity {
    static final String PREFS = "p";
    static final String DEFAULT_PKGS = "com.rapido.rider,com.rapido.captain,com.ubercab.driver,com.olacabs.oladriver";
    // user-facing app names -> internal package ids (never shown on screen)
    static final String[][] APPS = {
        {"Rapido", "com.rapido.rider,com.rapido.captain"},
        {"Uber Driver", "com.ubercab.driver"},
        {"Ola Driver", "com.olacabs.oladriver"}};
    static {
        I18n.a("Show trip details after accepting", "स्वीकार करने के बाद यात्रा विवरण दिखाएं", "అంగీకరించిన తరువాత ట్రిప్ వివరాలు చూపించు");
    }
    static final String[] LANGS = {"en", "hi", "te", "ta", "kn", "mr", "bn"};
    static final String[] LANG_NAMES = {"English", "\u0939\u093F\u0928\u094D\u0926\u0940", "\u0C24\u0C46\u0C32\u0C41\u0C17\u0C41",
        "\u0BA4\u0BAE\u0BBF\u0BB4\u0BCD", "\u0C95\u0CA8\u0CCD\u0CA8\u0CA1", "\u092E\u0930\u093E\u0920\u0940", "\u09AC\u09BE\u0982\u09B2\u09BE"};

    // palette: Rapido yellow with black text on clean white surfaces. ACCENT is for fills (yellow, always with dark text on top);
    // ACCENT_FG is for icons and text drawn on white (dark in light mode, yellow in dark mode). Light by default.
    static int ACCENT, ACCENT_FG, ACCENT_SOFT, BG, SURFACE, LINE, TEXT, SUBTLE, OK, WARN, HERO,
            INPUT_LINE, OK_SOFT, WARN_SOFT, BAR, THUMB_OFF, TRACK_OFF;
    static final int ON_YELLOW = 0xFF1C1C1C;   // text on any yellow fill
    static final int R_CARD = 12, R_CONTROL = 12; // the only two corner radii (dp): surfaces and controls
    static boolean dark = false;

    static void applyTheme(SharedPreferences sp) {
        dark = sp.getBoolean("dark", false);
        ACCENT = 0xFFFFD22E; HERO = ACCENT;
        if (dark) {
            ACCENT_FG = 0xFFFFD22E; ACCENT_SOFT = 0xFF3A3210; BG = 0xFF121212; SURFACE = 0xFF1E1E1E; LINE = 0xFF2E2E2E;
            TEXT = 0xFFF5F5F5; SUBTLE = 0xFFD0D0D0; OK = 0xFF3DD68C; WARN = 0xFFFF6B63;
            INPUT_LINE = 0xFF4A4A4A; OK_SOFT = 0xFF173A2A; WARN_SOFT = 0xFF45201E; BAR = 0xFF5C4F14;
            THUMB_OFF = 0xFFAEB7C8; TRACK_OFF = 0xFF444444;
        } else {
            ACCENT_FG = 0xFF1C1C1C; ACCENT_SOFT = 0xFFFFF4C2; BG = 0xFFFAFAFA; SURFACE = Color.WHITE; LINE = 0xFFEDEDED;
            TEXT = 0xFF1C1C1C; SUBTLE = 0xFF4A4A4A; OK = 0xFF1E8E4E; WARN = 0xFFB3261E;
            INPUT_LINE = 0xFFCFCFCF; OK_SOFT = 0xFFE3F4EA; WARN_SOFT = 0xFFFCE8E6; BAR = 0xFFFFE680;
            THUMB_OFF = Color.WHITE; TRACK_OFF = 0xFFCFCFCF;
        }
        if (sp.getBoolean("hc", false)) { // high contrast: secondary text as strong as the main text, stronger outlines
            SUBTLE = TEXT; LINE = dark ? 0xFF8A94A8 : 0xFF4B5563; INPUT_LINE = dark ? 0xFFAEB7C8 : 0xFF1F2937;
        }
    }

    SharedPreferences sp;
    FrameLayout content;
    LinearLayout nav, bottom;
    int tab = 0, step = 0, period = 0; // current tab, onboarding step, money period (0 today, 1 week, 2 month)

    // =====================================================================
    // model
    // =====================================================================
    static String appName(String pkg) {
        for (String[] a : APPS) if (a[1].contains(pkg)) return a[0];
        return "Driver app";
    }

    static double pref(SharedPreferences sp, String k, double def) { return Engine.pref(sp, k, def); }

    /** Whole numbers without decimals, otherwise one decimal. */
    static String n(double v) { return Engine.n(v); }

    // Distance unit for the filters and for display: kilometers (default) or meters. Everything is stored in km.
    static boolean meters(SharedPreferences sp) { return Engine.meters(sp); }
    static String unitName(SharedPreferences sp) { return meters(sp) ? "m" : "km"; }
    static double toUi(SharedPreferences sp, double km) { return meters(sp) ? km * 1000 : km; }
    static double fromUi(SharedPreferences sp, double v) { return meters(sp) ? v / 1000 : v; }

    /** At most dp decimals, no trailing zeros. */
    static String num(double v, int dp) { return Engine.num(v, dp); }
    static String n2(double v) { return num(v, 2); }
    static String n4(double v) { return num(v, 4); }
    static String fmtDist(SharedPreferences sp, double km) { return Engine.fmtDist(sp, km); }
    static double parse(EditText e) { try { return Double.parseDouble(e.getText().toString()); } catch (Exception ex) { return 0; } }

    void saveBasic(EditText[] f) { // fare, pickup limit, drop limit, earnings per km
        sp.edit().putString("fare", f[0].getText().toString())
            .putString("dist", n4(fromUi(sp, parse(f[1])))).putString("dropmax", n4(fromUi(sp, parse(f[2]))))
            .putString("perkm", f[3].getText().toString()).apply();
    }

    /** Earnings per km over the whole trip (pickup + drop); matches the Rapido chip. NaN if unknown. */
    static double perKm(double fare, Double pickup, Double drop) { return Engine.perKm(fare, pickup, drop); }

    static final String[] TYPES = Engine.TYPES;
    static final String[] VNAMES = {"Bike / Scooty", "Auto", "Car"};
    static final double[] DEF_MILEAGE = Engine.DEF_MILEAGE; // km per litre
    static final Pattern BIKE = Pattern.compile("\\b(bike|scooty|scooter|moto)\\b");
    static final Pattern AUTO = Pattern.compile("\\bauto\\b");
    static final Pattern CAR = Pattern.compile("\\b(cab|car|sedan|suv|taxi|mini|prime)\\b");

    /** Fuel cost per km for a ride type = fuel price / mileage. */
    static double costPerKm(SharedPreferences sp, String type) { return Engine.costPerKm(sp, type); }

    /** Ride type from the offer screen text; falls back to the user's own vehicle. */
    /** The last screen the service read, with names, addresses and numbers removed (safe to send for support). */
    String redacted(SharedPreferences sp) {
        try {
            Profile p = Profile.cur;
            if (p.fare == null) {
                try (java.io.InputStream in = getAssets().open("apps.txt")) {
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    for (int n; (n = in.read(buf)) > 0; ) bo.write(buf, 0, n);
                    p = Profile.parse(bo.toString("UTF-8"), "en").get("*");
                }
            }
            return Redact.dump(sp.getString("dump", "nothing read yet"), p);
        } catch (Exception e) { return "could not prepare the screen"; }
    }

    static String rideType(SharedPreferences sp, String screen) {
        String s = screen.toLowerCase(Locale.ROOT);
        if (BIKE.matcher(s).find()) return "Bike";
        if (AUTO.matcher(s).find()) return "Auto";
        if (CAR.matcher(s).find()) return "Car";
        return sp.getString("vehicle", "Bike");
    }

    /** Target earnings per km for a ride type. */
    static double targetFor(SharedPreferences sp, String type) { return Engine.targetFor(sp, type); }

    /** 2 = worth it, 1 = average, 0 = low, relative to the user's target. */
    static int verdict(double perKm, double target) { return Engine.verdict(perKm, target); }

    static class Ride {
        long t; String app, type; double fare; Double pickup, drop;
        int mins = -1; double bonus; String status = "", pickupAddr = "", dropAddr = "";
        double km() { return (pickup == null ? 0 : pickup) + (drop == null ? 0 : drop); }
        double perKm() { return MainActivity.perKm(fare, pickup, drop); }
        /** A ride is "ongoing" from the accept until the driver closes it, for at most three hours. */
        boolean ongoing() { return "ongoing".equals(status) && System.currentTimeMillis() - t < 3L * 3600 * 1000; }
        boolean cancelled() { return "cancelled".equals(status); }
        String state() { return cancelled() ? "Cancelled" : ongoing() ? "Ongoing" : "Completed"; }
    }

    // history: one record per line, newest first, capped at 1000 (fields: see addRide)
    static String clean(String s) { return s == null ? "" : s.replace('|', ' ').replace('\n', ' ').replace('\r', ' ').trim(); }

    /** Saves an accepted ride with everything shown on its card, newest first: "time|app|fare|pickup|drop|type|mins|bonus|status|pickupAddr|dropAddr". */
    static void addRide(SharedPreferences sp, String pkg, AcceptService.Card c) {
        String rec = System.currentTimeMillis() + "|" + appName(pkg) + "|" + c.fare + "|"
            + (c.pickup == null ? "" : c.pickup) + "|" + (c.drop == null ? "" : c.drop) + "|" + c.type + "|"
            + (c.mins >= 0 ? String.valueOf(c.mins) : "") + "|" + (c.bonus > 0 ? String.valueOf(c.bonus) : "") + "|ongoing|"
            + clean(c.pickupAddr) + "|" + clean(c.dropAddr);
        String[] old = sp.getString("hist", "").split("\n");
        StringBuilder sb = new StringBuilder(rec);
        for (int i = 0; i < Math.min(old.length, 999); i++) if (!old[i].isEmpty()) sb.append('\n').append(old[i]);
        sp.edit().putString("hist", sb.toString()).apply();
    }

    /** Changes one ride's status ("ongoing", "completed", "cancelled"); a null status deletes the ride. */
    static void setRideStatus(SharedPreferences sp, long t, String status) {
        StringBuilder sb = new StringBuilder();
        for (String ln : sp.getString("hist", "").split("\n")) {
            if (ln.isEmpty()) continue;
            if (ln.startsWith(t + "|")) {
                if (status == null) continue;
                String[] f = ln.split("\\|", -1), g = new String[Math.max(f.length, 11)];
                for (int i = 0; i < g.length; i++) g[i] = i < f.length ? f[i] : "";
                g[8] = status;
                ln = android.text.TextUtils.join("|", g);
            }
            if (sb.length() > 0) sb.append('\n');
            sb.append(ln);
        }
        sp.edit().putString("hist", sb.toString()).apply();
    }

    /** Rides that count towards earnings and limits (cancelled rides are left out). */
    static List<Ride> parseRides(SharedPreferences sp) {
        List<Ride> out = new ArrayList<>();
        for (Ride x : parseAllRides(sp)) if (!x.cancelled()) out.add(x);
        return out;
    }

    /** Every saved ride, newest first, including cancelled ones. */
    static List<Ride> parseAllRides(SharedPreferences sp) {
        List<Ride> out = new ArrayList<>();
        for (String row : sp.getString("hist", "").split("\n")) {
            String[] r = row.split("\\|", -1);
            if (r.length < 5) continue; // ignore records from older builds
            try {
                Ride x = new Ride();
                x.t = Long.parseLong(r[0]); x.app = r[1]; x.fare = Double.parseDouble(r[2]);
                x.type = r.length > 5 && !r[5].isEmpty() ? r[5] : "Bike";
                x.pickup = r[3].isEmpty() ? null : Double.valueOf(r[3]);
                x.drop = r[4].isEmpty() ? null : Double.valueOf(r[4]);
                if (r.length > 6 && !r[6].isEmpty()) x.mins = Integer.parseInt(r[6]);
                if (r.length > 7 && !r[7].isEmpty()) x.bonus = Double.parseDouble(r[7]);
                if (r.length > 8) x.status = r[8];
                if (r.length > 9) x.pickupAddr = r[9];
                if (r.length > 10) x.dropAddr = r[10];
                out.add(x);
            } catch (Exception e) { /* skip bad record */ }
        }
        return out;
    }

    // skipped rides: one per line "time|reason|fare", newest first, capped at 30
    static void addSkip(SharedPreferences sp, String reason, double fare) {
        String rec = System.currentTimeMillis() + "|" + reason.replace('|', ' ').replace('\n', ' ') + "|" + fare;
        String[] old = sp.getString("skips", "").split("\n");
        StringBuilder sb = new StringBuilder(rec);
        for (int i = 0; i < Math.min(old.length, 299); i++) if (!old[i].isEmpty()) sb.append('\n').append(old[i]);
        sp.edit().putString("skips", sb.toString()).apply();
    }

    // money entries: one per line "time|category|amount|note", newest first, capped at 300
    static final String[] CATS = {"Income - manual ride", "Income - tip or bonus", "Maintenance",
        "Parking & toll", "Fine", "Phone & data", "Food", "Other"};

    static class Entry {
        long t; String cat, note; double amt;
        boolean income() { return cat.startsWith("Income"); }
    }

    static List<Entry> parseEntries(SharedPreferences sp) {
        List<Entry> out = new ArrayList<>();
        for (String row : sp.getString("exp", "").split("\n")) {
            String[] r = row.split("\\|", 4);
            if (r.length < 3) continue;
            try {
                Entry e = new Entry();
                e.t = Long.parseLong(r[0]); e.cat = r[1]; e.amt = Double.parseDouble(r[2]); e.note = r.length > 3 ? r[3] : "";
                out.add(e);
            } catch (Exception ex) { /* skip bad record */ }
        }
        return out;
    }

    void saveEntries(List<Entry> es) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(es.size(), 300); i++) {
            Entry e = es.get(i);
            if (i > 0) sb.append('\n');
            sb.append(e.t).append('|').append(e.cat).append('|').append(e.amt).append('|').append(e.note);
        }
        sp.edit().putString("exp", sb.toString()).apply();
    }

    static long midnight() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    /** End-of-day summary text, or null if nothing happened today. */
    static String dailySummary(SharedPreferences sp) {
        long start = midnight();
        double fare = 0, fuel = 0, income = 0, expenses = 0; int n = 0;
        double[] hour = new double[24];
        Calendar c = Calendar.getInstance();
        for (Ride x : parseRides(sp)) {
            if (x.t < start) continue;
            n++; fare += x.fare; fuel += costPerKm(sp, x.type) * x.km();
            c.setTimeInMillis(x.t); hour[c.get(Calendar.HOUR_OF_DAY)] += x.fare;
        }
        for (Entry e : parseEntries(sp)) {
            if (e.t < start) continue;
            if (e.income()) income += e.amt; else expenses += e.amt;
        }
        if (n == 0 && income == 0 && expenses == 0) return null;
        double profit = fare + income - fuel - expenses - pref(sp, "fixed", 0) / 30;
        int best = 0;
        for (int i = 1; i < 24; i++) if (hour[i] > hour[best]) best = i;
        String s = n + " " + I18n.t(sp, n == 1 ? "ride" : "rides") + "  ·  ₹" + Math.round(fare + income) + " " + I18n.t(sp, "earned")
            + "  ·  ₹" + Math.round(profit) + " " + I18n.t(sp, profit >= 0 ? "profit" : "loss");
        if (hour[best] > 0) s += "  ·  " + I18n.t(sp, "best hour") + " " + (best % 12 == 0 ? 12 : best % 12) + (best < 12 ? " AM" : " PM");
        return s;
    }

    // =====================================================================
    // notifications and scheduling
    // =====================================================================
    static Notification.Builder noteBuilder(Context c) {
        if (Build.VERSION.SDK_INT >= 26) {
            ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE))
                .createNotificationChannel(new NotificationChannel("vamsify", "Vamsify", NotificationManager.IMPORTANCE_LOW));
            return new Notification.Builder(c, "vamsify");
        }
        return new Notification.Builder(c);
    }

    /** Schedules (or cancels) the daily 9 PM summary. Alarms are cleared on reboot, so this runs whenever the app or service starts. */
    static void scheduleSummary(Context c) {
        SharedPreferences sp = c.getSharedPreferences(PREFS, MODE_PRIVATE);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = PendingIntent.getBroadcast(c, 7, new Intent(c, SummaryReceiver.class),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        if (!sp.getBoolean("summary", true)) { am.cancel(pi); return; }
        Calendar t = Calendar.getInstance();
        t.set(Calendar.HOUR_OF_DAY, 21); t.set(Calendar.MINUTE, 0); t.set(Calendar.SECOND, 0);
        if (t.before(Calendar.getInstance())) t.add(Calendar.DAY_OF_MONTH, 1);
        am.setInexactRepeating(AlarmManager.RTC, t.getTimeInMillis(), AlarmManager.INTERVAL_DAY, pi);
    }

    void askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
    }

    // =====================================================================
    // view helpers
    // =====================================================================
    String L(String s) { return I18n.t(sp, s); }
    String F(String template, Object... a) { return String.format(Locale.US, L(template), a); }
    static final float[] TEXT_SCALES = {1f, 1.15f, 1.3f, 1.5f};
    float scale() {
        int i = sp.contains("text_scale") ? PrefsGuard.getInt(sp, "text_scale", 0) : (sp.getBoolean("large", false) ? 1 : 0);
        return TEXT_SCALES[Math.max(0, Math.min(3, i))];
    }
    float taps() { return sp.getBoolean("big_taps", false) ? 1.25f : 1f; }

    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    GradientDrawable shape(int fill, int radiusDp, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill); g.setCornerRadius(dp(radiusDp));
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    /** Primary buttons: flat brand yellow with dark text, readable in both themes. */
    GradientDrawable primaryShape() { return shape(ACCENT, R_CONTROL, 0); }

    TextView tv(String s, int size, int color, String family) {
        TextView t = new TextView(this);
        t.setText(L(s)); t.setTextSize(size * scale()); t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif-medium".equals(family) ? "sans-serif" : "sans-serif-medium",
            "sans-serif-medium".equals(family) ? Typeface.BOLD : Typeface.NORMAL));
        return t;
    }

    TextView label(ViewGroup p, String s, int size, int color, String family, int top) {
        TextView t = tv(s, size, color, family);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(top);
        p.addView(t, lp);
        return t;
    }

    LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    LinearLayout col() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        return c;
    }

    LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, -2, 1); }

    FrameLayout badge(int res, int bg, int fg, int size, int stroke) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(shape(bg, size <= 32 ? 8 : R_CONTROL, stroke)); // flat rounded square
        ImageView i = new ImageView(this);
        i.setImageResource(res); i.setColorFilter(fg);
        i.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        f.addView(i, new FrameLayout.LayoutParams(dp(size / 2), dp(size / 2), Gravity.CENTER));
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return f;
    }

    LinearLayout card(ViewGroup root, int top) {
        LinearLayout c = col();
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        c.setBackground(shape(SURFACE, R_CARD, LINE)); // flat white surface, hairline border, no shadow
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(top);
        root.addView(c, lp);
        return c;
    }

    LinearLayout newPage() {
        content.removeAllViews();
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        LinearLayout root = col();
        root.setPadding(dp(16), dp(16), dp(16), dp(20));
        sv.addView(root);
        content.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        sv.setAlpha(0f); sv.setTranslationY(dp(10)); sv.animate().alpha(1f).translationY(0f).setDuration(180).start();
        return root;
    }

    /** Section title with an optional plain text action on the right (48dp tall touch target). */
    void section(LinearLayout root, String title, String action, Runnable onAction) {
        LinearLayout r = row();
        r.addView(tv(title, 16, TEXT, "sans-serif-medium"), weight());
        if (action != null) {
            TextView a = tv(action, 14, ACCENT_FG, "sans-serif-medium");
            a.setPaintFlags(a.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
            a.setGravity(Gravity.CENTER_VERTICAL);
            a.setMinHeight(dp(48));
            a.setMinWidth(dp(48));
            a.setOnClickListener(v -> onAction.run());
            r.addView(a);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12); lp.bottomMargin = dp(2);
        root.addView(r, lp);
    }

    static int vehicleIcon(String type) {
        return "Bike".equals(type) ? R.drawable.ic_bike : "Auto".equals(type) ? R.drawable.ic_auto : R.drawable.ic_car;
    }

    TextView chip(int v) {
        int[] fg = dark ? new int[]{0xFFFF8A80, 0xFFFFD54F, 0xFF5BD68A} : new int[]{0xFFB3261E, 0xFF8A5A00, 0xFF1E8E4E};
        int[] bg = dark ? new int[]{0x33EF5350, 0x33FFC107, 0x332EAD5B} : new int[]{0xFFFCE8E6, 0xFFFFF1D6, 0xFFE3F4EA};
        String[] name = {"Low", "Average", "Worth it"};
        TextView t = tv(name[v], 12, fg[v], "sans-serif-medium");
        t.setPadding(dp(10), dp(4), dp(10), dp(4));
        t.setBackground(shape(bg[v], 12, 0));
        return t;
    }

    Switch toggle(boolean checked) {
        Switch s = new Switch(this);
        int[][] st = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(st, new int[]{ACCENT, THUMB_OFF}));
        s.setTrackTintList(new ColorStateList(st, new int[]{(ACCENT & 0x00FFFFFF) | 0x66000000, TRACK_OFF}));
        s.setChecked(checked);
        return s;
    }

    CheckBox check(String text, boolean checked) {
        CheckBox c = new CheckBox(this);
        c.setText(L(text)); c.setChecked(checked); c.setTextSize(16 * scale()); c.setTextColor(TEXT);
        c.setButtonTintList(ColorStateList.valueOf(ACCENT_FG));
        c.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return c;
    }

    EditText field(LinearLayout p, String name, String help, String val, int type, int top) {
        TextView fieldLabel = label(p, name, 14, TEXT, "sans-serif-medium", top);
        EditText e = new EditText(this);
        e.setId(View.generateViewId());
        fieldLabel.setLabelFor(e.getId());
        e.setInputType(type); e.setText(val); e.setSingleLine(true);
        e.setTextColor(TEXT); e.setTextSize(16 * scale());
        e.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        e.setBackground(shape(dark ? BG : 0xFFF6F6F6, R_CONTROL, INPUT_LINE));
        e.setPadding(dp(12), 0, dp(12), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(Math.round(48 * scale() * taps())));
        lp.topMargin = dp(8);
        p.addView(e, lp);
        label(p, help, 13, SUBTLE, "sans-serif", 4);
        return e;
    }

    Button button(LinearLayout p, String s, boolean primary, int top) {
        Button b = new Button(this);
        b.setText(L(s)); b.setAllCaps(false); b.setTextSize(15 * scale());
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        b.setTextColor(primary ? ON_YELLOW : ACCENT_FG);
        android.graphics.drawable.Drawable face = primary ? primaryShape() : shape(SURFACE, R_CONTROL, INPUT_LINE);
        b.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x22000000), face, shape(Color.WHITE, R_CONTROL, 0)));
        b.setStateListAnimator(null);
        b.setElevation(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(Math.round(50 * scale() * taps())));
        lp.topMargin = dp(top);
        p.addView(b, lp);
        return b;
    }

    /** Segmented control. sel = -1 for none selected. Repaints itself; pick is called on every tap. */
    void segmented(LinearLayout parent, String[] names, int sel, int top, java.util.function.IntConsumer pick) {
        LinearLayout seg = row();
        TextView[] o = new TextView[names.length];
        int[] cur = {sel};
        Runnable paint = () -> {
            for (int i = 0; i < o.length; i++) {
                boolean s = i == cur[0];
                o[i].setBackground(shape(s ? ACCENT : SURFACE, R_CONTROL, s ? 0 : INPUT_LINE));
                o[i].setTextColor(s ? ON_YELLOW : TEXT);
                o[i].setContentDescription(L(names[i]) + (s ? ", " + L("selected") : ""));
            }
        };
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            o[i] = tv(names[i], 14, TEXT, "sans-serif-medium");
            o[i].setGravity(Gravity.CENTER);
            o[i].setPadding(dp(4), dp(11), dp(4), dp(11));
            o[i].setOnClickListener(v -> { cur[0] = idx; paint.run(); pick.accept(idx); });
            LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) ol.leftMargin = dp(8);
            seg.addView(o[i], ol);
        }
        paint.run();
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2);
        sl.topMargin = dp(top);
        parent.addView(seg, sl);
    }

    void divider(LinearLayout box, int top) {
        View d = new View(this);
        d.setBackgroundColor(LINE);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, dp(1));
        dl.topMargin = dp(top);
        box.addView(d, dl);
    }

    CheckBox[] appChecks(LinearLayout parent) {
        String saved = sp.getString("pkgs", DEFAULT_PKGS);
        CheckBox[] boxes = new CheckBox[APPS.length];
        for (int i = 0; i < APPS.length; i++) {
            boxes[i] = check(APPS[i][0], saved.contains(APPS[i][1].split(",")[0]));
            parent.addView(boxes[i]);
        }
        return boxes;
    }

    String pkgsFrom(CheckBox[] boxes) {
        StringBuilder p = new StringBuilder();
        for (int i = 0; i < APPS.length; i++) if (boxes[i].isChecked()) p.append(APPS[i][1]).append(',');
        return p.toString();
    }

    // =====================================================================
    // ride list, weekly summary, export
    // =====================================================================
    void rideList(LinearLayout box, int max) {
        List<Ride> rs = parseAllRides(sp);
        if (rs.isEmpty()) {
            LinearLayout e = col();
            e.setGravity(Gravity.CENTER_HORIZONTAL);
            e.setPadding(0, dp(12), 0, dp(12));
            e.addView(badge(R.drawable.ic_history, ACCENT_SOFT, ACCENT_FG, 56, 0));
            label(e, "No rides accepted yet", 16, TEXT, "sans-serif-medium", 12).setGravity(Gravity.CENTER);
            label(e, "Accepted rides appear here with your earnings and a worth-it rating.", 13, SUBTLE, "sans-serif", 4).setGravity(Gravity.CENTER);
            box.addView(e);
            return;
        }
        SimpleDateFormat f = new SimpleDateFormat("d MMM, h:mm a", Locale.getDefault());
        for (int i = 0; i < Math.min(max, rs.size()); i++) {
            Ride x = rs.get(i);
            if (i > 0) divider(box, 12);
            double pk = x.perKm(), fuel = costPerKm(sp, x.type) * x.km(), keep = x.fare - fuel;
            LinearLayout r = row();
            if (i > 0) ((LinearLayout.LayoutParams) (r.getLayoutParams() == null ? new LinearLayout.LayoutParams(-1, -2) : r.getLayoutParams())).topMargin = dp(12);
            r.addView(badge(vehicleIcon(x.type), ACCENT_SOFT, ACCENT_FG, 44, 0));
            LinearLayout c = col();
            c.setPadding(dp(12), 0, dp(8), 0);
            String money = "₹" + Math.round(x.fare);
            label(c, Double.isNaN(pk) ? money : money + "  ·  ₹" + String.format(Locale.US, "%.2f", pk) + "/km", 16, TEXT, "sans-serif-medium", 0);
            label(c, x.app + "  ·  " + L(x.type) + "  ·  " + f.format(new Date(x.t)) + (x.ongoing() || x.cancelled() ? "  ·  " + L(x.state()) : ""), 13, x.ongoing() ? ACCENT_FG : x.cancelled() ? WARN : SUBTLE, "sans-serif", 2);
            if (!Double.isNaN(pk)) label(c, fmtDist(sp, x.km()) + "  ·  " + L("fuel") + " ₹" + Math.round(fuel)
                + "  ·  " + L("you keep") + " ₹" + Math.round(keep), 13, SUBTLE, "sans-serif", 0);
            r.addView(c, weight());
            if (!Double.isNaN(pk)) r.addView(chip(verdict(pk, targetFor(sp, x.type))));
            final long rideT = x.t;
            r.setOnClickListener(v -> openRide(rideT));
            r.setContentDescription(L("Ride details") + ", ₹" + Math.round(x.fare) + ", " + x.app);
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
            rl.topMargin = dp(i > 0 ? 12 : 0);
            box.addView(r, rl);
        }
    }

    class WeekChart extends View {
        final double[] v; final String[] d;
        final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        WeekChart(double[] v, String[] d) { super(MainActivity.this); this.v = v; this.d = d; }
        @Override protected void onDraw(android.graphics.Canvas c) {
            double max = 1;
            for (double x : v) max = Math.max(max, x);
            float w = getWidth(), h = getHeight(), slot = w / v.length, bw = slot * 0.5f, foot = dp(20);
            p.setTextAlign(android.graphics.Paint.Align.CENTER);
            p.setTextSize(dp(11));
            p.setTypeface(Typeface.DEFAULT_BOLD);
            for (int i = 0; i < v.length; i++) {
                float bh = (float) ((h - foot - dp(18)) * v[i] / max), x = slot * i + (slot - bw) / 2, top = h - foot - bh;
                p.setColor(i == v.length - 1 ? ACCENT : BAR);
                c.drawRoundRect(x, top, x + bw, h - foot, dp(4), dp(4), p);
                p.setColor(SUBTLE);
                c.drawText(d[i], slot * i + slot / 2, h - dp(4), p);
                if (v[i] > 0) c.drawText("₹" + Math.round(v[i]), slot * i + slot / 2, top - dp(4), p);
            }
        }
    }

    void weekCard(LinearLayout root, List<Ride> rs) {
        long day = 24L * 3600 * 1000, start = midnight() - 6 * day;
        double[] v = new double[7]; String[] d = new String[7];
        SimpleDateFormat df = new SimpleDateFormat("EEE", Locale.getDefault());
        for (int i = 0; i < 7; i++) d[i] = df.format(new Date(start + i * day + day / 2));
        double fare = 0, km = 0; int cnt = 0;
        for (Ride x : rs) {
            if (x.t < start) continue;
            v[Math.min(6, (int) ((x.t - start) / day))] += x.fare;
            cnt++; fare += x.fare; km += x.km();
        }
        int best = 0;
        for (int i = 1; i < 7; i++) if (v[i] > v[best]) best = i;

        LinearLayout c = card(root, 12);
        label(c, "Last 7 days", 14, TEXT, "sans-serif-medium", 0);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, dp(150));
        cl.topMargin = dp(8);
        c.addView(new WeekChart(v, d), cl);
        LinearLayout stats = row();
        String[][] st = {{"₹" + Math.round(fare), "Earned"}, {String.valueOf(cnt), "Rides"},
            {km > 0 ? fmtDist(sp, km) : "\u2013", "Total km"}};
        for (String[] s : st) {
            LinearLayout k = col();
            label(k, s[0], 18, TEXT, "sans-serif-medium", 0);
            label(k, s[1], 12, SUBTLE, "sans-serif", 0);
            stats.addView(k, weight());
        }
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2);
        sl.topMargin = dp(12);
        c.addView(stats, sl);
        if (v[best] > 0) label(c, L("Best day") + ": " + d[best] + "  ·  ₹" + Math.round(v[best]), 13, SUBTLE, "sans-serif", 10);
    }

    void exportCsv(List<Ride> rs) {
        StringBuilder sb = new StringBuilder("date,app,type,fare,pickup_km,drop_km,earn_per_km\n");
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
        for (Ride x : rs) {
            double pk = x.perKm();
            sb.append(f.format(new Date(x.t))).append(',').append(x.app).append(',').append(x.type).append(',')
              .append(Math.round(x.fare)).append(',').append(x.pickup == null ? "" : x.pickup).append(',')
              .append(x.drop == null ? "" : x.drop).append(',')
              .append(Double.isNaN(pk) ? "" : String.format(Locale.US, "%.2f", pk)).append('\n');
        }
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "Vamsify ride history").putExtra(Intent.EXTRA_TEXT, sb.toString());
        startActivity(Intent.createChooser(i, L("Export as CSV")));
    }

    // =====================================================================
    // money: earnings, expenses, profit / loss
    // =====================================================================
    String signed(double v) { return (v < 0 ? "−₹" : "₹") + Math.abs(Math.round(v)); }

    void moneyRow(LinearLayout box, String name, String sub, double value, boolean bold, int top) {
        LinearLayout r = row();
        LinearLayout l = col();
        label(l, name, bold ? 16 : 15, TEXT, bold ? "sans-serif-medium" : "sans-serif", 0);
        if (sub != null) label(l, sub, 12, SUBTLE, "sans-serif", 0);
        r.addView(l, weight());
        r.addView(tv(signed(value), bold ? 18 : 15, Math.round(value) == 0 ? SUBTLE : value > 0 ? OK : WARN, "sans-serif-medium"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(top);
        box.addView(r, lp);
    }

    void money() {
        LinearLayout root = newPage();
        label(root, "Earnings", 22, TEXT, "sans-serif-medium", 0);
        label(root, "Earnings, expenses and profit.", 13, SUBTLE, "sans-serif", 2);
        segmented(root, new String[]{"Today", "7 days", "This month"}, period, 12, i -> { period = i; money(); });

        long day = 24L * 3600 * 1000, start; int days;
        if (period == 0) { start = midnight(); days = 1; }
        else if (period == 1) { start = midnight() - 6 * day; days = 7; }
        else {
            Calendar m = Calendar.getInstance();
            days = m.get(Calendar.DAY_OF_MONTH);
            m.set(Calendar.DAY_OF_MONTH, 1); m.set(Calendar.HOUR_OF_DAY, 0); m.set(Calendar.MINUTE, 0); m.set(Calendar.SECOND, 0); m.set(Calendar.MILLISECOND, 0);
            start = m.getTimeInMillis();
        }

        double rideEarn = 0, fuel = 0, km = 0; int cnt = 0;
        Map<String, double[]> byType = new LinkedHashMap<>(), byApp = new LinkedHashMap<>();
        for (Ride x : parseRides(sp)) {
            if (x.t < start) continue;
            double f = costPerKm(sp, x.type) * x.km();
            cnt++; rideEarn += x.fare; fuel += f; km += x.km();
            for (int pass = 0; pass < 2; pass++) {
                Map<String, double[]> mp = pass == 0 ? byType : byApp;
                String k = pass == 0 ? x.type : x.app;
                double[] a = mp.get(k);
                if (a == null) { a = new double[3]; mp.put(k, a); }
                a[0]++; a[1] += x.fare; a[2] += f;
            }
        }
        double income = 0, expenses = 0;
        List<Entry> inPeriod = new ArrayList<>();
        for (Entry e : parseEntries(sp)) {
            if (e.t < start) continue;
            inPeriod.add(e);
            if (e.income()) income += e.amt; else expenses += e.amt;
        }
        double fixed = pref(sp, "fixed", 0) / 30 * days;
        double earn = rideEarn + income, costs = fuel + expenses + fixed, net = earn - costs;

        // hero: net profit or loss
        LinearLayout hero = card(root, 12);
        hero.addView(tv(net >= 0 ? "Net profit" : "Net loss", 14, SUBTLE, "sans-serif"));
        label(hero, signed(net), 32, net >= 0 ? OK : WARN, "sans-serif-medium", 2);
        label(hero, L("Earnings") + " ₹" + Math.round(earn) + "  −  " + L("costs") + " ₹" + Math.round(costs), 13, SUBTLE, "sans-serif", 0);

        section(root, "Breakdown", null, null);
        LinearLayout b = card(root, 0);
        moneyRow(b, "Ride earnings", cnt + " " + L(cnt == 1 ? "ride" : "rides"), rideEarn, false, 0);
        if (income > 0) moneyRow(b, "Other income", null, income, false, 12);
        moneyRow(b, "Fuel (estimated)", n(Math.rint(km * 10) / 10) + " " + L("km driven"), -fuel, false, 12);
        moneyRow(b, "Other expenses", null, -expenses, false, 12);
        if (fixed > 0) moneyRow(b, "Fixed costs", F("Monthly costs spread over %s days", days), -fixed, false, 12);
        divider(b, 14);
        moneyRow(b, net >= 0 ? "Net profit" : "Net loss", null, net, true, 12);

        insights(root);
        smart(root);

        section(root, "Per ride and per km", null, null);
        LinearLayout mc = card(root, 0);
        LinearLayout ms = row();
        String[][] st = {
            {cnt > 0 ? signed((rideEarn - fuel) / cnt) : "–", "Profit per ride"},
            {km > 0 ? "₹" + String.format(Locale.US, "%.1f", (earn - costs) / km) : "–", "Profit per km"},
            {km > 0 ? "₹" + String.format(Locale.US, "%.1f", costs / km) : "–", "Cost per km"}};
        for (String[] s : st) {
            LinearLayout k = col();
            label(k, s[0], 18, TEXT, "sans-serif-medium", 0);
            label(k, s[1], 12, SUBTLE, "sans-serif", 0);
            ms.addView(k, weight());
        }
        mc.addView(ms);
        label(mc, net >= 0 ? F("You are ₹%s above break-even.", Math.round(net)) : F("You need ₹%s more to break even.", Math.round(-net)), 13, SUBTLE, "sans-serif", 12);

        for (int pass = 0; pass < 2; pass++) {
            Map<String, double[]> mp = pass == 0 ? byType : byApp;
            if (mp.isEmpty()) continue;
            section(root, pass == 0 ? "By vehicle" : "By app", null, null);
            LinearLayout c = card(root, 0);
            boolean first = true;
            for (Map.Entry<String, double[]> en : mp.entrySet()) {
                double[] a = en.getValue();
                if (!first) divider(c, 12);
                moneyRow(c, L(en.getKey()), (long) a[0] + " " + L(a[0] == 1 ? "ride" : "rides") + "  ·  " + L("earned") + " ₹" + Math.round(a[1])
                    + "  ·  " + L("fuel") + " ₹" + Math.round(a[2]), a[1] - a[2], false, first ? 0 : 12);
                first = false;
            }
        }

        section(root, "Expenses & income", "Add", this::addEntryDialog);
        LinearLayout ec = card(root, 0);
        if (inPeriod.isEmpty())
            label(ec, "Nothing added for this period. Fuel is calculated automatically; add maintenance, tolls, fines or extra income here.", 13, SUBTLE, "sans-serif", 0);
        SimpleDateFormat f = new SimpleDateFormat("d MMM, h:mm a", Locale.getDefault());
        for (int i = 0; i < Math.min(inPeriod.size(), 20); i++) {
            Entry e = inPeriod.get(i);
            if (i > 0) divider(ec, 12);
            moneyRow(ec, L(e.cat), (e.note.isEmpty() ? "" : e.note + "  ·  ") + f.format(new Date(e.t)), e.income() ? e.amt : -e.amt, false, i > 0 ? 12 : 0);
            ec.getChildAt(ec.getChildCount() - 1).setOnClickListener(v -> new AlertDialog.Builder(this).setMessage(L("Delete this entry?"))
                .setNegativeButton(L("Cancel"), null)
                .setPositiveButton(L("Delete"), (d, w) -> {
                    List<Entry> all = parseEntries(sp);
                    for (int k = 0; k < all.size(); k++) if (all.get(k).t == e.t && all.get(k).amt == e.amt) { all.remove(k); break; }
                    saveEntries(all); money();
                }).show());
        }
    }

    void addEntryDialog() {
        LinearLayout box = col();
        box.setPadding(dp(20), dp(16), dp(20), 0);
        label(box, "Type", 14, TEXT, "sans-serif-medium", 0);
        Spinner cat = new Spinner(this);
        String[] shown = new String[CATS.length];
        for (int i = 0; i < CATS.length; i++) shown[i] = L(CATS[i]);
        cat.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, shown));
        box.addView(cat);
        int num = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL;
        EditText amt = field(box, "Amount (₹)", "Enter the amount.", "", num, 16);
        EditText note = field(box, "Note (optional)", "For example: chain and oil change.", "", InputType.TYPE_CLASS_TEXT, 16);
        new AlertDialog.Builder(this).setTitle(L("Add entry")).setView(box)
            .setNegativeButton(L("Cancel"), null)
            .setPositiveButton(L("Save"), (d, w) -> {
                double a;
                try { a = Double.parseDouble(amt.getText().toString()); } catch (Exception ex) { return; }
                if (a <= 0) return;
                Entry e = new Entry();
                e.t = System.currentTimeMillis(); e.cat = CATS[cat.getSelectedItemPosition()]; e.amt = a;
                e.note = note.getText().toString().replace('|', ' ').replace('\n', ' ');
                List<Entry> all = parseEntries(sp);
                all.add(0, e);
                saveEntries(all);
                money();
            }).show();
    }

    // =====================================================================
    // screens
    // =====================================================================
    void show(int t) {
        tab = t;
        bottom.setVisibility(View.VISIBLE);
        for (int i = 0; i < nav.getChildCount(); i++) {
            LinearLayout item = (LinearLayout) nav.getChildAt(i);
            int c = i == t ? ON_YELLOW : SUBTLE;
            item.setBackground(i == t ? shape(ACCENT, R_CONTROL, 0) : null);
            ((ImageView) item.getChildAt(0)).setColorFilter(c);
            ((TextView) item.getChildAt(1)).setTextColor(c);
        }
        if (t == 0) home(); else if (t == 1) history(); else if (t == 2) money(); else settings();
    }

    // ---------- first-run setup ----------
    static {
        I18n.a("Choose your language", "अपनी भाषा चुनें", "మీ భాషను ఎంచుకోండి");
        I18n.a("Know which rides are worth it. Accept the right ones automatically.", "जानें कौन सी राइड फायदेमंद है। सही राइड अपने आप स्वीकार करें।", "ఏ రైడ్‌లు లాభదాయకమో తెలుసుకోండి. సరైనవాటిని ఆటోమేటిక్‌గా అంగీకరించండి.");
        I18n.a("Continue", "जारी रखें", "కొనసాగించండి");
        I18n.a("Back", "वापस", "వెనుకకు");
        I18n.a("Get started", "शुरू करें", "ప్రారంభించండి");
        I18n.a("Step %s of %s", "चरण %s / %s", "దశ %s / %s");
        I18n.a("Your vehicle", "आपका वाहन", "మీ వాహనం");
        I18n.a("We use this to estimate fuel cost and profit on every ride.", "हम इसका उपयोग हर राइड पर ईंधन खर्च और मुनाफा आंकने में करते हैं।", "ప్రతి రైడ్‌పై ఇంధన ఖర్చు, లాభం అంచనా వేయడానికి దీన్ని వాడతాం.");
        I18n.a("%s km per litre", "%s किमी प्रति लीटर", "లీటరుకు %s కిమీ");
        I18n.a("Enable accessibility", "एक्सेसिबिलिटी चालू करें", "యాక్సెసిబిలిటీని ఆన్ చేయండి");
        I18n.a("Vamsify reads ride requests on screen to rate them and, if you choose, accept them. Nothing leaves your phone.", "Vamsify स्क्रीन पर राइड रिक्वेस्ट पढ़कर उन्हें रेट करता है और आप चाहें तो स्वीकार भी करता है। कुछ भी आपके फ़ोन से बाहर नहीं जाता।", "Vamsify స్క్రీన్‌పై రైడ్ రిక్వెస్ట్‌లను చదివి రేట్ చేస్తుంది, మీరు కోరితే అంగీకరిస్తుంది. ఏదీ మీ ఫోన్ దాటి వెళ్లదు.");
        I18n.a("Tap the button below and open Installed apps.", "नीचे का बटन दबाएँ और इंस्टॉल्ड ऐप्स खोलें।", "క్రింది బటన్ నొక్కి ఇన్‌స్టాల్ చేసిన యాప్‌లు తెరవండి.");
        I18n.a("Choose Vamsify and switch it on.", "Vamsify चुनें और इसे चालू करें।", "Vamsify ఎంచుకుని ఆన్ చేయండి.");
        I18n.a("If it is greyed out, open App info, tap the menu at the top right and choose Allow restricted settings, then try again.", "अगर यह ग्रे है, तो ऐप इंफ़ो खोलें, ऊपर दाएँ मेनू पर टैप करें और Allow restricted settings चुनें, फिर से कोशिश करें।", "గ్రే అయితే, యాప్ ఇన్ఫో తెరిచి, పై కుడి మెనూ నొక్కి Allow restricted settings ఎంచుకుని మళ్లీ ప్రయత్నించండి.");
        I18n.a("Service is on", "सेवा चालू है", "సేవ ఆన్‌లో ఉంది");
        I18n.a("Service is not on yet", "सेवा अभी चालू नहीं है", "సేవ ఇంకా ఆన్ కాలేదు");
        I18n.a("You can also do this later from Home.", "आप यह बाद में होम से भी कर सकते हैं।", "దీన్ని తర్వాత హోమ్ నుండి కూడా చేయవచ్చు.");
    }

    static final int ONB_STEPS = 4; // language, vehicle and fuel, service, driver apps

    void logoInto(ImageView v) {
        try (java.io.InputStream in = getAssets().open("logo.png")) {
            v.setImageBitmap(android.graphics.BitmapFactory.decodeStream(in));
        } catch (java.io.IOException ex) { /* name only */ }
    }

    /** A large selectable card (radio style): title, optional subtitle, check mark on the right. */
    void choice(LinearLayout parent, int icon, String title, String sub, boolean selected, Runnable onTap) {
        LinearLayout c = row();
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable g = new GradientDrawable();
        g.setColor(selected ? ACCENT_SOFT : SURFACE);
        g.setCornerRadius(dp(14));
        g.setStroke(dp(selected ? 2 : 1), selected ? ACCENT : LINE);
        c.setBackground(g);
        if (icon != 0) { // vehicle cards carry their own icon
            FrameLayout ib = badge(icon, selected ? SURFACE : ACCENT_SOFT, ACCENT_FG, 44, 0);
            ((LinearLayout.LayoutParams) ib.getLayoutParams()).rightMargin = dp(14);
            c.addView(ib);
        }
        LinearLayout t = col();
        label(t, title, 18, TEXT, "sans-serif-medium", 0);
        if (sub != null) label(t, sub, 13, SUBTLE, "sans-serif", 2);
        c.addView(t, weight());
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.ic_check_circle);
        mark.setColorFilter(selected ? ACCENT_FG : LINE);
        c.addView(mark, new LinearLayout.LayoutParams(dp(26), dp(26)));
        c.setOnClickListener(v -> onTap.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        parent.addView(c, lp);
    }

    void numbered(LinearLayout parent, int n, String text, int top) {
        LinearLayout r = row();
        TextView num = tv(String.valueOf(n), 14, ACCENT_FG, "sans-serif-medium");
        num.setGravity(Gravity.CENTER);
        num.setBackground(shape(ACCENT_SOFT, 14, 0));
        r.addView(num, new LinearLayout.LayoutParams(dp(28), dp(28)));
        TextView t = tv(text, 15, TEXT, "sans-serif");
        t.setPadding(dp(12), 0, 0, 0);
        r.addView(t, weight());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(top);
        parent.addView(r, lp);
    }

    void onboard() {
        bottom.setVisibility(View.GONE);
        content.removeAllViews();
        int num = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL;
        LinearLayout shell = col();
        shell.setBackgroundColor(BG);

        // top bar: brand and progress
        LinearLayout top = col();
        top.setPadding(dp(20), dp(18), dp(20), dp(6));
        LinearLayout brand = row();
        ImageView mini = new ImageView(this);
        logoInto(mini);
        brand.addView(mini, new LinearLayout.LayoutParams(dp(28), dp(28)));
        TextView wordmark = tv("Vamsify", 17, TEXT, "sans-serif-medium");
        wordmark.setPadding(dp(10), 0, 0, 0);
        brand.addView(wordmark);
        top.addView(brand);
        LinearLayout bar = row();
        for (int s = 0; s < ONB_STEPS; s++) {
            View seg = new View(this);
            seg.setBackground(shape(s <= step ? ACCENT : LINE, 2, 0));
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, dp(4), 1);
            if (s > 0) sl.leftMargin = dp(6);
            bar.addView(seg, sl);
        }
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2);
        bl.topMargin = dp(16);
        top.addView(bar, bl);
        label(top, F("Step %s of %s", step + 1, ONB_STEPS), 12, SUBTLE, "sans-serif-medium", 8);
        shell.addView(top);

        // scrolling body
        ScrollView sv = new ScrollView(this);
        LinearLayout body = col();
        body.setPadding(dp(20), dp(12), dp(20), dp(24));
        sv.addView(body);
        shell.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        final Runnable[] next = new Runnable[1];
        String cta = "Continue";
        if (step == 0) {
            ImageView hero = new ImageView(this);
            logoInto(hero);
            LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(dp(92), dp(92));
            hl.gravity = Gravity.CENTER_HORIZONTAL;
            hl.topMargin = dp(8);
            body.addView(hero, hl);
            label(body, "Welcome to Vamsify", 28, TEXT, "sans-serif-medium", 20).setGravity(Gravity.CENTER);
            label(body, "Know which rides are worth it. Accept the right ones automatically.", 15, SUBTLE, "sans-serif", 8).setGravity(Gravity.CENTER);
            label(body, "Choose your language", 13, SUBTLE, "sans-serif-medium", 32);
            String cur = sp.getString("lang", "en");
            for (int i = 0; i < LANGS.length; i++) {
                final int idx = i;
                choice(body, 0, LANG_NAMES[i], null, LANGS[i].equals(cur), () -> {
                    sp.edit().putString("lang", LANGS[idx]).apply();
                    recreate(); // redraws the whole flow in the chosen language
                });
            }
            next[0] = () -> { step = 1; onboard(); };
        } else if (step == 1) {
            label(body, "Your vehicle", 26, TEXT, "sans-serif-medium", 8);
            label(body, "We use this to estimate fuel cost and profit on every ride.", 15, SUBTLE, "sans-serif", 6);
            final EditText[] fuel = new EditText[1];
            String curV = sp.getString("vehicle", "Bike");
            for (int i = 0; i < TYPES.length; i++) {
                final int idx = i;
                choice(body, vehicleIcon(TYPES[i]), L(VNAMES[i]), F("%s km per litre", n(pref(sp, "mile_" + TYPES[i], DEF_MILEAGE[i]))), TYPES[i].equals(curV), () -> {
                    if (fuel[0] != null) sp.edit().putString("petrol", fuel[0].getText().toString()).apply(); // keep what was typed
                    sp.edit().putString("vehicle", TYPES[idx]).apply();
                    onboard();
                });
            }
            fuel[0] = field(body, "Fuel price (₹ per litre)", "Current fuel price in your city.", sp.getString("petrol", "105"), num, 24);
            next[0] = () -> { sp.edit().putString("petrol", fuel[0].getText().toString()).apply(); step = 2; onboard(); };
        } else if (step == 2) {
            label(body, "Enable accessibility", 26, TEXT, "sans-serif-medium", 8);
            label(body, "Vamsify reads ride requests on screen to rate them and, if you choose, accept them. Nothing leaves your phone.", 15, SUBTLE, "sans-serif", 6);
            boolean on = AcceptService.connected;
            LinearLayout st = card(body, 20);
            LinearLayout sr = row();
            sr.addView(badge(on ? R.drawable.ic_check_circle : R.drawable.ic_error, on ? OK_SOFT : WARN_SOFT, on ? OK : WARN, 40, 0));
            LinearLayout sc = col();
            sc.setPadding(dp(12), 0, 0, 0);
            label(sc, on ? "Service is on" : "Service is not on yet", 16, TEXT, "sans-serif-medium", 0);
            if (!on) label(sc, "You can also do this later from Home.", 12, SUBTLE, "sans-serif", 0);
            sr.addView(sc, weight());
            st.addView(sr);
            LinearLayout steps = card(body, 12);
            numbered(steps, 1, L("Tap the button below and open Installed apps."), 0);
            numbered(steps, 2, L("Choose Vamsify and switch it on."), 14);
            numbered(steps, 3, L("If it is greyed out, open App info, tap the menu at the top right and choose Allow restricted settings, then try again."), 14);
            button(body, "Open Accessibility settings", false, 16).setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
            next[0] = () -> { step = 3; onboard(); };
        } else {
            label(body, "Choose your driver apps", 26, TEXT, "sans-serif-medium", 8);
            label(body, "Vamsify only works inside the apps you select.", 15, SUBTLE, "sans-serif", 6);
            LinearLayout c = card(body, 20);
            final CheckBox[] boxes = appChecks(c);
            cta = "Get started";
            next[0] = () -> {
                sp.edit().putString("pkgs", pkgsFrom(boxes)).putBoolean("onboarded", true).apply();
                askNotificationPermission();
                scheduleSummary(this);
                show(0);
            };
        }

        // pinned footer: primary action, and Back from step 2 on
        LinearLayout footWrap = col();
        View rule = new View(this);
        rule.setBackgroundColor(LINE);
        footWrap.addView(rule, new LinearLayout.LayoutParams(-1, dp(1)));
        LinearLayout foot = col();
        foot.setBackgroundColor(SURFACE);
        foot.setPadding(dp(20), dp(12), dp(20), dp(12));
        button(foot, cta, true, 0).setOnClickListener(v -> next[0].run());
        if (step > 0) {
            TextView back = tv("Back", 15, ACCENT_FG, "sans-serif-medium");
            back.setGravity(Gravity.CENTER);
            back.setPadding(0, dp(12), 0, dp(4));
            back.setOnClickListener(v -> { step--; onboard(); });
            foot.addView(back, new LinearLayout.LayoutParams(-1, -2));
        }
        footWrap.addView(foot);
        shell.addView(footWrap, new LinearLayout.LayoutParams(-1, -2));
        content.addView(shell, new FrameLayout.LayoutParams(-1, -1));
    }

    // ---------- home ----------
    boolean driverAppInstalled() {
        for (String[] a : APPS)
            if (sp.getString("pkgs", DEFAULT_PKGS).contains(a[1].split(",")[0]))
                for (String p : a[1].split(","))
                    try { getPackageManager().getPackageInfo(p, 0); return true; } catch (Exception e) { /* try next */ }
        return false;
    }

    void healthCard(LinearLayout p) {
        boolean svc = AcceptService.connected;
        boolean batt = ((PowerManager) getSystemService(POWER_SERVICE)).isIgnoringBatteryOptimizations(getPackageName());
        boolean app = driverAppInstalled();
        LinearLayout c = card(p, 12);
        if (Health.needsAttention(sp.getString("h_recent", ""))) { // the driver app may have changed its screen: cards are arriving without distances
            LinearLayout w = row();
            w.addView(badge(R.drawable.ic_error, WARN_SOFT, WARN, 36, 0));
            LinearLayout wt = col();
            wt.setPadding(dp(12), 0, 0, 0);
            label(wt, "Some ride details are not being read", 15, TEXT, "sans-serif-medium", 0);
            label(wt, "Recent ride cards often had no distance. The driver app may have changed. Filters that need distance may skip rides.", 12, SUBTLE, "sans-serif", 0);
            w.addView(wt, weight());
            c.addView(w);
            divider(c, 12);
        }
        if (svc && batt && app) {
            LinearLayout r = row();
            r.addView(badge(R.drawable.ic_check_circle, OK_SOFT, OK, 40, 0));
            LinearLayout t = col();
            t.setPadding(dp(12), 0, 0, 0);
            label(t, "Everything is set up", 15, TEXT, "sans-serif-medium", 0);
            label(t, "Service on, battery unrestricted, driver app found.", 12, SUBTLE, "sans-serif", 0);
            r.addView(t, weight());
            c.addView(r);
            return;
        }
        label(c, "Setup check", 16, TEXT, "sans-serif-medium", 0);
        String[][] items = {
            {"Accessibility service", svc ? "On" : "Off. Tap to turn it on."},
            {"Battery use", batt ? "Unrestricted" : "Restricted. Tap to set Unrestricted so Android doesn't stop the service."},
            {"Driver app", app ? "Installed" : "No selected driver app found on this phone."}};
        boolean[] ok = {svc, batt, app};
        for (int i = 0; i < 3; i++) {
            LinearLayout r = row();
            r.addView(badge(ok[i] ? R.drawable.ic_check_circle : R.drawable.ic_error, ok[i] ? OK_SOFT : WARN_SOFT, ok[i] ? OK : WARN, 36, 0));
            LinearLayout t = col();
            t.setPadding(dp(12), 0, 0, 0);
            label(t, items[i][0], 15, TEXT, "sans-serif-medium", 0);
            label(t, items[i][1], 12, SUBTLE, "sans-serif", 0);
            r.addView(t, weight());
            final int idx = i;
            if (!ok[i] && i < 2) r.setOnClickListener(v -> startActivity(new Intent(idx == 0
                ? Settings.ACTION_ACCESSIBILITY_SETTINGS : Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)));
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
            rl.topMargin = dp(12);
            c.addView(r, rl);
        }
    }

    String profileInfo() {
        List<String> parts = new ArrayList<>();
        if (pref(sp, "fare", 0) > 0) parts.add(F("Min fare ₹%s", n(pref(sp, "fare", 0))));
        if (pref(sp, "dist", 0) > 0) parts.add(F("Pickup up to %s", fmtDist(sp, pref(sp, "dist", 0))));
        if (pref(sp, "dropmax", 0) > 0) parts.add(F("Drop up to %s", fmtDist(sp, pref(sp, "dropmax", 0))));
        if (pref(sp, "perkm", 0) > 0) parts.add(F("At least ₹%s per km", n(pref(sp, "perkm", 0))));
        return parts.isEmpty() ? L("No limits set") : android.text.TextUtils.join("  ·  ", parts);
    }

    String prioritySummary() {
        List<String> p = new ArrayList<>();
        if (sp.getBoolean("goto_on", false)) p.add("Go To");
        if (sp.getBoolean("stay_on", false)) p.add("Stay In");
        String[] sorts = {"Nearest", "Best ₹/km", "Top fare", "Most kept"};
        p.add(L(sorts[Math.max(0, Math.min(3, PrefsGuard.getInt(sp, "sort", 0)))]));
        return android.text.TextUtils.join("  →  ", p);
    }

    String alertsSummary() {
        List<String> a = new ArrayList<>();
        if (sp.getBoolean("voice", false) || PrefsGuard.getInt(sp, "speak", 0) > 0) a.add(L("Spoken alerts"));
        if (sp.getBoolean("flash", false)) a.add(L("Flash"));
        if (sp.getBoolean("alert", true) || sp.getBoolean("vib_verdict", false)) a.add(L("Vibration"));
        return a.isEmpty() ? L("Off") : android.text.TextUtils.join("  ·  ", a);
    }

    /** One line of the "Your rules" card: icon, name, current value; tap to open that settings page. */
    void ruleRow(LinearLayout card, int icon, String name, String value, int page, boolean first) {
        if (!first) divider(card, 12);
        LinearLayout r = row();
        r.setPadding(0, dp(first ? 0 : 12), 0, 0); r.setMinimumHeight(dp(48));
        r.addView(badge(icon, ACCENT_SOFT, ACCENT_FG, 36, 0));
        LinearLayout t = col();
        t.setPadding(dp(12), 0, dp(8), 0);
        label(t, name, 14, TEXT, "sans-serif-medium", 0);
        label(t, value, 12, SUBTLE, "sans-serif", 0);
        r.addView(t, weight());
        ImageView chev = new ImageView(this);
        chev.setImageResource(R.drawable.ic_chevron_right);
        chev.setColorFilter(SUBTLE);
        chev.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        r.addView(chev, new LinearLayout.LayoutParams(dp(24), dp(24)));
        r.setOnClickListener(v -> { settingsPage = page; show(3); });
        card.addView(r, new LinearLayout.LayoutParams(-1, -2));
    }

    /** Only shown when something stops Vamsify from working; each line fixes itself when tapped. */
    void issuesBanner(LinearLayout p, boolean svc, boolean batt, boolean app) {
        LinearLayout c = card(p, 12);
        c.setBackground(shape(WARN_SOFT, R_CARD, WARN));
        LinearLayout h1 = row();
        h1.addView(badge(R.drawable.ic_error, SURFACE, WARN, 36, 0));
        TextView title = tv("Needs attention", 16, TEXT, "sans-serif-medium");
        title.setPadding(dp(12), 0, 0, 0);
        h1.addView(title, weight());
        c.addView(h1);
        String[][] items = {
            {"Accessibility service", "Off. Tap to turn it on."},
            {"Battery use", "Restricted. Tap to set Unrestricted so Android doesn't stop the service."},
            {"Driver app", "No selected driver app found on this phone."}};
        boolean[] ok = {svc, batt, app};
        for (int i = 0; i < 3; i++) {
            if (ok[i]) continue;
            final int idx = i;
            LinearLayout r = col();
            r.setPadding(dp(48), dp(10), 0, 0);
            label(r, items[i][0], 14, TEXT, "sans-serif-medium", 0);
            label(r, items[i][1], 12, SUBTLE, "sans-serif", 0);
            if (i < 2) r.setOnClickListener(v -> startActivity(new Intent(idx == 0
                ? Settings.ACTION_ACCESSIBILITY_SETTINGS : Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)));
            c.addView(r, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    /** A small tappable tile: icon over a short label. */
    void tile(LinearLayout row, int icon, String name, Runnable onTap, boolean first) {
        LinearLayout t = col();
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setPadding(dp(8), dp(10), dp(8), dp(10));
        t.setBackground(shape(SURFACE, R_CARD, LINE));
        t.addView(badge(icon, ACCENT_SOFT, ACCENT_FG, 36, 0));
        label(t, name, 12, TEXT, "sans-serif-medium", 8).setGravity(Gravity.CENTER);
        t.setOnClickListener(v -> onTap.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        if (!first) lp.leftMargin = dp(8);
        row.addView(t, lp);
    }

    void home() {
        LinearLayout root = newPage();
        boolean svc = AcceptService.connected;
        boolean batt = ((PowerManager) getSystemService(POWER_SERVICE)).isIgnoringBatteryOptimizations(getPackageName());
        boolean app = driverAppInstalled();
        boolean ready = svc && batt && app;
        boolean auto = sp.getBoolean("on", false);

        // ---- app bar: logo, name, live status, help
        LinearLayout head = row();
        ImageView logo = new ImageView(this);
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        try (java.io.InputStream in = getAssets().open("logo.png")) {
            logo.setImageBitmap(android.graphics.BitmapFactory.decodeStream(in));
        } catch (java.io.IOException ex) { /* header just shows the name */ }
        head.addView(logo, new LinearLayout.LayoutParams(dp(36), dp(36)));
        LinearLayout names = col();
        names.setPadding(dp(12), 0, 0, 0);
        TextView name = label(names, "Vamsify", 18, TEXT, "sans-serif-medium", 0);
        LinearLayout stat = row();
        View sdot = new View(this);
        sdot.setBackground(shape(ready ? OK : WARN, 4, 0));
        stat.addView(sdot, new LinearLayout.LayoutParams(dp(8), dp(8)));
        TextView stxt = tv(ready ? "Ready" : "Needs attention", 12, ready ? OK : WARN, "sans-serif-medium");
        stxt.setPadding(dp(6), 0, 0, 0);
        stat.addView(stxt);
        names.addView(stat);
        head.addView(names, weight());
        FrameLayout helpBtn = badge(R.drawable.ic_help, SURFACE, TEXT, 48, LINE);
        helpBtn.setContentDescription(L("Help & guide"));
        helpBtn.setOnClickListener(v -> { settingsPage = 11; show(3); });
        head.addView(helpBtn);
        root.addView(head);
        // support only: long-press the name for technical details
        name.setOnLongClickListener(v -> {
            new AlertDialog.Builder(this).setMessage("connected: " + AcceptService.connected
                + "\nevents: " + AcceptService.events + "\nlast app: " + AcceptService.lastPkg
                + "\n\n" + redacted(sp))
                .setPositiveButton(L("Share this screen"), (d, w) -> startActivity(Intent.createChooser(
                    new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, redacted(sp)), null))).show();
            return true;
        });

        // ---- today's numbers
        double fare = 0, km = 0, keepSum = 0; int cnt = 0;
        for (Ride x : parseRides(sp)) {
            if (x.t < midnight()) continue;
            cnt++; fare += x.fare; km += x.km();
            keepSum += x.fare - costPerKm(sp, x.type) * x.km();
        }

        // ---- earnings summary: gross, net, cost, distance and earnings per km, with the daily goal built in
        LinearLayout hero = card(root, 12);
        LinearLayout top = row();
        top.addView(tv("Today's earnings", 14, SUBTLE, "sans-serif"), weight());
        TextView date = tv(new SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(new Date()), 12, SUBTLE, "sans-serif");
        top.addView(date);
        hero.addView(top);
        label(hero, "₹" + Math.round(fare), 32, TEXT, "sans-serif-medium", 2);
        label(hero, cnt + " " + L(cnt == 1 ? "ride" : "rides") + " " + L("accepted today"), 13, SUBTLE, "sans-serif", 0);
        double goal = pref(sp, "goal", 0);
        if (goal > 0) {
            LinearLayout gr = row();
            gr.addView(tv("Daily goal", 12, SUBTLE, "sans-serif-medium"), weight());
            gr.addView(tv(fare >= goal ? L("Goal reached") : "₹" + Math.round(goal - fare) + " " + L("to go"), 12,
                fare >= goal ? OK : TEXT, "sans-serif-medium"));
            LinearLayout.LayoutParams grl = new LinearLayout.LayoutParams(-1, -2);
            grl.topMargin = dp(10);
            hero.addView(gr, grl);
            LinearLayout track = new LinearLayout(this);
            track.setWeightSum(1f);
            track.setBackground(shape(LINE, 3, 0));
            View bar = new View(this);
            bar.setBackground(shape(fare >= goal ? OK : ACCENT, 3, 0));
            track.addView(bar, new LinearLayout.LayoutParams(0, -1, (float) Math.min(1, fare / goal)));
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, dp(6));
            tl.topMargin = dp(6);
            hero.addView(track, tl);
        }
        divider(hero, 12);
        ((LinearLayout.LayoutParams) hero.getChildAt(hero.getChildCount() - 1).getLayoutParams()).bottomMargin = dp(10);
        LinearLayout stats = row();
        String[][] st = {
            {"₹" + Math.round(keepSum), "You keep"},
            {"₹" + Math.round(fare - keepSum), "Cost"},
            {km > 0 ? fmtDist(sp, km) : "–", "Total km"},
            {km > 0 ? "₹" + n(Math.rint(fare / km * 10) / 10) : "–", "Per km"}};
        for (String[] s : st) {
            LinearLayout c = col();
            label(c, s[0], 16, TEXT, "sans-serif-medium", 0);
            label(c, s[1], 12, SUBTLE, "sans-serif", 0);
            stats.addView(c, weight());
        }
        hero.addView(stats);
        ongoingCard(root);

        LinearLayout controls = col(), info = col();

        // ---- the main control: auto-accept, and the earnings chip under it
        LinearLayout cc = card(controls, 12);
        LinearLayout r1 = row();
        r1.addView(badge(R.drawable.ic_bolt, auto ? OK_SOFT : ACCENT_SOFT, auto ? OK : ACCENT_FG, 40, 0));
        LinearLayout t1 = col();
        t1.setPadding(dp(14), 0, dp(8), 0);
        label(t1, auto ? "Auto-accept is on" : "Auto-accept is paused", 17, TEXT, "sans-serif-medium", 0);
        label(t1, "Accept rides that match your filters", 13, SUBTLE, "sans-serif", 2);
        r1.addView(t1, weight());
        Switch on = toggle(auto);
        on.setContentDescription(L("Auto-accept"));
        on.setOnCheckedChangeListener((v, c) -> { sp.edit().putBoolean("on", c).apply(); v.post(this::home); });
        r1.addView(on);
        cc.addView(r1);
        divider(cc, 14);
        ((LinearLayout.LayoutParams) cc.getChildAt(cc.getChildCount() - 1).getLayoutParams()).bottomMargin = dp(14);
        boolean running = sp.getBoolean("run", true);
        button(cc, running ? "Stop the app" : "Start the app", !running, 0).setOnClickListener(v -> { sp.edit().putBoolean("run", !running).apply(); home(); });
        label(cc, running ? "Stop it when you are not driving. It then reads nothing and uses no battery in the background."
            : "Stopped. Nothing is read or tracked until you start it.", 12, SUBTLE, "sans-serif", 6);
        LinearLayout r2 = row();
        r2.addView(badge(R.drawable.ic_trending_up, ACCENT_SOFT, ACCENT_FG, 40, 0));
        LinearLayout t2 = col();
        t2.setPadding(dp(14), 0, dp(8), 0);
        label(t2, "Earnings chip", 15, TEXT, "sans-serif-medium", 0);
        label(t2, "Show fare, fuel cost and a worth-it rating on every ride request", 12, SUBTLE, "sans-serif", 2);
        r2.addView(t2, weight());
        Switch chipSw = toggle(sp.getBoolean("chip", true));
        chipSw.setContentDescription(L("Earnings chip"));
        chipSw.setOnCheckedChangeListener((v, c) -> sp.edit().putBoolean("chip", c).apply());
        r2.addView(chipSw);
        cc.addView(r2);

        if (!ready) issuesBanner(controls, svc, batt, app);

        // ---- shortcuts
        LinearLayout tiles = row();
        tile(tiles, R.drawable.ic_car, "Sample ride", () -> {
            if (AcceptService.instance == null) Toast.makeText(this, L("Turn on the service first"), Toast.LENGTH_LONG).show();
            else startActivity(new Intent(this, SampleActivity.class)); // a test screen with several cards
        }, true);
        tile(tiles, R.drawable.ic_tune, "Filters", () -> { settingsPage = 0; show(3); }, false);
        tile(tiles, R.drawable.ic_palette, "Chip style", () -> { settingsPage = 9; show(3); }, false);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.topMargin = dp(12);
        controls.addView(tiles, tlp);

        hours(info); // attendance first: easy to find
        engagement(info); // below the controls, so the auto-accept switch stays on the first screen

        // ---- the rules in force, so nothing is hidden in a menu
        section(info, "Your rules", "Edit", () -> { settingsPage = -1; show(3); });
        LinearLayout rules = card(info, 0);
        ruleRow(rules, R.drawable.ic_tune, L("Filters"), profileInfo(), 0, true);
        ruleRow(rules, R.drawable.ic_place, L("Priority"), prioritySummary(), 1, false);
        ruleRow(rules, R.drawable.ic_palette, L("Chip style"), sectionSummaryExtra(9), 9, false);
        ruleRow(rules, R.drawable.ic_notifications, L("Alerts"), alertsSummary(), 10, false);
        ruleRow(rules, R.drawable.ic_settings, L("Language"), LANG_NAMES[Math.max(0, Arrays.asList(LANGS).indexOf(sp.getString("lang", "en")))], 7, false);

        section(info, "Recent rides", "View all", () -> show(1));
        rideList(card(info, 0), 3);

        if (sp.getBoolean("onehand", false)) { root.addView(info); root.addView(controls); } // controls within thumb reach
        else { root.addView(controls); root.addView(info); }
    }

    // ---------- ride details ----------
    long detailT = 0; // the ride whose details are open on the History tab; 0 = none

    void openRide(long t) { detailT = t; show(1); }

    void kv(LinearLayout box, String k, String v, boolean bold, int top) {
        LinearLayout r = row();
        r.addView(tv(k, bold ? 15 : 14, bold ? TEXT : SUBTLE, bold ? "sans-serif-medium" : "sans-serif"), weight());
        r.addView(tv(v, bold ? 16 : 14, TEXT, "sans-serif-medium"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(top);
        box.addView(r, lp);
    }

    void place(LinearLayout box, String head, String addr, String sub, int top) {
        TextView h = tv(head, 11, SUBTLE, "sans-serif-medium");
        h.setText(h.getText().toString().toUpperCase());
        h.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, -2);
        hl.topMargin = dp(top);
        box.addView(h, hl);
        label(box, addr.isEmpty() ? L("Not recorded") : addr, 15, addr.isEmpty() ? SUBTLE : TEXT, "sans-serif-medium", 2);
        if (!sub.isEmpty()) label(box, sub, 13, SUBTLE, "sans-serif", 2);
    }

    void rideDetail() {
        Ride found = null;
        for (Ride r : parseAllRides(sp)) if (r.t == detailT) { found = r; break; }
        if (found == null) { detailT = 0; history(); return; }
        final Ride x = found;
        LinearLayout root = newPage();

        LinearLayout head = row();
        FrameLayout backBtn = badge(R.drawable.ic_chevron_right, SURFACE, TEXT, 40, LINE);
        backBtn.setRotation(180);
        backBtn.setContentDescription(L("Back"));
        backBtn.setOnClickListener(v -> { detailT = 0; history(); });
        head.addView(backBtn);
        TextView title = tv("Ride details", 20, TEXT, "sans-serif-medium");
        title.setPadding(dp(12), 0, 0, 0);
        head.addView(title, weight());
        root.addView(head);

        double pk = x.perKm(), fuel = costPerKm(sp, x.type) * x.km(), keep = x.fare - fuel;
        SimpleDateFormat f = new SimpleDateFormat("EEE, d MMM yyyy, h:mm a", Locale.getDefault());

        // summary: fare, who, state, rating
        LinearLayout top = card(root, 16);
        LinearLayout t1 = row();
        t1.addView(badge(vehicleIcon(x.type), ACCENT_SOFT, ACCENT_FG, 52, 0));
        LinearLayout t2 = col();
        t2.setPadding(dp(14), 0, dp(8), 0);
        label(t2, "\u20b9" + Math.round(x.fare), 30, TEXT, "sans-serif-medium", 0);
        label(t2, x.app + "  \u00b7  " + L(x.type), 13, SUBTLE, "sans-serif", 0);
        t1.addView(t2, weight());
        int fg = x.cancelled() ? WARN : x.ongoing() ? ACCENT_FG : OK, bg = x.cancelled() ? WARN_SOFT : x.ongoing() ? ACCENT_SOFT : OK_SOFT;
        TextView pill = tv(x.state(), 12, fg, "sans-serif-medium");
        pill.setPadding(dp(12), dp(5), dp(12), dp(5));
        pill.setBackground(shape(bg, 14, 0));
        t1.addView(pill);
        top.addView(t1);
        if (!Double.isNaN(pk)) {
            LinearLayout vr = row();
            vr.addView(chip(verdict(pk, targetFor(sp, x.type))));
            TextView rate = tv("\u20b9" + String.format(Locale.US, "%.2f", pk) + "/km", 14, TEXT, "sans-serif-medium");
            rate.setPadding(dp(10), 0, 0, 0);
            vr.addView(rate);
            LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(-1, -2);
            vl.topMargin = dp(14);
            top.addView(vr, vl);
        }

        section(root, "Route", null, null);
        LinearLayout rc = card(root, 0);
        place(rc, "Pickup", x.pickupAddr, x.pickup == null ? "" : fmtDist(sp, x.pickup) + " " + L("away"), 0);
        divider(rc, 14);
        place(rc, "Drop", x.dropAddr, (x.drop == null ? "" : fmtDist(sp, x.drop)) + (x.mins >= 0 ? (x.drop == null ? "" : "  \u00b7  ") + x.mins + " " + L("min") : ""), 14);

        section(root, "Fare breakdown", null, null);
        LinearLayout ec = card(root, 0);
        if (x.bonus > 0) {
            kv(ec, L("Base fare"), "\u20b9" + Math.round(x.fare - x.bonus), false, 0);
            kv(ec, L("Extra from customer"), "+\u20b9" + Math.round(x.bonus), false, 10);
            kv(ec, L("Total fare"), "\u20b9" + Math.round(x.fare), false, 10);
        } else {
            kv(ec, L("Total fare"), "\u20b9" + Math.round(x.fare), false, 0);
        }
        kv(ec, L("Total distance"), x.km() > 0 ? fmtDist(sp, x.km()) : "\u2013", false, 10);
        kv(ec, L("Fuel & running cost"), "\u2212\u20b9" + Math.round(fuel), false, 10);
        divider(ec, 12);
        kv(ec, L("You keep"), signed(keep), true, 12);
        label(ec, L("Accepted") + ": " + f.format(new Date(x.t)), 12, SUBTLE, "sans-serif", 12);

        // actions
        if (!x.dropAddr.isEmpty()) {
            button(root, "Navigate to drop", true, 16).setOnClickListener(v -> {
                try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:0,0?q=" + android.net.Uri.encode(x.dropAddr)))); }
                catch (RuntimeException ex) { Toast.makeText(this, L("No maps app found"), Toast.LENGTH_SHORT).show(); }
            });
        }
        if (x.ongoing()) {
            button(root, "Mark completed", x.dropAddr.isEmpty(), 12).setOnClickListener(v -> { setRideStatus(sp, x.t, "completed"); rideDetail(); });
        }
        if (!x.cancelled()) {
            button(root, "Cancel ride", false, 12).setOnClickListener(v -> new AlertDialog.Builder(this)
                .setMessage(L("Cancel this ride? It will no longer count towards your earnings."))
                .setNegativeButton(L("Cancel"), null)
                .setPositiveButton(L("Cancel ride"), (d, w) -> { setRideStatus(sp, x.t, "cancelled"); rideDetail(); }).show());
        }
        button(root, "Delete ride", false, 12).setOnClickListener(v -> new AlertDialog.Builder(this)
            .setMessage(L("Delete this ride from your history?"))
            .setNegativeButton(L("Cancel"), null)
            .setPositiveButton(L("Delete"), (d, w) -> { setRideStatus(sp, x.t, null); detailT = 0; history(); }).show());
    }

    /** Home: the ride you accepted and have not closed yet. */
    // ---------- engagement: streak, this week, best day and achievements ----------
    Engage.Stats engageStats() {
        List<Ride> rides = parseRides(sp);
        long[] t = new long[rides.size()];
        double[] f = new double[t.length], k = new double[t.length];
        for (int i = 0; i < t.length; i++) { t[i] = rides.get(i).t; f[i] = rides.get(i).fare; k[i] = rides.get(i).km(); }
        return Engage.stats(t, f, k, System.currentTimeMillis());
    }

    void engagement(LinearLayout root) {
        final Engage.Stats s = engageStats();
        final List<Engage.Badge> badges = Engage.badges(s);
        if (!sp.contains("ach_seen")) { // the first time, achievements the driver already earned are not celebrated again
            StringBuilder sb = new StringBuilder();
            for (Engage.Badge b : badges) if (b.done()) sb.append(sb.length() > 0 ? "," : "").append(b.id);
            sp.edit().putString("ach_seen", sb.toString()).apply();
        }
        final List<Engage.Badge> fresh = Engage.newlyDone(badges, sp.getString("ach_seen", ""));
        if (!fresh.isEmpty()) {
            final Engage.Badge nb = fresh.get(0);
            LinearLayout cc = card(root, 16);
            cc.setBackground(shape(OK_SOFT, R_CARD, OK));
            LinearLayout r = row();
            r.addView(badge(R.drawable.ic_check_circle, SURFACE, OK, 46, 0));
            LinearLayout t = col();
            t.setPadding(dp(12), 0, dp(8), 0);
            label(t, "Achievement unlocked", 12, OK, "sans-serif-medium", 0);
            label(t, L(nb.title), 17, TEXT, "sans-serif-medium", 2);
            label(t, L(nb.how), 12, SUBTLE, "sans-serif", 2);
            r.addView(t, weight());
            cc.addView(r);
            Button nice = button(cc, "Nice!", false, 12);
            nice.setOnClickListener(v -> {
                String seen = sp.getString("ach_seen", "");
                sp.edit().putString("ach_seen", seen.isEmpty() ? nb.id : seen + "," + nb.id).apply();
                home();
            });
        }

        section(root, "Your progress", "Achievements", () -> achievements(badges));
        LinearLayout c = card(root, 0);
        label(c, Engage.nudge(s, pref(sp, "goal", 0)), 14, TEXT, "sans-serif-medium", 0);
        LinearLayout stats = row();
        // streak
        LinearLayout a = col();
        label(a, s.streak + " " + L(s.streak == 1 ? "day" : "days"), 20, s.streak > 0 ? ACCENT_FG : SUBTLE, "sans-serif-medium", 0);
        label(a, s.bestStreak > s.streak ? F("Streak (best %s)", String.valueOf(s.bestStreak)) : L("Streak"), 12, SUBTLE, "sans-serif", 0);
        stats.addView(a, weight());
        // this week against last
        LinearLayout b = col();
        label(b, "₹" + Math.round(s.thisWeek), 20, TEXT, "sans-serif-medium", 0);
        int ch = Engage.weekChange(s);
        TextView wk = label(b, ch == Integer.MIN_VALUE ? L("This week") : (ch >= 0 ? "▲ " : "▼ ") + Math.abs(ch) + "% " + L("vs last week"), 12,
            ch == Integer.MIN_VALUE ? SUBTLE : ch >= 0 ? OK : WARN, "sans-serif-medium", 0);
        stats.addView(b, weight());
        // best day
        LinearLayout d = col();
        label(d, s.bestDay > 0 ? "₹" + Math.round(s.bestDay) : "–", 20, TEXT, "sans-serif-medium", 0);
        label(d, s.bestDay > 0 ? L("Best day") + " · " + new SimpleDateFormat("d MMM", Locale.getDefault()).format(new Date(s.bestDayStart)) : L("Best day"), 12, SUBTLE, "sans-serif", 0);
        stats.addView(d, weight());
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2);
        sl.topMargin = dp(14);
        c.addView(stats, sl);

        Engage.Badge next = Engage.next(badges);
        if (next != null) {
            divider(c, 14);
            LinearLayout nr = row();
            nr.addView(tv(L("Next") + ": " + L(next.title), 13, TEXT, "sans-serif-medium"), weight());
            nr.addView(tv(n(Math.floor(next.have)) + " / " + n(next.need), 12, SUBTLE, "sans-serif-medium"));
            LinearLayout.LayoutParams nrl = new LinearLayout.LayoutParams(-1, -2);
            nrl.topMargin = dp(12);
            c.addView(nr, nrl);
            LinearLayout track = new LinearLayout(this);
            track.setWeightSum(1f);
            track.setBackground(shape(LINE, 4, 0));
            View bar = new View(this);
            bar.setBackground(shape(ACCENT, 4, 0));
            track.addView(bar, new LinearLayout.LayoutParams(0, -1, (float) Math.max(0.03, next.progress())));
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, dp(6));
            tl.topMargin = dp(8);
            c.addView(track, tl);
            label(c, L(next.how), 12, SUBTLE, "sans-serif", 6);
        }
        c.setContentDescription(L("Your progress") + ": " + s.streak + " " + L("days") + ", ₹" + Math.round(s.thisWeek) + " " + L("This week"));
    }

    // ---------- hours: in/out timetable with gross and effective time ----------
    long[] dayBounds(int back) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.DAY_OF_YEAR, -back);
        long s = c.getTimeInMillis();
        c.add(Calendar.DAY_OF_YEAR, 1);
        return new long[]{s, c.getTimeInMillis()};
    }

    void hours(LinearLayout root) {
        long now = System.currentTimeMillis();
        long[] b = dayBounds(0);
        Sessions.Day d = Sessions.day(sp.getString("sess", ""), b[0], b[1], now);
        final long cap = Sessions.cap(pref(sp, "hours_cap", 4)); // Settings, Goals & alerts; 0 = no limit
        final boolean over = d.overCap(cap);
        section(root, "Today's hours", "Timetable", this::timetable);
        LinearLayout c = card(root, 0);
        LinearLayout r = row();
        LinearLayout e = col();
        label(e, Sessions.dur(d.effective), 20, over ? WARN : TEXT, "sans-serif-medium", 0);
        label(e, L("Effective hours"), 12, SUBTLE, "sans-serif", 0);
        r.addView(e, weight());
        LinearLayout g = col();
        label(g, Sessions.dur(d.gross), 20, TEXT, "sans-serif-medium", 0);
        label(g, L("Gross hours"), 12, SUBTLE, "sans-serif", 0);
        r.addView(g, weight());
        c.addView(r);
        if (cap > 0) { // the daily limit is optional: no bar and no warning when it is 0
            LinearLayout track = new LinearLayout(this);
            track.setWeightSum(1f);
            track.setBackground(shape(LINE, 4, 0));
            View bar = new View(this);
            bar.setBackground(shape(over ? WARN : ACCENT, 4, 0));
            track.addView(bar, new LinearLayout.LayoutParams(0, -1, (float) Math.max(0.03, Math.min(1.0, d.effective / (double) cap))));
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, dp(6));
            tl.topMargin = dp(12);
            c.addView(track, tl);
            label(c, over ? F("You have reached your daily limit of %s. Take a break.", Sessions.dur(cap)) : F("Daily limit: %s of %s", Sessions.dur(d.effective), Sessions.dur(cap)), 12,
                over ? WARN : SUBTLE, "sans-serif", 6);
        }
        c.setContentDescription(L("Today's hours") + ": " + L("Effective hours") + " " + Sessions.dur(d.effective) + ", " + L("Gross hours") + " " + Sessions.dur(d.gross));
    }

    void timetable() {
        ScrollView sv = new ScrollView(this);
        LinearLayout box = col();
        box.setPadding(dp(20), dp(18), dp(20), dp(8));
        sv.addView(box);
        label(box, "Timetable", 20, TEXT, "sans-serif-medium", 0);
        SimpleDateFormat tf = new SimpleDateFormat("h:mm:ss a", Locale.getDefault()), df = new SimpleDateFormat("EEE d MMM", Locale.getDefault());
        long now = System.currentTimeMillis();
        String s = sp.getString("sess", "");
        final long cap = Sessions.cap(pref(sp, "hours_cap", 4));
        boolean any = false;
        for (int back = 0; back < 7; back++) {
            long[] b = dayBounds(back);
            Sessions.Day d = Sessions.day(s, b[0], b[1], now);
            if (d.rows.isEmpty()) continue;
            any = true;
            label(box, df.format(new Date(b[0])), 14, TEXT, "sans-serif-medium", 18);
            for (long[] x : d.rows) {
                LinearLayout r = row();
                r.addView(tv("\u2199  " + tf.format(new Date(x[0])), 14, OK, "sans-serif-medium"), weight());
                r.addView(tv("\u2197  " + (d.open && x == d.rows.get(d.rows.size() - 1) && x[1] >= now - 1000 ? L("now") : tf.format(new Date(x[1]))), 14, WARN, "sans-serif-medium"), weight());
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
                rl.topMargin = dp(8);
                box.addView(r, rl);
            }
            label(box, L("Effective hours") + " " + Sessions.dur(d.effective) + "  \u00b7  " + L("Gross hours") + " " + Sessions.dur(d.gross), 12, d.overCap(cap) ? WARN : SUBTLE, "sans-serif", 8);
        }
        if (!any) {
            label(box, "No sessions yet. The timetable starts when you go on duty or open your driver app.", 13, SUBTLE, "sans-serif", 12);
            String seen = sp.getString("duty_dbg", "");
            label(box, seen.isEmpty() ? L("No duty or online label has been seen in the driver app yet.") : L("Seen in the driver app") + ": " + seen, 12, SUBTLE, "sans-serif", 10);
        }
        AlertDialog dlg = new AlertDialog.Builder(this).setView(sv).setPositiveButton(L("Close"), null).create();
        dlg.show();
        dlg.getWindow().setBackgroundDrawable(shape(SURFACE, 16, LINE));
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(ACCENT_FG);
    }

    static {
        I18n.a("Today's hours", "आज के घंटे", "ఈ రోజు గంటలు");
        I18n.a("Timetable", "समय सारणी", "సమయ పట్టిక");
        I18n.a("Effective hours", "प्रभावी घंटे", "ప్రభావవంతమైన గంటలు");
        I18n.a("Gross hours", "कुल घंटे", "మొత్తం గంటలు");
        I18n.a("now", "अभी", "ఇప్పుడు");
        I18n.a("Share this screen", "यह स्क्रीन भेजें", "ఈ స్క్రీన్‌ను షేర్ చేయండి");
        I18n.a("Stop the app", "ऐप रोकें", "యాప్‌ను ఆపండి");
        I18n.a("Start the app", "ऐप शुरू करें", "యాప్‌ను ప్రారంభించండి");
        I18n.a("Stopped. Open the app to start", "रुका हुआ है। शुरू करने के लिए ऐप खोलें", "ఆగి ఉంది. ప్రారంభించడానికి యాప్‌ను తెరవండి");
        I18n.a("Stop it when you are not driving. It then reads nothing and uses no battery in the background.", "गाड़ी न चलाते समय इसे रोकें। तब यह कुछ नहीं पढ़ता और बैकग्राउंड में बैटरी नहीं लेता।", "డ్రైవ్ చేయనప్పుడు ఆపండి. అప్పుడు ఏమీ చదవదు, బ్యాక్‌గ్రౌండ్‌లో బ్యాటరీ వాడదు.");
        I18n.a("Stopped. Nothing is read or tracked until you start it.", "रुका हुआ है। शुरू करने तक कुछ नहीं पढ़ा या ट्रैक किया जाएगा।", "ఆగి ఉంది. ప్రారంభించే వరకు ఏమీ చదవదు, ట్రాక్ చేయదు.");
        I18n.a("Pick on the map", "नक्शे पर चुनें", "మ్యాప్‌లో ఎంచుకోండి");
        I18n.a("Areas to avoid", "बचने के क्षेत्र", "తప్పించాల్సిన ప్రాంతాలు");
        I18n.a("In an area you avoid", "आपके बचने वाले क्षेत्र में", "మీరు తప్పించే ప్రాంతంలో ఉంది");
        I18n.a("Checking the area", "क्षेत्र जाँच रहे हैं", "ప్రాంతాన్ని తనిఖీ చేస్తున్నాం");
        I18n.a("Choose areas on the map", "नक्शे पर क्षेत्र चुनें", "మ్యాప్‌లో ప్రాంతాలను ఎంచుకోండి");
        I18n.a("Add or change areas on the map", "नक्शे पर क्षेत्र जोड़ें या बदलें", "మ్యాప్‌లో ప్రాంతాలను జోడించండి లేదా మార్చండి");
        I18n.a("Remove", "हटाएँ", "తొలగించు");
        I18n.a("Daily hours limit (hours)", "दैनिक घंटे सीमा (घंटे)", "రోజువారీ గంటల పరిమితి (గంటలు)");
        I18n.a("Cost", "खर्च", "ఖర్చు");
        I18n.a("Per km", "प्रति किमी", "కిమీకి");
    }

    void achievements(List<Engage.Badge> badges) {
        ScrollView sv = new ScrollView(this);
        LinearLayout box = col();
        box.setPadding(dp(20), dp(18), dp(20), dp(8));
        sv.addView(box);
        int done = 0;
        for (Engage.Badge b : badges) if (b.done()) done++;
        label(box, "Achievements", 20, TEXT, "sans-serif-medium", 0);
        label(box, done + " / " + badges.size(), 13, SUBTLE, "sans-serif", 2);
        for (Engage.Badge b : badges) {
            LinearLayout r = row();
            r.addView(badge(b.done() ? R.drawable.ic_check_circle : R.drawable.ic_trending_up, b.done() ? OK_SOFT : ACCENT_SOFT, b.done() ? OK : SUBTLE, 40, 0));
            LinearLayout t = col();
            t.setPadding(dp(12), 0, dp(8), 0);
            label(t, L(b.title), 15, TEXT, "sans-serif-medium", 0);
            label(t, L(b.how), 12, SUBTLE, "sans-serif", 1);
            r.addView(t, weight());
            r.addView(tv(b.done() ? L("Done") : n(Math.floor(b.have)) + "/" + n(b.need), 12, b.done() ? OK : SUBTLE, "sans-serif-medium"));
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
            rl.topMargin = dp(14);
            box.addView(r, rl);
        }
        AlertDialog dlg = new AlertDialog.Builder(this).setView(sv).setPositiveButton(L("Close"), null).create();
        dlg.show();
        dlg.getWindow().setBackgroundDrawable(shape(SURFACE, 16, LINE));
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(ACCENT_FG);
    }

    static {
        I18n.a("Your progress", "आपकी प्रगति", "మీ పురోగతి");
        I18n.a("Achievements", "उपलब्धियाँ", "విజయాలు");
        I18n.a("Achievement unlocked", "उपलब्धि मिली", "విజయం సాధించారు");
        I18n.a("Best day", "सबसे अच्छा दिन", "ఉత్తమ రోజు");
        I18n.a("Streak", "लगातार दिन", "వరుస రోజులు");
        I18n.a("This week", "इस सप्ताह", "ఈ వారం");
        I18n.a("vs last week", "पिछले सप्ताह से", "గత వారంతో పోలిస్తే");
        I18n.a("Nice!", "बढ़िया!", "బాగుంది!");
        I18n.a("Done", "पूरा", "పూర్తయింది");
        I18n.a("Close", "बंद करें", "మూసివేయండి");
        I18n.a("day", "दिन", "రోజు");
        I18n.a("days", "दिन", "రోజులు");
    }

    void ongoingCard(LinearLayout root) {
        Ride on = null;
        for (Ride r : parseAllRides(sp)) if (r.ongoing()) { on = r; break; }
        if (on == null) return;
        final Ride x = on;
        LinearLayout c = card(root, 12);
        c.setBackground(shape(ACCENT_SOFT, R_CARD, ACCENT));
        LinearLayout r = row();
        r.addView(badge(vehicleIcon(x.type), SURFACE, ACCENT_FG, 44, 0));
        LinearLayout t = col();
        t.setPadding(dp(12), 0, dp(8), 0);
        label(t, "Ongoing ride", 15, TEXT, "sans-serif-medium", 0);
        label(t, "\u20b9" + Math.round(x.fare) + (x.dropAddr.isEmpty() ? "" : "  \u00b7  " + (x.dropAddr.length() > 38 ? x.dropAddr.substring(0, 38) + "\u2026" : x.dropAddr)), 13, SUBTLE, "sans-serif", 2);
        r.addView(t, weight());
        ImageView chev = new ImageView(this);
        chev.setImageResource(R.drawable.ic_chevron_right);
        chev.setColorFilter(ACCENT_FG);
        chev.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        r.addView(chev, new LinearLayout.LayoutParams(dp(24), dp(24)));
        c.addView(r);
        c.setOnClickListener(v -> openRide(x.t));
        c.setContentDescription(L("Ongoing ride") + ", \u20b9" + Math.round(x.fare));
    }

    // ---------- history ----------
    void history() {
        if (detailT > 0) { rideDetail(); return; }
        LinearLayout root = newPage();
        label(root, "Ride history", 24, TEXT, "sans-serif-medium", 0);
        List<Ride> rs = parseRides(sp);
        double total = 0;
        for (Ride x : rs) total += x.fare;
        label(root, rs.isEmpty() ? L("Nothing here yet.") : rs.size() + " " + L("rides") + "  ·  ₹" + Math.round(total) + " " + L("total"), 14, SUBTLE, "sans-serif", 4);
        weekCard(root, rs);

        String sk = sp.getString("skips", "");
        if (!sk.isEmpty()) {
            section(root, "Recently skipped", null, null);
            LinearLayout c = card(root, 0);
            SimpleDateFormat f = new SimpleDateFormat("d MMM, h:mm a", Locale.getDefault());
            String[] lines = sk.split("\n");
            for (int i = 0; i < Math.min(20, lines.length); i++) {
                String[] r = lines[i].split("\\|", 3);
                if (r.length < 3) continue;
                if (i > 0) divider(c, 10);
                label(c, "₹" + n(Double.parseDouble(r[2])) + "  ·  " + f.format(new Date(Long.parseLong(r[0]))), 14, TEXT, "sans-serif-medium", i > 0 ? 10 : 0);
                label(c, r[1], 13, SUBTLE, "sans-serif", 2);
            }
        }

        section(root, "All rides", null, null);
        rideList(card(root, 0), 50);
        if (!rs.isEmpty()) {
            button(root, "Export as CSV", false, 16).setOnClickListener(v -> exportCsv(rs));
            button(root, "Clear history", false, 12).setOnClickListener(v -> new AlertDialog.Builder(this)
                .setMessage(L("Clear all accepted-ride history?"))
                .setNegativeButton(L("Cancel"), null)
                .setPositiveButton(L("Clear"), (d, w) -> { sp.edit().remove("hist").remove("skips").apply(); history(); }).show());
        }
    }

    // ---------- settings: a short menu, each group on its own one-screen page ----------
    static final String[] SECTIONS = {"Ride filters", "Go To & Stay In", "Accept speed", "Earnings targets", "Vehicle & fuel", "Costs & mileage",
        "Goals & alerts", "Display & language", "Driver apps", "Chip style", "Accessibility", "Help & guide", "Time profiles", "Shift & safety", "Backup & profiles",
        "Fare & trip limits", "Profit & daily limits", "More options", "Advanced"};
    static final int[] SECTION_ICONS = {R.drawable.ic_tune, R.drawable.ic_place, R.drawable.ic_bolt, R.drawable.ic_trending_up, R.drawable.ic_car,
        R.drawable.ic_wallet, R.drawable.ic_notifications, R.drawable.ic_settings, R.drawable.ic_check_circle,
        R.drawable.ic_palette, R.drawable.ic_accessibility, R.drawable.ic_help,
        R.drawable.ic_history, R.drawable.ic_check_circle, R.drawable.ic_settings,
        R.drawable.ic_tune, R.drawable.ic_trending_up, R.drawable.ic_settings, R.drawable.ic_bolt};
    static {
        // v2 filters, profiles, breaks
        I18n.a("Best pickup areas", "सबसे अच्छे पिकअप क्षेत्र", "ఉత్తమ పికప్ ప్రాంతాలు");
        I18n.a("Busy around this hour", "इस घंटे के आसपास व्यस्त", "ఈ గంట చుట్టూ రద్దీ");
        I18n.a("avg", "औसत", "సగటు");
        I18n.a("Time profiles", "समय प्रोफ़ाइल", "సమయ ప్రొఫైల్‌లు");
        I18n.a("Shift & safety", "शिफ्ट और सुरक्षा", "షిఫ్ట్ & భద్రత");
        I18n.a("Backup & profiles", "बैकअप और प्रोफ़ाइल", "బ్యాకప్ & ప్రొఫైల్‌లు");
        I18n.a("Insights", "अंतर्दृष्टि", "అంతర్దృష్టులు");
        I18n.a("Expected today", "आज अपेक्षित", "ఈ రోజు అంచనా");
        I18n.a("Expected this week", "इस सप्ताह अपेक्षित", "ఈ వారం అంచనా");
        I18n.a("Best hours", "सबसे अच्छे घंटे", "ఉత్తమ గంటలు");
        I18n.a("Break time today", "आज का ब्रेक समय", "ఈ రోజు విరామ సమయం");
        I18n.a("auto-accept is paused", "ऑटो-स्वीकार रुका है", "ఆటో-అంగీకారం ఆగింది");
        I18n.a("Start break", "ब्रेक शुरू करें", "విరామం మొదలుపెట్టండి");
        I18n.a("End break", "ब्रेक खत्म करें", "విరామం ముగించండి");
        I18n.a("Time for a break", "ब्रेक का समय", "విరామ సమయం");
        I18n.a("Maximum fare (₹)", "अधिकतम किराया (₹)", "గరిష్ట ఛార్జీ (₹)");
        I18n.a("Reject fares from (₹)", "इस किराए से अस्वीकार (₹)", "ఈ ఛార్జీ నుండి తిరస్కరించు (₹)");
        I18n.a("Reject fares up to (₹)", "इस किराए तक अस्वीकार (₹)", "ఈ ఛార్జీ వరకు తిరస్కరించు (₹)");
        I18n.a("Maximum ride time (minutes)", "अधिकतम राइड समय (मिनट)", "గరిష్ట రైడ్ సమయం (నిమిషాలు)");
        I18n.a("Minimum profit per ride (₹)", "प्रति राइड न्यूनतम मुनाफ़ा (₹)", "రైడ్‌కు కనీస లాభం (₹)");
        I18n.a("Minimum profit per km (₹)", "प्रति किमी न्यूनतम मुनाफ़ा (₹)", "కిమీకి కనీస లాభం (₹)");
        I18n.a("Minimum profit per hour (₹)", "प्रति घंटा न्यूनतम मुनाफ़ा (₹)", "గంటకు కనీస లాభం (₹)");
        I18n.a("Daily ride limit", "दैनिक राइड सीमा", "రోజువారీ రైడ్ పరిమితి");
        I18n.a("Running cost per km (₹)", "प्रति किमी चलाने की लागत (₹)", "కిమీకి నడిపే ఖర్చు (₹)");
        I18n.a("Minimum ride score (0-100)", "न्यूनतम राइड स्कोर (0-100)", "కనీస రైడ్ స్కోరు (0-100)");
        I18n.a("Pause after each accept (seconds)", "हर स्वीकार के बाद रुकें (सेकंड)", "ప్రతి అంగీకారం తర్వాత విరామం (సెకన్లు)");
        I18n.a("Daily working hours limit", "दैनिक काम के घंटों की सीमा", "రోజువారీ పని గంటల పరిమితి");
        I18n.a("Minimum trip distance, pickup + drop (%s)", "न्यूनतम यात्रा दूरी, पिकअप + ड्रॉप (%s)", "కనీస ట్రిప్ దూరం, పికప్ + డ్రాప్ (%s)");
        I18n.a("Maximum trip distance, pickup + drop (%s)", "अधिकतम यात्रा दूरी, पिकअप + ड्रॉप (%s)", "గరిష్ట ట్రిప్ దూరం, పికప్ + డ్రాప్ (%s)");
        I18n.a("Daily distance limit (%s)", "दैनिक दूरी सीमा (%s)", "రోజువారీ దూర పరిమితి (%s)");
        I18n.a("Stay within (%s) of my base", "मेरे बेस से (%s) के भीतर रहें", "నా బేస్ నుండి (%s) లోపల ఉండండి");
        I18n.a("Fare ₹%s is inside your reject range of ₹%s to ₹%s", "किराया ₹%s आपकी अस्वीकार सीमा ₹%s से ₹%s के भीतर है", "ఛార్జీ ₹%s మీ తిరస్కరణ పరిధి ₹%s నుండి ₹%s లోపల ఉంది");
        I18n.a("Fare ₹%s is above your maximum of ₹%s", "किराया ₹%s आपके अधिकतम ₹%s से ऊपर है", "ఛార్జీ ₹%s మీ గరిష్ట ₹%s కంటే ఎక్కువ");
        I18n.a("Distance not shown, so trip length can't be checked", "दूरी नहीं दिखी, इसलिए यात्रा की लंबाई जाँच नहीं सकते", "దూరం కనిపించలేదు, కాబట్టి ట్రిప్ పొడవును తనిఖీ చేయలేము");
        I18n.a("Trip %s is shorter than your minimum of %s", "यात्रा %s आपके न्यूनतम %s से छोटी है", "ట్రిప్ %s మీ కనీస %s కంటే తక్కువ");
        I18n.a("Trip %s is longer than your limit of %s", "यात्रा %s आपकी सीमा %s से लंबी है", "ట్రిప్ %s మీ పరిమితి %s కంటే ఎక్కువ");
        I18n.a("Ride takes %s min, longer than your limit of %s", "राइड में %s मिनट लगेंगे, आपकी सीमा %s से अधिक", "రైడ్‌కు %s నిమిషాలు, మీ పరిమితి %s కంటే ఎక్కువ");
        I18n.a("Profit ₹%s after fuel is below your minimum of ₹%s", "ईंधन के बाद मुनाफ़ा ₹%s आपके न्यूनतम ₹%s से कम है", "ఇంధనం తర్వాత లాభం ₹%s మీ కనీస ₹%s కంటే తక్కువ");
        I18n.a("Distance not shown, so profit per km can't be checked", "दूरी नहीं दिखी, इसलिए प्रति किमी मुनाफ़ा जाँच नहीं सकते", "దూరం కనిపించలేదు, కాబట్టి కిమీకి లాభాన్ని తనిఖీ చేయలేము");
        I18n.a("Profit ₹%s per km after fuel is below your minimum of ₹%s", "ईंधन के बाद प्रति किमी मुनाफ़ा ₹%s आपके न्यूनतम ₹%s से कम है", "ఇంధనం తర్వాత కిమీకి లాభం ₹%s మీ కనీస ₹%s కంటే తక్కువ");
        I18n.a("Profit ₹%s per hour is below your minimum of ₹%s", "प्रति घंटा मुनाफ़ा ₹%s आपके न्यूनतम ₹%s से कम है", "గంటకు లాభం ₹%s మీ కనీస ₹%s కంటే తక్కువ");
        I18n.a("Daily limit of %s rides reached", "%s राइड की दैनिक सीमा पूरी हुई", "%s రైడ్‌ల రోజువారీ పరిమితి చేరింది");
        I18n.a("Daily limit of %s reached", "%s की दैनिक सीमा पूरी हुई", "%s రోజువారీ పరిమితి చేరింది");
        I18n.a("Daily goal reached, auto-accept paused", "दैनिक लक्ष्य पूरा, ऑटो-स्वीकार रुका", "రోజువారీ లక్ష్యం చేరింది, ఆటో-అంగీకారం ఆగింది");
        I18n.a("Outside your shift hours (%s:00 to %s:00)", "आपके शिफ्ट समय (%s:00 से %s:00) के बाहर", "మీ షిఫ్ట్ సమయం (%s:00 నుండి %s:00) వెలుపల");
        I18n.a("You have worked more than %s hours today", "आपने आज %s घंटे से अधिक काम किया है", "మీరు ఈ రోజు %s గంటల కంటే ఎక్కువ పని చేశారు");
        I18n.a("You are %s from your base, outside your %s area", "आप बेस से %s दूर हैं, आपके %s क्षेत्र के बाहर", "మీరు బేస్ నుండి %s దూరంలో ఉన్నారు, మీ %s ప్రాంతం వెలుపల");
        I18n.a("Distance not shown, so the ride score can't be checked", "दूरी नहीं दिखी, इसलिए राइड स्कोर जाँच नहीं सकते", "దూరం కనిపించలేదు, కాబట్టి రైడ్ స్కోరును తనిఖీ చేయలేము");
        I18n.a("Ride score %s is below your minimum of %s", "राइड स्कोर %s आपके न्यूनतम %s से कम है", "రైడ్ స్కోరు %s మీ కనీస %s కంటే తక్కువ");
        I18n.a("You are on a break", "आप ब्रेक पर हैं", "మీరు విరామంలో ఉన్నారు");
        I18n.a("Declined: rated Low", "अस्वीकार: कम रेटिंग", "తిరస్కరించబడింది: తక్కువ రేటింగ్");
        I18n.a("Score", "स्कोर", "స్కోరు");
        I18n.a("Accept speed", "स्वीकार की गति", "అంగీకార వేగం");
        I18n.a("Mileage", "माइलेज", "మైలేజ్");
        I18n.a("No goal", "कोई लक्ष्य नहीं", "లక్ష్యం లేదు");
        I18n.a("Delay %s s", "देरी %s सेकंड", "ఆలస్యం %s సెకన్లు");
        I18n.a("Instant within %s km", "%s किमी के भीतर तुरंत", "%s కిమీ లోపల వెంటనే");
        I18n.a("Distance unit", "दूरी की इकाई", "దూరం యూనిట్");
        I18n.a("Kilometers", "किलोमीटर", "కిలోమీటర్లు");
        I18n.a("Meters", "मीटर", "మీటర్లు");
        I18n.a("Maximum pickup distance (%s)", "अधिकतम पिकअप दूरी (%s)", "గరిష్ట పిక్‌అప్ దూరం (%s)");
        I18n.a("Maximum drop distance (%s)", "अधिकतम ड्रॉप दूरी (%s)", "గరిష్ట డ్రాప్ దూరం (%s)");
        I18n.a("Rides that go farther than this are skipped. Use 0 for no limit.", "इससे दूर जाने वाली राइड छोड़ दी जाती हैं। कोई सीमा नहीं के लिए 0 लिखें।", "దీని కంటే ఎక్కువ దూరం వెళ్లే రైడ్‌లు దాటవేయబడతాయి. పరిమితి లేకుండా 0 వాడండి.");
        I18n.a("Instant-accept radius (%s)", "तत्काल स्वीकार दायरा (%s)", "తక్షణ అంగీకార పరిధి (%s)");
        I18n.a("Pickup up to %s", "पिकअप %s तक", "పిక్‌అప్ %s వరకు");
        I18n.a("Drop up to %s", "ड्रॉप %s तक", "డ్రాప్ %s వరకు");
        I18n.a("Instant within %s", "%s के भीतर तुरंत", "%s లోపల వెంటనే");
        I18n.a("Dark mode", "डार्क मोड", "డార్క్ మోడ్");
        I18n.a("Go To & Stay In", "गो टू और स्टे इन", "గో టు & స్టే ఇన్");
        I18n.a("Go To: prefer rides heading to my areas", "गो टू: मेरे इलाकों की ओर जाने वाली राइड को प्राथमिकता", "గో టు: నా ప్రాంతాల వైపు వెళ్లే రైడ్‌లకు ప్రాధాన్యం");
        I18n.a("Go To areas", "गो टू इलाके", "గో టు ప్రాంతాలు");
        I18n.a("Comma-separated place names that appear in drop addresses, for example Kukatpally, KPHB.", "कॉमा से अलग किए गए स्थान के नाम जो ड्रॉप पते में दिखते हैं, जैसे कूकटपल्ली, KPHB।", "డ్రాప్ చిరునామాలో కనిపించే ప్రదేశాల పేర్లు, కామాతో వేరు చేయండి, ఉదా. కూకట్‌పల్లి, KPHB.");
        I18n.a("Only accept rides that match Go To", "केवल गो टू से मेल खाने वाली राइड स्वीकार करें", "గో టుకు సరిపోయే రైడ్‌లను మాత్రమే అంగీకరించండి");
        I18n.a("Stay In: prefer rides inside my area", "स्टे इन: मेरे इलाके के अंदर की राइड को प्राथमिकता", "స్టే ఇన్: నా ప్రాంతం లోపలి రైడ్‌లకు ప్రాధాన్యం");
        I18n.a("Stay In areas", "स्टे इन इलाके", "స్టే ఇన్ ప్రాంతాలు");
        I18n.a("Place names. Both the pickup and the drop must be inside.", "स्थान के नाम। पिकअप और ड्रॉप दोनों अंदर होने चाहिए।", "ప్రదేశాల పేర్లు. పిక్‌అప్, డ్రాప్ రెండూ లోపల ఉండాలి.");
        I18n.a("Only accept rides inside Stay In", "केवल स्टे इन के अंदर की राइड स्वीकार करें", "స్టే ఇన్ లోపలి రైడ్‌లను మాత్రమే అంగీకరించండి");
        I18n.a("Priority: Go To first, then Stay In, then nearest pickup.", "प्राथमिकता: पहले गो टू, फिर स्टे इन, फिर सबसे नज़दीकी पिकअप।", "ప్రాధాన్యం: మొదట గో టు, తర్వాత స్టే ఇన్, తర్వాత దగ్గరి పిక్‌అప్.");
        I18n.a("Total km", "कुल किमी", "మొత్తం కిమీ");
        I18n.a("Off", "बंद", "ఆఫ్");
    }

    static final int[] ORDER = {0, 1, 9, 4, 6, 10, 7, 8, 11, 18};          // main menu; the numbers are the page ids
    static final int[] ADV_ORDER = {2, 15, 16, 3, 5, 12, 13, 14, 17};      // the Advanced list
    /** Where Back goes from a page: Advanced pages return to the Advanced list, everything else to the main menu. */
    static int parentOf(int page) { for (int p : ADV_ORDER) if (p == page) return 18; return -1; }
    String countSet(String... keys) {
        int n = 0;
        for (String k : keys) if (pref(sp, k, 0) != 0) n++;
        return n == 0 ? L("Off") : n + " " + L("active");
    }

    Bitmap logoBitmap() {
        try (java.io.InputStream in = getAssets().open("logo.png")) { return android.graphics.BitmapFactory.decodeStream(in); }
        catch (java.io.IOException ex) { return null; }
    }

    /** A made-up ride with the given rating, for the chip preview. */
    AcceptService.Card sampleCard(int verdict) {
        AcceptService.Card k = new AcceptService.Card();
        double[] fare = {15, 24, 33};
        k.fare = fare[verdict]; k.base = k.fare; k.pickup = 1.6; k.drop = 2.1; k.dist = 3.7;
        k.fuel = 9; k.perKm = k.fare / k.dist; k.verdict = verdict; k.tag = verdict == 2 ? "Go To" : "";
        k.status = verdict == 2 ? L("Accepting this ride") : verdict == 1 ? L("Another ride has priority")
            : F("Pays \u20B9%s per km, below your minimum of \u20B9%s", "4.1", "6");
        k.statusGood = verdict == 2;
        return k;
    }

    void fixSetup() {
        boolean batt = ((PowerManager) getSystemService(POWER_SERVICE)).isIgnoringBatteryOptimizations(getPackageName());
        if (!AcceptService.connected) startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        else if (!batt) startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        else Toast.makeText(this, L(driverAppInstalled() ? "Everything is set up" : "No selected driver app found on this phone."), Toast.LENGTH_LONG).show();
    }

    String sectionSummaryExtra(int i) {
        String[] sizes = {"Small", "Medium", "Large", "Extra large"}, texts = {"Normal", "Large", "Larger", "Largest"};
        if (i == 9) return L(ChipView.STYLES[Math.max(0, Math.min(3, PrefsGuard.getInt(sp, "chip_style", 1)))]) + "  ·  " + L(sizes[Math.max(0, Math.min(3, PrefsGuard.getInt(sp, "chip_size", 1)))]);
        if (i == 10) {
            int ts = sp.contains("text_scale") ? PrefsGuard.getInt(sp, "text_scale", 0) : (sp.getBoolean("large", false) ? 1 : 0);
            return L(texts[Math.max(0, Math.min(3, ts))]) + (PrefsGuard.getInt(sp, "speak", 0) > 0 ? "  ·  " + L("Spoken alerts") : "");
        }
        return L("Quick guide");
    }

    int settingsPage = -1; // -1 = menu
    int testVerdict = 2;  // the next alert the Test button plays: 2 Worth it, 1 Average, 0 Low

    void settings() { if (settingsPage < 0) settingsMenu(false); else if (settingsPage == 18) settingsMenu(true); else settingsSection(settingsPage); }

    String sectionSummary(int i) {
        switch (i) {
            case 0: return profileInfo();
            case 1: {
                List<String> on = new ArrayList<>();
                if (sp.getBoolean("goto_on", false)) on.add("Go To");
                if (sp.getBoolean("stay_on", false)) on.add("Stay In");
                return on.isEmpty() ? L("Off") : android.text.TextUtils.join("  ·  ", on);
            }
            case 2: {
                String s = F("Delay %s s", n(pref(sp, "delay", 300) / 1000));
                double near = pref(sp, "near", 0);
                return near > 0 ? s + "  ·  " + F("Instant within %s", fmtDist(sp, near)) : s;
            }
            case 3: {
                double t = pref(sp, "target", 8);
                return L("Bike") + " ₹" + n(pref(sp, "target_Bike", t)) + "  ·  " + L("Auto") + " ₹" + n(pref(sp, "target_Auto", t))
                    + "  ·  " + L("Car") + " ₹" + n(pref(sp, "target_Car", t));
            }
            case 4: return L(VNAMES[Math.max(0, Arrays.asList(TYPES).indexOf(sp.getString("vehicle", "Bike")))]) + "  ·  ₹" + n(pref(sp, "petrol", 105)) + "/L";
            case 5: return n(pref(sp, "mile_Bike", 45)) + "  ·  " + n(pref(sp, "mile_Auto", 25)) + "  ·  " + n(pref(sp, "mile_Car", 15)) + " km/L";
            case 6: return pref(sp, "goal", 0) > 0 ? "₹" + n(pref(sp, "goal", 0)) + " / " + L("Daily goal").toLowerCase() : L("No goal");
            case 7: return LANG_NAMES[Math.max(0, Arrays.asList(LANGS).indexOf(sp.getString("lang", "en")))];
            case 9: case 10: case 11: return sectionSummaryExtra(i);
            case 12: { int n = 0; for (String sl : SLOTS) for (String k : new String[]{"fare", "dist", "perkm"}) if (!sp.getString("tp_" + sl + "_" + k, "").isEmpty()) { n++; break; } return n == 0 ? L("Off") : n + " " + L("active"); }
            case 13: return !sp.getString("shift_from", "").isEmpty() ? sp.getString("shift_from", "") + ":00 - " + sp.getString("shift_to", "") + ":00" : L("No shift set");
            case 14: return L("Save, restore, share");
            case 15: return countSet("rejlo", "rejhi", "maxfare", "mintrip", "maxtrip", "maxmins");
            case 16: return countSet("minprofit", "minnetkm", "minhr", "dayrides", "daykm");
            case 17: return L("Notifications, layout, strict rules");
            case 18: return L("Speed, limits, targets, backup");
            default: {
                List<String> on = new ArrayList<>();
                for (String[] a : APPS) if (sp.getString("pkgs", DEFAULT_PKGS).contains(a[1].split(",")[0])) on.add(a[0]);
                return android.text.TextUtils.join(", ", on);
            }
        }
    }

    // ---------- time profiles: Weekend > Night (22-5) > Peak (7-10, 17-21) > normal; a blank field falls back to the base filter ----------
    static final String[] SLOTS = {"peak", "night", "weekend"}, SLOT_NAMES = {"Peak hours (7-10 AM, 5-9 PM)", "Night (10 PM - 5 AM)", "Weekend"};
    static String slot() { return Engine.slot(Calendar.getInstance()); } // ponytail: fixed hours, make them editable if drivers ask
    /** A filter value for right now: the current time profile's override if set, else the base value. */
    static double eff(SharedPreferences sp, String k, double def) { return Engine.eff(sp, k, def, Calendar.getInstance()); }

    /** 0-100: profit per km after fuel against twice the driver's own target (so the target itself scores 50). -1 if no distance. */
    static int score(SharedPreferences sp, double fare, double trip, String type) { return Engine.score(sp, fare, trip, type); }

    // ---------- backup and profiles ----------
    static final String[] FKEYS = {"fare", "dist", "dropmax", "perkm", "rejlo", "rejhi", "maxfare", "mintrip", "maxtrip", "maxmins",
        "minprofit", "minnetkm", "minhr", "dayrides", "daykm", "near", "delay"};

    String backupText() {
        org.json.JSONObject o = new org.json.JSONObject();
        try { for (Map.Entry<String, ?> e : sp.getAll().entrySet()) if (!Safety.secretKey(e.getKey())) o.put(e.getKey(), e.getValue()); }   // never the PIN
        catch (Exception ex) { /* skip */ }
        return o.toString();
    }

    /** null on success, else an error message. */
    String restoreBackup(String txt) {
        try {
            org.json.JSONObject o = new org.json.JSONObject(txt.trim());
            SharedPreferences.Editor ed = sp.edit();
            int kept = 0;
            for (java.util.Iterator<String> it = o.keys(); it.hasNext(); ) {
                String k = it.next(); Object v = o.get(k);
                if (!Safety.restoreKey(k, v)) continue;   // no PIN, no odd names, no nested data
                Object c = Safety.coerce(k, v);           // each setting keeps the type the app reads it as
                if (c == null) continue;
                kept++;
                if (c instanceof Boolean) ed.putBoolean(k, (Boolean) c);
                else if (c instanceof Integer) ed.putInt(k, (Integer) c);
                else ed.putString(k, String.valueOf(c));
            }
            if (kept == 0) return "That is not a valid backup.";
            ed.apply();
            PrefsGuard.sanitize(sp);
            return null;
        } catch (Exception e) { return "That is not a valid backup."; }
    }

    void saveProfile(int n) {
        StringBuilder sb = new StringBuilder();
        for (String k : FKEYS) sb.append(k).append('=').append(sp.getString(k, "0")).append(';');
        sp.edit().putString("prof_" + n, sb.toString()).apply();
    }

    boolean loadProfile(int n) {
        String v = sp.getString("prof_" + n, "");
        if (v.isEmpty()) return false;
        SharedPreferences.Editor ed = sp.edit();
        for (String kv : v.split(";")) { int i = kv.indexOf('='); if (i > 0) ed.putString(kv.substring(0, i), kv.substring(i + 1)); }
        ed.apply();
        return true;
    }

    // ---------- breaks ----------
    void toggleBreak() {
        long now = System.currentTimeMillis();
        SharedPreferences.Editor ed = sp.edit();
        if (sp.getBoolean("break_on", false)) {
            long day = midnight(), total = (long) pref(sp, "brk_day", 0) == day ? (long) pref(sp, "brk_ms", 0) : 0;
            ed.putBoolean("break_on", false).putString("brk_day", String.valueOf(day))
                .putString("brk_ms", String.valueOf(total + now - (long) pref(sp, "break_since", now))).putString("brk_last", String.valueOf(now));
        } else ed.putBoolean("break_on", true).putString("break_since", String.valueOf(now));
        ed.apply();
    }

    long breakMinutesToday() {
        long now = System.currentTimeMillis(), t = (long) pref(sp, "brk_day", 0) == midnight() ? (long) pref(sp, "brk_ms", 0) : 0;
        if (sp.getBoolean("break_on", false)) t += now - (long) pref(sp, "break_since", now);
        return t / 60000;
    }

    // ---------- pickup areas: "lat|lon|fare|hour|name" per accepted ride, newest first, capped at 1000 ----------
    static synchronized void addZone(SharedPreferences sp, double lat, double lon, double fare, int hour, String name) {
        String rec = lat + "|" + lon + "|" + fare + "|" + hour + "|" + name.replace('|', ' ').replace('\n', ' ');
        String[] old = sp.getString("zones", "").split("\n");
        StringBuilder sb = new StringBuilder(rec);
        for (int i = 0; i < Math.min(old.length, 999); i++) if (!old[i].isEmpty()) sb.append('\n').append(old[i]);
        sp.edit().putString("zones", sb.toString()).apply();
    }

    /** Groups stored pickups into ~1 km cells; top 3 by total fare, optionally only rides from this hour +/- 1. */
    void zoneRows(LinearLayout c, boolean nowOnly) {
        int hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        Map<String, double[]> cells = new LinkedHashMap<>(); // count, total fare, lat sum, lon sum
        Map<String, String> names = new LinkedHashMap<>();
        for (String row : sp.getString("zones", "").split("\n")) {
            String[] r = row.split("\\|", 5);
            if (r.length < 5) continue;
            try {
                double la = Double.parseDouble(r[0]), lo = Double.parseDouble(r[1]), f = Double.parseDouble(r[2]);
                int h = Integer.parseInt(r[3]);
                if (nowOnly && Math.min(Math.abs(h - hr), 24 - Math.abs(h - hr)) > 1) continue;
                String k = Math.round(la * 100) + "," + Math.round(lo * 100);
                double[] a = cells.get(k);
                if (a == null) { a = new double[4]; cells.put(k, a); names.put(k, r[4]); }
                a[0]++; a[1] += f; a[2] += la; a[3] += lo;
            } catch (Exception e) { /* skip bad record */ }
        }
        List<Map.Entry<String, double[]>> top = new ArrayList<>(cells.entrySet());
        java.util.Collections.sort(top, (x, y) -> Double.compare(y.getValue()[1], x.getValue()[1]));
        if (top.isEmpty()) { label(c, nowOnly ? "No pickups around this hour yet." : "No pickup areas yet. They fill in as rides are accepted.", 13, SUBTLE, "sans-serif", 6); return; }
        for (int i = 0; i < Math.min(3, top.size()); i++) {
            double[] a = top.get(i).getValue();
            final double la = a[2] / a[0], lo = a[3] / a[0];
            final String nm = names.get(top.get(i).getKey());
            TextView t = label(c, nm + "  ·  " + (int) a[0] + " " + L("rides") + "  ·  ₹" + Math.round(a[1] / a[0]) + " " + L("avg"), 14, ACCENT_FG, "sans-serif-medium", 8);
            t.setOnClickListener(v -> startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:" + la + "," + lo + "?q=" + la + "," + lo + "(" + android.net.Uri.encode(nm) + ")"))));
        }
    }

    // ---------- optional cloud backup: locked on the phone with a passphrase, sent only when a button is tapped ----------
    /** A heading with a short line under it, used by the cards below so every block looks the same. */
    void heading(LinearLayout p, String title, String hint, int top) {
        label(p, title, 15, TEXT, "sans-serif-medium", top);
        if (hint != null) label(p, hint, 12, SUBTLE, "sans-serif", 2);
    }

    /** A card whose children slide and fade in and out instead of jumping. */
    LinearLayout smoothCard(LinearLayout root, int top) {
        LinearLayout c = card(root, top);
        android.animation.LayoutTransition lt = new android.animation.LayoutTransition();
        lt.setDuration(220);
        c.setLayoutTransition(lt);
        return c;
    }

    void cloudBackup(LinearLayout c) {
        divider(c, 18);
        heading(c, "Cloud backup", "Optional. A locked copy online, so a new phone can restore it. Nobody can read it without your passphrase, not even the service.", 16);
        final LinearLayout body = col();
        body.setVisibility(View.GONE);
        final Button toggle = button(c, sp.getString("sync_url", "").isEmpty() ? "Set up cloud backup" : "Cloud backup settings", false, 10);
        c.addView(body, new LinearLayout.LayoutParams(-1, -2));
        toggle.setOnClickListener(v -> { boolean open = body.getVisibility() == View.GONE; body.setVisibility(open ? View.VISIBLE : View.GONE); });
        android.animation.LayoutTransition lt = new android.animation.LayoutTransition();
        lt.setDuration(220);
        c.setLayoutTransition(lt);

        final EditText url = field(body, "Backup service address", "The https:// address from your setup.", sp.getString("sync_url", ""), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, 12);
        final EditText code = field(body, "Backup code", sp.getString("sync_code", "").isEmpty() ? "Made on your first backup. On a new phone, type it here." : "Write this down. A new phone needs it and your passphrase.", sp.getString("sync_code", ""), InputType.TYPE_CLASS_TEXT, 8);
        final EditText pass = field(body, "Passphrase", "At least 8 characters. Never stored or sent. If you forget it, the backup cannot be opened.", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, 8);
        final TextView status = label(body, "", 13, TEXT, "sans-serif-medium", 10);
        button(body, "Back up now", true, 10).setOnClickListener(v -> cloudRun(0, url, code, pass, status, false));
        LinearLayout two = row();
        Button restore = button(two, "Restore from cloud", false, 8), del = button(two, "Delete my cloud copy", false, 8);
        ((LinearLayout.LayoutParams) restore.getLayoutParams()).width = 0; ((LinearLayout.LayoutParams) restore.getLayoutParams()).weight = 1; ((LinearLayout.LayoutParams) restore.getLayoutParams()).rightMargin = dp(8);
        ((LinearLayout.LayoutParams) del.getLayoutParams()).width = 0; ((LinearLayout.LayoutParams) del.getLayoutParams()).weight = 1;
        body.addView(two, new LinearLayout.LayoutParams(-1, -2));
        restore.setOnClickListener(v -> cloudRun(1, url, code, pass, status, false));
        del.setOnClickListener(v -> new AlertDialog.Builder(this)
            .setMessage(L("Delete the cloud copy and its code? This phone keeps its own data."))
            .setNegativeButton(L("Cancel"), null).setPositiveButton(L("Delete"), (d, w) -> cloudRun(2, url, code, pass, status, false)).show());
    }

    /** what: 0 back up, 1 restore, 2 delete. Runs off the main thread; the screen only shows a plain message. */
    void cloudRun(final int what, EditText urlF, EditText codeF, EditText passF, final TextView status, final boolean replace) {
        final String u = urlF.getText().toString().trim(), pw = passF.getText().toString();
        String cd = codeF.getText().toString().trim().toLowerCase(Locale.ROOT);
        if (cd.isEmpty() && what == 0) cd = Vault.newCode();   // the first backup makes the code
        final String code = cd;
        String bad = Sync.check(u, code, pw);
        if (bad != null) { status.setTextColor(WARN); status.setText(L(bad)); return; }
        codeF.setText(code);
        status.setTextColor(TEXT);
        status.setText(L("Working…"));
        sp.edit().putString("sync_url", u).putString("sync_code", code).apply();
        final String text = what == 0 ? backupText() : null;
        new Thread(() -> {
            final Sync.Out o = what == 0 ? Sync.backup(sp, u, code, pw, text, replace) : what == 1 ? Sync.restore(u, code, pw) : Sync.delete(u, code, pw);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                status.setTextColor(o.ok ? OK : WARN);
                status.setText(L(o.message));
                if (o.ok) sp.edit().putString("sync_ver", what == 2 ? "0" : String.valueOf(o.version)).apply();
                if (what == 1 && o.ok) {
                    String err = restoreBackup(o.text);
                    status.setTextColor(err == null ? OK : WARN);
                    status.setText(L(err == null ? "Restored." : err));
                    if (err == null) recreate();
                }
                if (what == 0 && o.conflict) new AlertDialog.Builder(this)
                    .setMessage(L("A newer backup exists, maybe from another phone. Replace it with this phone's data?"))
                    .setNegativeButton(L("Cancel"), null).setPositiveButton(L("Replace"), (d, w) -> cloudRun(0, urlF, codeF, passF, status, true)).show();
            });
        }).start();
    }

    // ---------- smart guidance: forecasts, rule suggestions and a "what if" test, from the driver's own saved offers ----------
    void smart(LinearLayout root) {
        section(root, "Smart guidance", null, null);
        final LinearLayout c = smoothCard(root, 16);
        final TextView loading = label(c, "Reading your saved offers…", 13, SUBTLE, "sans-serif", 0);
        final Context ctx = this;
        final Map<Long, Double> days = new java.util.HashMap<>();   // ride earnings per past day, today left out
        long today0 = midnight();
        for (Ride x : parseRides(sp)) { long d = Intel.dayStart(x.t); if (d < today0) days.put(d, (days.containsKey(d) ? days.get(d) : 0) + x.fare); }
        final double[] range = Intel.earnings(days, Calendar.getInstance());
        new Thread(() -> {
            final List<Intel.Offer> offers = Store.get(ctx).recent(2000);
            final Calendar now = Calendar.getInstance();
            final Intel.Demand dem = Intel.demand(offers, now);
            final List<Intel.Suggestion> sug = Intel.suggest(sp, offers);
            List<Chaining.Area> wt = new ArrayList<>();
            try { // where to wait now: the driver's own good pickup areas near here at this hour (needs location permission)
                if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    android.location.Location l = AcceptService.lastLocation(ctx);
                    if (l != null) wt = Chaining.rank(sp.getString("zones", ""), l.getLatitude(), l.getLongitude(), now.get(Calendar.HOUR_OF_DAY), 6, 2, 3);
                }
            } catch (Exception e) { /* no location: no places */ }
            final List<Chaining.Area> wait = wt;
            runOnUiThread(() -> {
                if (isFinishing() || loading.getParent() == null) return;
                c.removeView(loading);
                boolean any = false;
                if (range != null) {   // 1. outlook
                    any = true;
                    heading(c, "Today's outlook", null, 0);
                    label(c, "₹" + Math.round(range[0]) + " – ₹" + Math.round(range[2]), 26, TEXT, "sans-serif-medium", 4);
                    label(c, L("Most likely") + " ₹" + Math.round(range[1]) + "  ·  " + F("from your last %s similar days", String.valueOf(Math.min(days.size(), 6))), 12, SUBTLE, "sans-serif", 2);
                }
                if (dem.enough) {      // 2. busy hours
                    if (any) divider(c, 14);
                    any = true;
                    heading(c, "Busy hours", "What you tend to be offered, not the whole city's demand.", any && range != null ? 14 : 0);
                    StringBuilder sb = new StringBuilder();
                    for (int h : dem.best(3)) sb.append(sb.length() > 0 ? "   ·   " : "").append(h % 12 == 0 ? 12 : h % 12).append(h < 12 ? " AM" : " PM");
                    label(c, sb.toString(), 18, ACCENT_FG, "sans-serif-medium", 8);
                    int top = dem.best(1).isEmpty() ? 0 : dem.best(1).get(0);
                    if (!dem.best(1).isEmpty()) label(c, F("About %s offers an hour at the busiest time", n(Math.rint(dem.offers[top] * 10) / 10)) + (dem.fare[top] > 0 ? "  ·  ₹" + Math.round(dem.fare[top]) + " " + L("average") : ""), 12, SUBTLE, "sans-serif", 2);
                }
                if (!wait.isEmpty()) { // 3. places
                    if (any) divider(c, 14);
                    any = true;
                    heading(c, "Good places to wait", "Tap one to open it in Maps.", any ? 14 : 0);
                    for (final Chaining.Area a : wait) {
                        TextView t = label(c, a.name + "  ·  " + fmtDist(sp, a.distKm) + "  ·  ₹" + Math.round(a.avgFare) + " " + L("average"), 14, ACCENT_FG, "sans-serif-medium", 8);
                        t.setMinimumHeight(dp(40)); t.setGravity(android.view.Gravity.CENTER_VERTICAL);
                        t.setOnClickListener(v -> startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:" + a.lat + "," + a.lon + "?q=" + a.lat + "," + a.lon + "(" + android.net.Uri.encode(a.name) + ")"))));
                    }
                }
                if (!dem.enough) {
                    if (any) divider(c, 14);
                    any = true;
                    label(c, F("Saving your offers: %s so far. Forecasts start after %s days with the app on.", String.valueOf(offers.size()), String.valueOf(Intel.MIN_DAYS)), 13, SUBTLE, "sans-serif", any ? 14 : 0);
                } else smartSuggestions(c, sug);
                smartWhatIf(c);
            });
        }).start();
    }

    void smartSuggestions(final LinearLayout c, List<Intel.Suggestion> sug) {
        divider(c, 14);
        heading(c, "Suggestions", sug.isEmpty() ? null : "Based on your past offers. Nothing changes unless you tap.", 14);
        if (sug.isEmpty()) { label(c, "Your rules look balanced for the offers you get.", 13, SUBTLE, "sans-serif", 6); return; }
        for (final Intel.Suggestion s : sug) {
            label(c, L(s.label) + ":  " + n(s.from) + "  →  " + n(s.to), 14, TEXT, "sans-serif-medium", 12);
            label(c, F("Takes %s of %s rides (now %s) and lifts ₹/km from %s to %s.",
                String.valueOf(s.after.accepted), String.valueOf(s.after.offers), String.valueOf(s.before.accepted),
                String.format(Locale.US, "%.1f", s.before.perKm()), String.format(Locale.US, "%.1f", s.after.perKm())), 12, SUBTLE, "sans-serif", 2);
            Button b = button(c, F("Use %s", n(s.to)), false, 8);
            b.setOnClickListener(v -> { sp.edit().putString(s.key, n(s.to)).apply(); Toast.makeText(this, L("Saved"), Toast.LENGTH_SHORT).show(); money(); });
        }
    }

    void smartWhatIf(final LinearLayout c) {
        divider(c, 14);
        final LinearLayout body = col();
        body.setVisibility(View.GONE);
        Button open = button(c, "Try a rule change", false, 14);
        c.addView(body, new LinearLayout.LayoutParams(-1, -2));
        open.setOnClickListener(v -> body.setVisibility(body.getVisibility() == View.GONE ? View.VISIBLE : View.GONE));
        label(body, "See how your saved offers would have gone with other rules. Nothing is changed.", 12, SUBTLE, "sans-serif", 10);
        LinearLayout two = row();
        LinearLayout l = col(), r = col();
        final EditText fare = field(l, "Minimum fare (₹)", "", sp.getString("fare", ""), InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL, 6);
        final EditText pk = field(r, "Minimum ₹ per km", "", sp.getString("perkm", ""), InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL, 6);
        r.setPadding(dp(10), 0, 0, 0);
        two.addView(l, weight()); two.addView(r, weight());
        body.addView(two, new LinearLayout.LayoutParams(-1, -2));
        final TextView out = label(body, "", 13, TEXT, "sans-serif", 10);
        Button go = button(body, "Test these rules", true, 10);
        go.setOnClickListener(v -> {
            out.setText(L("Working…"));
            final Map<String, String> ch = new java.util.HashMap<>();
            ch.put("fare", fare.getText().toString().trim().isEmpty() ? "0" : fare.getText().toString().trim());
            ch.put("perkm", pk.getText().toString().trim().isEmpty() ? "0" : pk.getText().toString().trim());
            final Context ctx = this;
            new Thread(() -> {
                List<Intel.Offer> offers = Store.get(ctx).recent(2000);
                final Intel.Result now = Intel.replay(sp, new java.util.HashMap<String, String>(), offers), then = Intel.replay(sp, ch, offers);
                runOnUiThread(() -> out.setText(offers.size() < 5 ? L("Not enough offers saved yet.") :
                    F("Out of %s saved offers:\nYour rules now: %s rides, ₹%s, ₹%s/km.\nThese rules: %s rides, ₹%s, ₹%s/km.",
                        String.valueOf(then.offers), String.valueOf(now.accepted), String.valueOf(Math.round(now.fare)), String.format(Locale.US, "%.1f", now.perKm()),
                        String.valueOf(then.accepted), String.valueOf(Math.round(then.fare)), String.format(Locale.US, "%.1f", then.perKm()))
                    + "\n" + L("Daily limits, break mode and distance from base are not replayed.")));
            }).start();
        });
    }

    static {   // headings and buttons of the new cards (not yet reviewed by native speakers, like the other translations)
        I18n.a("Smart guidance", "स्मार्ट सलाह", "స్మార్ట్ సూచనలు");
        I18n.a("Today's outlook", "आज का अनुमान", "ఈ రోజు అంచనా");
        I18n.a("Busy hours", "व्यस्त समय", "రద్దీ సమయాలు");
        I18n.a("Good places to wait", "रुकने के अच्छे स्थान", "వేచి ఉండటానికి మంచి ప్రదేశాలు");
        I18n.a("Suggestions", "सुझाव", "సూచనలు");
        I18n.a("Try a rule change", "नियम बदलकर देखें", "నియమాన్ని మార్చి చూడండి");
        I18n.a("Test these rules", "ये नियम जाँचें", "ఈ నియమాలను పరీక్షించండి");
        I18n.a("Cloud backup", "क्लाउड बैकअप", "క్లౌడ్ బ్యాకప్");
        I18n.a("Set up cloud backup", "क्लाउड बैकअप सेट करें", "క్లౌడ్ బ్యాకప్ సెటప్ చేయండి");
        I18n.a("Back up now", "अभी बैकअप लें", "ఇప్పుడే బ్యాకప్ చేయండి");
        I18n.a("Restore from cloud", "क्लाउड से पुनर्स्थापित करें", "క్లౌడ్ నుండి పునరుద్ధరించండి");
        I18n.a("Most likely", "सबसे संभावित", "ఎక్కువగా అవకాశం");
    }

    // ---------- insights: simple averages over the stored rides (an estimate, not a model) ----------
    void insights(LinearLayout root) {
        section(root, "Insights", null, null);
        LinearLayout c = card(root, 12);
        Map<Long, Double> perDay = new java.util.TreeMap<>();
        double[] hourFare = new double[24];
        Calendar cal = Calendar.getInstance();
        long today = midnight();
        for (Ride x : parseRides(sp)) {
            cal.setTimeInMillis(x.t);
            cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0);
            long d = cal.getTimeInMillis();
            perDay.put(d, (perDay.containsKey(d) ? perDay.get(d) : 0) + x.fare);
            cal.setTimeInMillis(x.t);
            hourFare[cal.get(Calendar.HOUR_OF_DAY)] += x.fare;
        }
        label(c, "Best pickup areas", 14, TEXT, "sans-serif-medium", 0);
        zoneRows(c, false);
        label(c, "Busy around this hour", 14, TEXT, "sans-serif-medium", 14);
        zoneRows(c, true);
        label(c, "Tap an area to open it in Maps. Areas come from the pickups of rides you accepted.", 12, SUBTLE, "sans-serif", 8);
        divider(c, 12);
        if (perDay.size() < 3) { label(c, "Not enough rides yet. Insights appear after 3 days of rides.", 13, SUBTLE, "sans-serif", 0); return; }
        Integer[] hs = new Integer[24];
        for (int i = 0; i < 24; i++) hs[i] = i;
        Arrays.sort(hs, (a, b) -> Double.compare(hourFare[b], hourFare[a]));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 3 && hourFare[hs[i]] > 0; i++) {
            int h = hs[i];
            sb.append(i > 0 ? "  ·  " : "").append(h % 12 == 0 ? 12 : h % 12).append(h < 12 ? " AM" : " PM");
        }
        label(c, L("Best hours") + ": " + sb, 14, TEXT, "sans-serif", 6);
        label(c, "Estimate from your past rides.", 12, SUBTLE, "sans-serif", 6);
    }

    static boolean unlocked = false;
    static final Safety.Lock pinLock = new Safety.Lock();   // five wrong tries, then 30 seconds of waiting
    AlertDialog pinDlg;
    void askPin() {
        final String pin = sp.getString("pin", "");
        if (pin.isEmpty() || unlocked) return;
        if (pinDlg != null && pinDlg.isShowing()) return;   // already asking
        final EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pinDlg = new AlertDialog.Builder(this).setTitle(L("Enter your PIN")).setView(e).setCancelable(false)
            .setPositiveButton(L("Unlock"), (d, w) -> {
                pinDlg = null;
                long now = System.currentTimeMillis();
                if (pinLock.locked(now)) { Toast.makeText(this, L("Too many tries. Wait") + " " + pinLock.secondsLeft(now) + " s", Toast.LENGTH_SHORT).show(); askPin(); return; }
                String typed = e.getText().toString();
                if (Safety.check(typed, pin)) {
                    pinLock.ok();
                    unlocked = true;
                    if (Safety.needsUpgrade(pin)) sp.edit().putString("pin", Safety.make(typed)).apply();   // an older PIN is stored the new way once it works
                } else { pinLock.failed(now); askPin(); }
            })
            .setNegativeButton(L("Exit"), (d, w) -> finish()).show();
    }
    @Override protected void onStop() { super.onStop(); unlocked = false; }

    void setBaseHere() {
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION}, 1);
            Toast.makeText(this, L("Allow location, then tap again"), Toast.LENGTH_LONG).show();
            return;
        }
        android.location.Location l = AcceptService.lastLocation(this);
        if (l == null) { Toast.makeText(this, L("No location yet. Turn on GPS and try again."), Toast.LENGTH_LONG).show(); return; }
        sp.edit().putString("base_lat", String.valueOf(l.getLatitude())).putString("base_lon", String.valueOf(l.getLongitude())).apply();
        Toast.makeText(this, L("Base saved"), Toast.LENGTH_SHORT).show();
    }

    void settingsMenu(boolean adv) {
        LinearLayout root = newPage();
        final int[] order = adv ? ADV_ORDER : ORDER;
        if (adv) {
            LinearLayout head = row();
            FrameLayout backBtn = badge(R.drawable.ic_chevron_right, SURFACE, TEXT, 40, LINE);
            backBtn.setRotation(180);
            backBtn.setContentDescription(L("Back"));
            backBtn.setOnClickListener(v -> { settingsPage = -1; settings(); });
            head.addView(backBtn);
            TextView ttl = tv("Advanced", 20, TEXT, "sans-serif-medium");
            ttl.setPadding(dp(12), 0, 0, 0);
            head.addView(ttl, weight());
            root.addView(head);
            label(root, "Optional settings. The defaults work well for most drivers.", 14, SUBTLE, "sans-serif", 12);
        } else {
            label(root, "Settings", 24, TEXT, "sans-serif-medium", 0);
            label(root, "Choose which rides are accepted.", 14, SUBTLE, "sans-serif", 4);
        }
        LinearLayout c = card(root, 12);
        c.setPadding(dp(16), dp(4), dp(16), dp(4));
        for (int o = 0; o < order.length; o++) {
            final int i = order[o], idx = i;
            if (o > 0) divider(c, 0);
            LinearLayout r = row();
            r.setPadding(0, dp(10), 0, dp(10));
            r.addView(badge(SECTION_ICONS[i], ACCENT_SOFT, ACCENT_FG, 38, 0));
            LinearLayout t = col();
            t.setPadding(dp(12), 0, dp(8), 0);
            label(t, SECTIONS[i], 15, TEXT, "sans-serif-medium", 0);
            label(t, sectionSummary(i), 12, SUBTLE, "sans-serif", 0);
            r.addView(t, weight());
            ImageView chev = new ImageView(this);
            chev.setImageResource(R.drawable.ic_chevron_right);
            chev.setColorFilter(SUBTLE);
            r.addView(chev, new LinearLayout.LayoutParams(dp(24), dp(24)));
            r.setOnClickListener(v -> { settingsPage = idx; settings(); });
            c.addView(r, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    void settingsSection(int i) {
        LinearLayout root = newPage();
        LinearLayout head = row();
        FrameLayout back = badge(R.drawable.ic_chevron_right, SURFACE, TEXT, 40, LINE);
        back.setRotation(180);
        back.setContentDescription(L("Back"));
        back.setOnClickListener(v -> { settingsPage = parentOf(i); settings(); });
        head.addView(back);
        TextView title = tv(SECTIONS[i], 20, TEXT, "sans-serif-medium");
        title.setPadding(dp(12), 0, 0, 0);
        head.addView(title, weight());
        root.addView(head);
        LinearLayout c = card(root, 12);
        int num = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL;
        final Runnable[] save = new Runnable[1];
        final boolean[] redraw = {false};

        switch (i) {
            case 0: {
                final EditText[] f = new EditText[4]; // fare, pickup limit, drop limit, earnings per km
                label(c, "Distance unit", 14, TEXT, "sans-serif-medium", 0);
                segmented(c, new String[]{"Kilometers", "Meters"}, meters(sp) ? 1 : 0, 8, k -> {
                    saveBasic(f); // keep what was typed (in the unit shown until now), then redraw with values converted
                    sp.edit().putString("dist_unit", k == 1 ? "m" : "km").apply();
                    settingsSection(0);
                });
                f[0] = field(c, "Minimum fare (₹)", "Rides below this fare are skipped. Use 0 for no limit.", sp.getString("fare", "0"), num, 16);
                f[1] = field(c, F("Maximum pickup distance (%s)", unitName(sp)), "Rides with a farther pickup are skipped. Use 0 for no limit.", n2(toUi(sp, pref(sp, "dist", 0))), num, 16);
                f[2] = field(c, F("Maximum drop distance (%s)", unitName(sp)), "Rides that go farther than this are skipped. Use 0 for no limit.", n2(toUi(sp, pref(sp, "dropmax", 0))), num, 16);
                f[3] = field(c, "Minimum earnings per km (₹)", "Skips rides that pay less per km. Use 0 for no limit.", sp.getString("perkm", "0"), num, 16);
                label(c, "More filters are under Settings, Advanced.", 13, SUBTLE, "sans-serif", 12);
                save[0] = () -> saveBasic(f);
                break;
            }
            case 15: { // Advanced: fare and trip limits
                EditText rlo = field(c, "Reject fares from (₹)", "Rides with a fare inside this range are skipped. Needs both values; use 0 for no range.", sp.getString("rejlo", "0"), num, 0);
                EditText rhi = field(c, "Reject fares up to (₹)", "Upper end of the reject range, for example 60 to 80.", sp.getString("rejhi", "0"), num, 16);
                EditText mxf = field(c, "Maximum fare (₹)", "Rides above this fare are skipped. Use 0 for no limit.", sp.getString("maxfare", "0"), num, 16);
                EditText mnt = field(c, F("Minimum trip distance, pickup + drop (%s)", unitName(sp)), "Skips short rides. Use 0 for no limit.", n2(toUi(sp, pref(sp, "mintrip", 0))), num, 16);
                EditText mxt = field(c, F("Maximum trip distance, pickup + drop (%s)", unitName(sp)), "Skips long rides. Use 0 for no limit.", n2(toUi(sp, pref(sp, "maxtrip", 0))), num, 16);
                EditText mxm = field(c, "Maximum ride time (minutes)", "Skips rides the app says take longer. Use 0 for no limit.", sp.getString("maxmins", "0"), num, 16);
                save[0] = () -> sp.edit().putString("rejlo", rlo.getText().toString()).putString("rejhi", rhi.getText().toString())
                    .putString("maxfare", mxf.getText().toString()).putString("mintrip", n4(fromUi(sp, parse(mnt))))
                    .putString("maxtrip", n4(fromUi(sp, parse(mxt)))).putString("maxmins", mxm.getText().toString()).apply();
                break;
            }
            case 16: { // Advanced: profit and daily limits
                EditText pr = field(c, "Minimum profit per ride (₹)", "Fare minus fuel. Uses your petrol price and mileage. Use 0 for no limit.", sp.getString("minprofit", "0"), num, 0);
                EditText pk = field(c, "Minimum profit per km (₹)", "Fare minus fuel, per km of pickup + drop. Use 0 for no limit.", sp.getString("minnetkm", "0"), num, 16);
                EditText ph = field(c, "Minimum profit per hour (₹)", "Fare minus fuel, over the ride time. Use 0 for no limit.", sp.getString("minhr", "0"), num, 16);
                EditText dr = field(c, "Daily ride limit", "Stops accepting after this many rides today. Use 0 for no limit.", sp.getString("dayrides", "0"), num, 16);
                EditText dk = field(c, F("Daily distance limit (%s)", unitName(sp)), "Stops accepting after this much pickup + drop today. Use 0 for no limit.", n2(toUi(sp, pref(sp, "daykm", 0))), num, 16);
                save[0] = () -> sp.edit().putString("minprofit", pr.getText().toString()).putString("minnetkm", pk.getText().toString())
                    .putString("minhr", ph.getText().toString()).putString("dayrides", dr.getText().toString())
                    .putString("daykm", n4(fromUi(sp, parse(dk)))).apply();
                break;
            }
            case 17: { // Advanced: on/off switches
                CheckBox goStrict = check("Only accept rides that match Go To", sp.getBoolean("goto_strict", false));
                CheckBox stayStrict = check("Only accept rides inside Stay In", sp.getBoolean("stay_strict", false));
                CheckBox orMode = check("Accept if the minimum fare OR the minimum earnings per km is met", sp.getBoolean("or_mode", false));
                CheckBox goalStop = check("Pause auto-accept when the daily goal is reached", sp.getBoolean("goal_stop", false));
                CheckBox onehand = check("One-hand layout (main controls at the bottom)", sp.getBoolean("onehand", false));
                CheckBox notif = check("Pause and resume notification", sp.getBoolean("notif", true));
                CheckBox summary = check("Daily summary at 9 PM", sp.getBoolean("summary", true));
                for (CheckBox x : new CheckBox[]{goStrict, stayStrict, orMode}) c.addView(x, new LinearLayout.LayoutParams(-1, -2));
                label(c, "With the OR switch off, both the fare and the per-km minimums must be met. All other filters always apply.", 13, SUBTLE, "sans-serif", 0);
                for (CheckBox x : new CheckBox[]{goalStop, onehand, notif, summary}) c.addView(x, new LinearLayout.LayoutParams(-1, -2));
                save[0] = () -> {
                    redraw[0] = onehand.isChecked() != sp.getBoolean("onehand", false);
                    sp.edit().putBoolean("goto_strict", goStrict.isChecked()).putBoolean("stay_strict", stayStrict.isChecked())
                        .putBoolean("or_mode", orMode.isChecked()).putBoolean("goal_stop", goalStop.isChecked())
                        .putBoolean("onehand", onehand.isChecked()).putBoolean("notif", notif.isChecked())
                        .putBoolean("summary", summary.isChecked()).apply();
                    if (notif.isChecked() || summary.isChecked()) askNotificationPermission();
                    scheduleSummary(this);
                };
                break;
            }
            case 1: {
                CheckBox goOn = check("Go To: prefer rides heading to my areas", sp.getBoolean("goto_on", false));
                c.addView(goOn);
                EditText goAreas = field(c, "Go To areas", "Comma-separated place names that appear in drop addresses, for example Kukatpally, KPHB.", sp.getString("goto_areas", ""), InputType.TYPE_CLASS_TEXT, 4);
                button(c, "Pick on the map", false, 4).setOnClickListener(v -> { save[0].run(); startActivity(new Intent(this, AvoidMapActivity.class).putExtra("mode", "goto_areas")); });
                divider(c, 12);
                CheckBox stayOn = check("Stay In: prefer rides inside my area", sp.getBoolean("stay_on", false));
                LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2);
                sl.topMargin = dp(12);
                c.addView(stayOn, sl);
                EditText stayAreas = field(c, "Stay In areas", "Place names. Both the pickup and the drop must be inside.", sp.getString("stay_areas", ""), InputType.TYPE_CLASS_TEXT, 4);
                button(c, "Pick on the map", false, 4).setOnClickListener(v -> { save[0].run(); startActivity(new Intent(this, AvoidMapActivity.class).putExtra("mode", "stay_areas")); });
                divider(c, 16);
                label(c, "Areas to avoid", 16, TEXT, "sans-serif-medium", 14);
                label(c, "Rides picked up in these areas, or dropping in them, are not auto-accepted. Pick them on a map.", 13, SUBTLE, "sans-serif", 4);
                CheckBox avPick = check("Avoid pickups in these areas", sp.getBoolean("avoid_pick", true));
                CheckBox avDrop = check("Avoid drops in these areas", sp.getBoolean("avoid_drop", true));
                c.addView(avPick);
                c.addView(avDrop);
                List<Avoid.Zone> avZones = Avoid.parse(sp.getString("avoid", ""));
                for (int zi = 0; zi < avZones.size(); zi++) {
                    final int idx = zi;
                    Avoid.Zone z = avZones.get(zi);
                    LinearLayout zr = row();
                    zr.setMinimumHeight(dp(48));
                    zr.addView(tv(z.name + "  \u00b7  " + (z.radius >= 1000 ? n2(z.radius / 1000) + " km" : Math.round(z.radius) + " m"), 14, TEXT, "sans-serif-medium"), weight());
                    TextView rm = tv("Remove", 14, ACCENT_FG, "sans-serif-medium");
                    rm.setGravity(Gravity.CENTER_VERTICAL);
                    rm.setMinHeight(dp(48));
                    rm.setPadding(dp(8), 0, 0, 0);
                    rm.setOnClickListener(v -> { sp.edit().putString("avoid", Avoid.remove(sp.getString("avoid", ""), idx)).apply(); settings(); });
                    zr.addView(rm);
                    c.addView(zr, new LinearLayout.LayoutParams(-1, -2));
                }
                button(c, avZones.isEmpty() ? "Choose areas on the map" : "Add or change areas on the map", false, 8).setOnClickListener(v -> {
                    save[0].run(); // keep what was typed on this page before leaving it
                    startActivity(new Intent(this, AvoidMapActivity.class));
                });
                label(c, "Then prefer", 14, TEXT, "sans-serif-medium", 14);
                final int[] sortSel = {Math.max(0, Math.min(3, PrefsGuard.getInt(sp, "sort", 0)))};
                segmented(c, new String[]{"Nearest", "Best ₹/km", "Top fare", "Most kept"}, sortSel[0], 6, k -> sortSel[0] = k);
                label(c, "Priority: Go To first, then Stay In, then your choice below.", 13, SUBTLE, "sans-serif", 8);
                save[0] = () -> sp.edit().putBoolean("goto_on", goOn.isChecked()).putString("goto_areas", goAreas.getText().toString())
                    .putBoolean("stay_on", stayOn.isChecked()).putString("stay_areas", stayAreas.getText().toString())
                    .putBoolean("avoid_pick", avPick.isChecked()).putBoolean("avoid_drop", avDrop.isChecked())
                    .putInt("sort", sortSel[0]).apply();
                break;
            }
            case 2: {
                EditText delay = field(c, "Response delay (seconds)", "Wait this long before accepting.", n(pref(sp, "delay", 300) / 1000), num, 0);
                EditText near = field(c, F("Instant-accept radius (%s)", unitName(sp)), "Rides with pickup this close are accepted with no delay. Use 0 to turn off.", n2(toUi(sp, pref(sp, "near", 0))), num, 16);
                save[0] = () -> {
                    double secs = 0.3;
                    try { secs = Double.parseDouble(delay.getText().toString()); } catch (Exception ex) { /* keep default */ }
                    sp.edit().putString("delay", String.valueOf((long) (secs * 1000))).putString("near", n4(fromUi(sp, parse(near)))).apply();
                };
                break;
            }
            case 3: {
                String t0 = sp.getString("target", "8");
                EditText tBike = field(c, "Bike / scooty target (₹ per km)", "Rides at or above this are marked Worth it.", sp.getString("target_Bike", t0), num, 0);
                EditText tAuto = field(c, "Auto target (₹ per km)", "Rides at or above this are marked Worth it.", sp.getString("target_Auto", t0), num, 16);
                EditText tCar = field(c, "Car target (₹ per km)", "Rides at or above this are marked Worth it.", sp.getString("target_Car", t0), num, 16);
                save[0] = () -> sp.edit().putString("target_Bike", tBike.getText().toString()).putString("target_Auto", tAuto.getText().toString())
                    .putString("target_Car", tCar.getText().toString()).apply();
                break;
            }
            case 4: {
                label(c, "My vehicle", 14, TEXT, "sans-serif-medium", 0);
                final String veh = sp.getString("vehicle", "Bike");
                final int vi = Math.max(0, Arrays.asList(TYPES).indexOf(veh));
                segmented(c, VNAMES, vi, 8, k -> { save[0].run(); sp.edit().putString("vehicle", TYPES[k]).apply(); settingsSection(4); }); // each vehicle keeps its own mileage and target
                label(c, "Used when the ride type isn't shown on the request.", 13, SUBTLE, "sans-serif", 4);
                EditText petrol = field(c, "Fuel price (₹ per litre)", "Current fuel price in your city.", sp.getString("petrol", "105"), num, 16);
                EditText mile = field(c, "Mileage of my vehicle (km per litre)", "Used to work out fuel cost per km.", sp.getString("mile_" + veh, n(DEF_MILEAGE[vi])), num, 16);
                EditText tgt = field(c, "Target earnings per km (₹)", "Rides at or above this are marked Worth it.", sp.getString("target_" + veh, sp.getString("target", "8")), num, 16);
                save[0] = () -> sp.edit().putString("petrol", petrol.getText().toString()).putString("mile_" + veh, mile.getText().toString())
                    .putString("target_" + veh, tgt.getText().toString()).apply();
                break;
            }
            case 5: { // Advanced: the other vehicles, and the running costs
                EditText mBike = field(c, "Bike / scooty mileage (km per litre)", "Used to work out fuel cost per km.", sp.getString("mile_Bike", "45"), num, 0);
                EditText mAuto = field(c, "Auto mileage (km per litre)", "Used to work out fuel cost per km.", sp.getString("mile_Auto", "25"), num, 16);
                EditText mCar = field(c, "Car mileage (km per litre)", "Used to work out fuel cost per km.", sp.getString("mile_Car", "15"), num, 16);
                EditText fixed = field(c, "Monthly fixed costs (₹)", "EMI, insurance, phone plan. Spread evenly across the days in Money.", sp.getString("fixed", "0"), num, 16);
                EditText maint = field(c, "Running cost per km (₹)", "Maintenance, tyres, oil, wear. Added to fuel in every profit figure. Use 0 to ignore.", sp.getString("maint", "0"), num, 16);
                save[0] = () -> sp.edit().putString("mile_Bike", mBike.getText().toString()).putString("mile_Auto", mAuto.getText().toString())
                    .putString("mile_Car", mCar.getText().toString()).putString("fixed", fixed.getText().toString())
                    .putString("maint", maint.getText().toString()).apply();
                break;
            }
            case 6: {
                EditText goal = field(c, "Daily earnings goal (₹)", "Shows progress on the home screen. Use 0 to hide.", sp.getString("goal", "0"), num, 0);
                EditText hcap = field(c, "Daily hours limit (hours)", "Warns on Home when your working hours today reach this. It never stops a ride. Use 0 for no limit.", sp.getString("hours_cap", "4"), num, 16);
                CheckBox alert = check("Vibrate and beep for Worth it rides", sp.getBoolean("alert", true));
                CheckBox reject = check("Decline rides rated Low", sp.getBoolean("reject", false));
                CheckBox flash = check("Flash the screen for each ride", sp.getBoolean("flash", false));
                CheckBox vib = check("Vibrate differently for Average and Low", sp.getBoolean("vib_verdict", false));
                LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2);
                cl.topMargin = dp(12);
                c.addView(alert, cl);
                c.addView(vib, new LinearLayout.LayoutParams(-1, -2));
                c.addView(flash, new LinearLayout.LayoutParams(-1, -2));
                c.addView(reject, new LinearLayout.LayoutParams(-1, -2));
                label(c, "Taps Reject on Low rides. Off by default; a wrong match would lose you a ride.", 13, SUBTLE, "sans-serif", 0);
                save[0] = () -> sp.edit().putString("goal", goal.getText().toString()).putString("hours_cap", hcap.getText().toString()).putBoolean("alert", alert.isChecked())
                    .putBoolean("reject", reject.isChecked()).putBoolean("flash", flash.isChecked()).putBoolean("vib_verdict", vib.isChecked()).apply();
                break;
            }
            case 7: {
                label(c, "Language", 14, TEXT, "sans-serif-medium", 0);
                final String[] lang = {sp.getString("lang", "en")};
                Spinner langSpin = new Spinner(this);
                langSpin.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, LANG_NAMES));
                langSpin.setSelection(Math.max(0, Arrays.asList(LANGS).indexOf(lang[0])));
                langSpin.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                    @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { lang[0] = LANGS[pos]; }
                    @Override public void onNothingSelected(AdapterView<?> p) { }
                });
                c.addView(langSpin);
                CheckBox darkBox = check("Dark mode", sp.getBoolean("dark", false));
                CheckBox bubble = check("Show the floating Vamsify bubble over driver apps", sp.getBoolean("bubble", true));
                CheckBox trip = check("Show trip details after accepting", sp.getBoolean("trip", true));
                LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2);
                cl.topMargin = dp(12);
                c.addView(darkBox, cl);
                c.addView(bubble, new LinearLayout.LayoutParams(-1, -2));
                c.addView(trip, new LinearLayout.LayoutParams(-1, -2));
                save[0] = () -> {
                    redraw[0] = darkBox.isChecked() != sp.getBoolean("dark", false) || !lang[0].equals(sp.getString("lang", "en"));
                    sp.edit().putString("lang", lang[0]).putBoolean("dark", darkBox.isChecked())
                        .putBoolean("bubble", bubble.isChecked()).putBoolean("trip", trip.isChecked()).apply();
                };
                break;
            }
            case 9: { // chip style: every choice applies at once and the preview above updates
                final LinearLayout pv = col();
                HorizontalScrollView hs = new HorizontalScrollView(this);
                hs.setHorizontalScrollBarEnabled(false);
                hs.addView(pv);
                c.addView(hs);
                final Bitmap lb = logoBitmap();
                final Runnable[] refresh = new Runnable[1];
                refresh[0] = () -> {
                    pv.removeAllViews();
                    for (int v = 2; v >= 0; v--) {
                        ChipView cv = new ChipView(this, lb);
                        cv.bind(sampleCard(v), sp);
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                        lp.topMargin = dp(v == 2 ? 0 : 8);
                        pv.addView(cv, lp);
                    }
                };
                refresh[0].run();
                label(c, "Size", 14, TEXT, "sans-serif-medium", 14);
                segmented(c, new String[]{"Small", "Medium", "Large", "Extra large"}, Math.max(0, Math.min(3, PrefsGuard.getInt(sp, "chip_size", 1))), 6, k -> { sp.edit().putInt("chip_size", k).apply(); refresh[0].run(); });
                label(c, "Style", 14, TEXT, "sans-serif-medium", 12);
                segmented(c, ChipView.STYLES, Math.max(0, Math.min(3, PrefsGuard.getInt(sp, "chip_style", 1))), 6, k -> { sp.edit().putInt("chip_style", k).apply(); refresh[0].run(); });
                label(c, "See-through", 14, TEXT, "sans-serif-medium", 12);
                segmented(c, new String[]{"Solid", "Soft", "Faint"}, Math.max(0, Math.min(2, PrefsGuard.getInt(sp, "chip_alpha", 0))), 6, k -> { sp.edit().putInt("chip_alpha", k).apply(); refresh[0].run(); });
                label(c, "Position", 14, TEXT, "sans-serif-medium", 12);
                segmented(c, new String[]{"Automatic", "Beside the distance"}, Math.max(0, Math.min(1, PrefsGuard.getInt(sp, "chip_pos", 0))), 6, k -> sp.edit().putInt("chip_pos", k).apply());
                label(c, "You can also tap a chip on a ride card to move it between these positions.", 13, SUBTLE, "sans-serif", 6);
                CheckBox logoBox = check("Show the logo", sp.getBoolean("chip_logo", true));
                logoBox.setOnCheckedChangeListener((b, on) -> { sp.edit().putBoolean("chip_logo", on).apply(); refresh[0].run(); });
                LinearLayout.LayoutParams lcl = new LinearLayout.LayoutParams(-1, -2);
                lcl.topMargin = dp(10);
                c.addView(logoBox, lcl);
                CheckBox whyBox = check("Show why a ride isn't auto-accepted", sp.getBoolean("chip_why", true));
                whyBox.setOnCheckedChangeListener((b, on) -> { sp.edit().putBoolean("chip_why", on).apply(); refresh[0].run(); });
                c.addView(whyBox, new LinearLayout.LayoutParams(-1, -2));
                button(c, "Preview on a sample screen", false, 8).setOnClickListener(v -> {
                    if (AcceptService.instance == null) Toast.makeText(this, L("Turn on the service first"), Toast.LENGTH_LONG).show();
                    else startActivity(new Intent(this, SampleActivity.class));
                });
                save[0] = () -> { };
                break;
            }
            case 10: { // accessibility
                final int[] ts = {Math.max(0, Math.min(3, sp.contains("text_scale") ? PrefsGuard.getInt(sp, "text_scale", 0) : (sp.getBoolean("large", false) ? 1 : 0)))};
                label(c, "Text size", 14, TEXT, "sans-serif-medium", 0);
                segmented(c, new String[]{"Normal", "Large", "Larger", "Largest"}, ts[0], 6, k -> ts[0] = k);
                CheckBox hc = check("High contrast text", sp.getBoolean("hc", false));
                CheckBox cb = check("Colour-blind symbols on every rating", sp.getBoolean("cb_symbols", true));
                CheckBox taps = check("Bigger buttons and tap areas", sp.getBoolean("big_taps", false));
                CheckBox voice = check("Voice-first mode", sp.getBoolean("voice", false));
                LinearLayout.LayoutParams cl2 = new LinearLayout.LayoutParams(-1, -2);
                cl2.topMargin = dp(10);
                c.addView(hc, cl2);
                for (CheckBox x : new CheckBox[]{cb, taps, voice}) c.addView(x, new LinearLayout.LayoutParams(-1, -2));
                label(c, "Voice-first mode speaks every ride, every accept and every on/off change, and closes the trip card on its own.", 13, SUBTLE, "sans-serif", 4);
                label(c, "Spoken alerts", 14, TEXT, "sans-serif-medium", 14);
                final int[] speak = {Math.max(0, Math.min(2, PrefsGuard.getInt(sp, "speak", 0)))};
                segmented(c, new String[]{"Off", "Worth it only", "Every ride"}, speak[0], 6, k -> speak[0] = k);
                label(c, "Spoken in the app language when the phone has that voice; otherwise in English.", 13, SUBTLE, "sans-serif", 6);
                button(c, "Test the alerts", false, 12).setOnClickListener(v -> { // saves the choices above, then plays Worth it, Average, Low in turn
                    save[0].run();
                    AcceptService svc = AcceptService.instance;
                    if (svc == null) Toast.makeText(this, L("Turn on the service first"), Toast.LENGTH_LONG).show();
                    else { svc.testAlerts(testVerdict); testVerdict = (testVerdict + 2) % 3; }
                });
                save[0] = () -> {
                    redraw[0] = redraw[0] || ts[0] != Math.max(0, Math.min(3, sp.contains("text_scale") ? PrefsGuard.getInt(sp, "text_scale", 0) : (sp.getBoolean("large", false) ? 1 : 0)))
                        || hc.isChecked() != sp.getBoolean("hc", false) || taps.isChecked() != sp.getBoolean("big_taps", false);
                    sp.edit().putInt("text_scale", ts[0]).putBoolean("hc", hc.isChecked()).putBoolean("cb_symbols", cb.isChecked())
                        .putBoolean("big_taps", taps.isChecked())
                        .putBoolean("voice", voice.isChecked()).putInt("speak", speak[0]).apply();
                };
                break;
            }
            case 11: { // help
                label(c, "Quick guide", 16, TEXT, "sans-serif-medium", 0);
                numbered(c, 1, L("Turn on Vamsify under Accessibility settings."), 10);
                numbered(c, 2, L("Pick your driver apps and your filters in Settings."), 10);
                numbered(c, 3, L("Tap Try a sample ride on Home to see the chips."), 10);
                numbered(c, 4, L("Go online in your driver app and keep the screen on."), 10);
                label(c, "What the chip colours mean", 14, TEXT, "sans-serif-medium", 14);
                String[] legend = {"✓  " + L("Worth it") + ": " + L("pays at least your target per km."), "~  " + L("Average") + ": " + L("within 25% of your target."), "✕  " + L("Low") + ": " + L("pays well below your target.")};
                int[] lcol = {OK, 0xFFE0A800, WARN};
                for (int q = 0; q < 3; q++) {
                    TextView t = label(c, legend[q], 14, lcol[q], "sans-serif-medium", 6);
                    t.setTypeface(Typeface.DEFAULT_BOLD);
                }
                healthCard(root);
                button(root, "Fix my setup", true, 12).setOnClickListener(v -> fixSetup());
                button(root, "Replay the setup tour", false, 8).setOnClickListener(v -> { step = 0; settingsPage = -1; onboard(); });
                save[0] = () -> { };
                break;
            }
            case 12: {
                label(c, "Leave a box empty to use the normal filter. Distances are in " + unitName(sp) + ".", 13, SUBTLE, "sans-serif", 0);
                final EditText[][] tf = new EditText[3][3];
                final String[] pk = {"fare", "dist", "perkm"};
                final String[] names = {"Minimum fare (₹)", "Maximum pickup distance", "Minimum earnings per km (₹)"};
                for (int sI = 0; sI < 3; sI++) {
                    label(c, SLOT_NAMES[sI], 14, TEXT, "sans-serif-medium", 16);
                    for (int kI = 0; kI < 3; kI++) {
                        String raw = sp.getString("tp_" + SLOTS[sI] + "_" + pk[kI], "");
                        if (kI == 1 && !raw.isEmpty()) raw = n2(toUi(sp, Double.parseDouble(raw)));
                        tf[sI][kI] = field(c, names[kI], "", raw, num, 8);
                    }
                }
                save[0] = () -> {
                    SharedPreferences.Editor ed = sp.edit();
                    for (int sI = 0; sI < 3; sI++) for (int kI = 0; kI < 3; kI++) {
                        String v = tf[sI][kI].getText().toString().trim();
                        if (kI == 1 && !v.isEmpty()) v = n4(fromUi(sp, parse(tf[sI][kI])));
                        ed.putString("tp_" + SLOTS[sI] + "_" + pk[kI], v);
                    }
                    ed.apply();
                };
                break;
            }
            case 13: {
                EditText from = field(c, "Shift starts at (hour, 0-23)", "Auto-accept only runs between the start and end hours. Leave both empty for all day.", sp.getString("shift_from", ""), num, 0);
                EditText to = field(c, "Shift ends at (hour, 0-23)", "", sp.getString("shift_to", ""), num, 8);
                EditText hrs = field(c, "Daily working hours limit", "Stops accepting this many hours after your first ride today. Use 0 for no limit.", sp.getString("maxhrs", "0"), num, 16);
                EditText cool = field(c, "Pause after each accept (seconds)", "Prevents accepting two rides at once. Default 4.", sp.getString("cool", "4"), num, 16);
                EditText rad = field(c, F("Stay within (%s) of my base", unitName(sp)), "Skips rides when your phone is farther than this from your base. Use 0 for no limit.", n2(toUi(sp, pref(sp, "radius", 0))), num, 16);
                button(c, sp.getString("base_lat", "").isEmpty() ? "Set my base to where I am now" : "Update my base to where I am now", false, 8).setOnClickListener(v -> setBaseHere());
                EditText score = field(c, "Minimum ride score (0-100)", "Score compares profit per km with your target; the target itself scores 50. Use 0 for no limit.", sp.getString("minscore", "0"), num, 16);
                EditText pin = field(c, "New app PIN (digits)", sp.getString("pin", "").isEmpty() ? "Asks for this PIN when the app opens." : "A PIN is set. Leave empty to keep it.", "", num, 16);
                if (!sp.getString("pin", "").isEmpty()) button(c, "Remove PIN", false, 8).setOnClickListener(v -> { sp.edit().remove("pin").apply(); settingsSection(13); });
                EditText brkEvery = field(c, "Remind me to take a break every (hours)", "Reminds you after this many hours of work without a break. Use 0 for none.", sp.getString("brk_every", "0"), num, 16);
                button(c, sp.getBoolean("break_on", false) ? "End break" : "Start break", false, 8).setOnClickListener(v -> { toggleBreak(); settingsSection(13); });
                label(c, L("Break time today") + ": " + breakMinutesToday() + " " + L("min") + (sp.getBoolean("break_on", false) ? "  ·  " + L("auto-accept is paused") : ""), 13, SUBTLE, "sans-serif", 6);
                save[0] = () -> sp.edit().putString("shift_from", from.getText().toString().trim()).putString("shift_to", to.getText().toString().trim())
                    .putString("maxhrs", hrs.getText().toString()).putString("cool", cool.getText().toString())
                    .putString("radius", n4(fromUi(sp, parse(rad)))).putString("minscore", score.getText().toString())
                    .putString("brk_every", brkEvery.getText().toString())
                    .putString("pin", pin.getText().toString().trim().isEmpty() ? sp.getString("pin", "") : Safety.make(pin.getText().toString().trim())).apply();
                break;
            }
            case 14: {
                label(c, "Filter profiles", 14, TEXT, "sans-serif-medium", 0);
                label(c, "Save your current filters, then switch between them in one tap.", 13, SUBTLE, "sans-serif", 4);
                for (int pn = 1; pn <= 3; pn++) {
                    final int n = pn;
                    LinearLayout r = row();
                    Button sv = button(r, "Save " + n, false, 8), ld = button(r, sp.getString("prof_" + n, "").isEmpty() ? "Empty" : "Load " + n, false, 8);
                    sv.setOnClickListener(v -> { saveProfile(n); Toast.makeText(this, L("Saved"), Toast.LENGTH_SHORT).show(); settingsSection(14); });
                    ld.setOnClickListener(v -> { if (loadProfile(n)) Toast.makeText(this, L("Loaded"), Toast.LENGTH_SHORT).show(); });
                    c.addView(r, new LinearLayout.LayoutParams(-1, -2));
                }
                label(c, "Backup", 14, TEXT, "sans-serif-medium", 16);
                label(c, "Share everything (settings, rides, money) as text, and paste it back to restore.", 13, SUBTLE, "sans-serif", 4);
                button(c, "Share backup", false, 8).setOnClickListener(v -> {
                    Intent it = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, backupText());
                    startActivity(Intent.createChooser(it, "Backup"));
                });
                button(c, "Restore from backup", false, 8).setOnClickListener(v -> {
                    final EditText e = new EditText(this);
                    new AlertDialog.Builder(this).setMessage(L("Paste your backup")).setView(e)
                        .setNegativeButton(L("Cancel"), null)
                        .setPositiveButton(L("Restore"), (d, w) -> {
                            String err = restoreBackup(e.getText().toString());
                            Toast.makeText(this, err == null ? L("Restored") : L(err), Toast.LENGTH_SHORT).show();
                            if (err == null) recreate();
                        }).show();
                });
                cloudBackup(c);
                save[0] = () -> { };
                break;
            }
            default: {
                CheckBox[] boxes = appChecks(c);
                save[0] = () -> sp.edit().putString("pkgs", pkgsFrom(boxes)).apply();
            }
        }

        button(root, i == 11 ? "Done" : "Save changes", true, 16).setOnClickListener(v -> {
            save[0].run();
            if (i != 11) Toast.makeText(this, L("Changes saved"), Toast.LENGTH_SHORT).show();
            if (redraw[0]) { recreate(); return; }
            settingsPage = parentOf(i);
            settings();
        });
    }

    // =====================================================================
    // shell
    // =====================================================================
    @Override protected void onCreate(Bundle b) {
        sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        PrefsGuard.sanitize(sp); // repair settings saved with another type by an older version
        applyTheme(sp);
        setTheme(dark ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(b);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(SURFACE);
        getWindow().getDecorView().setSystemUiVisibility(dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            | (Build.VERSION.SDK_INT >= 26 ? View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0));

        LinearLayout frame = col();
        content = new FrameLayout(this);
        frame.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));

        bottom = col();
        nav = new LinearLayout(this);
        nav.setBackgroundColor(SURFACE); // flat bar; the open tab gets a yellow indicator
        nav.setPadding(dp(8), dp(4), dp(8), dp(4));
        View navLine = new View(this);
        navLine.setBackgroundColor(LINE);
        bottom.addView(navLine, new LinearLayout.LayoutParams(-1, dp(1)));
        String[] names = {"Home", "History", "Earnings", "Settings"};
        int[] icons = {R.drawable.ic_home, R.drawable.ic_history, R.drawable.ic_wallet, R.drawable.ic_settings};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout item = col();
            item.setGravity(Gravity.CENTER);
            item.setPadding(0, dp(8), 0, dp(8)); // tall enough for a 48dp touch target
            ImageView ic = new ImageView(this);
            ic.setImageResource(icons[i]);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(24), dp(24));
            il.gravity = Gravity.CENTER_HORIZONTAL;
            item.addView(ic, il);
            TextView t = tv(names[i], 12, SUBTLE, "sans-serif-medium");
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(2), 0, 0);
            item.addView(t, new LinearLayout.LayoutParams(-1, -2));
            item.setOnClickListener(v -> { detailT = 0; if (idx == 3) settingsPage = -1; show(idx); });
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(0, -2, 1);
            nl.leftMargin = nl.rightMargin = dp(3);
            nav.addView(item, nl);
        }
        bottom.addView(nav, new LinearLayout.LayoutParams(-1, -2));
        frame.addView(bottom, new LinearLayout.LayoutParams(-1, -2));
        setContentView(frame);
        scheduleSummary(this);
        if (sp.getBoolean("onboarded", false)) show(0); else onboard();
    }

    /** Back goes up one level: settings page to the settings list, any tab to Home, a setup step to the previous one. Only Home exits. */
    @Override public void onBackPressed() {
        if (!sp.getBoolean("onboarded", false)) {          // first-run setup
            if (step > 0) { step--; onboard(); return; }
            super.onBackPressed();
            return;
        }
        if (tab == 3 && settingsPage >= 0) { settingsPage = parentOf(settingsPage); settings(); return; }
        if (tab == 1 && detailT > 0) { detailT = 0; history(); return; }
        if (tab != 0) { show(0); return; }
        super.onBackPressed();
    }

    @Override protected void onResume() {
        super.onResume();
        if (sp.getBoolean("onboarded", false)) show(tab); else onboard(); // refresh service status and history
        askPin(); // every time the app comes to the front, not only when it starts (onStop locks it again)
    }
}
