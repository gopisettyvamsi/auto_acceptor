package com.edvenswa.autoaccept;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The whole app UI, built in code: first-run intro, Home, Trips, Earnings, ride details, Settings and the Timetable.
 * Flat and calm: square corners, no gradients, no shadows, one 20dp screen margin, 16dp card padding, spacing in multiples of 8.
 */
public class MainActivity extends Activity {
    static final String PREFS = "p";
    static final String DEFAULT_PKGS = "com.rapido.rider,com.rapido.captain,com.ubercab.driver,com.olacabs.oladriver";
    // user-facing app names -> internal package ids (never shown on screen)
    static final String[][] APPS = {
        {"Rapido", "com.rapido.rider,com.rapido.captain"},
        {"Uber Driver", "com.ubercab.driver"},
        {"Ola Driver", "com.olacabs.oladriver"}};
    static final String[] LANGS = {"en", "hi", "te", "ta", "kn", "mr", "bn"};
    static final String[] LANG_NAMES = {"English", "\u0939\u093F\u0928\u094D\u0926\u0940", "\u0C24\u0C46\u0C32\u0C41\u0C17\u0C41",
        "\u0BA4\u0BAE\u0BBF\u0BB4\u0BCD", "\u0C95\u0CA8\u0CCD\u0CA8\u0CA1", "\u092E\u0930\u093E\u0920\u0940", "\u09AC\u09BE\u0982\u09B2\u09BE"};
    static final String[] TYPES = Engine.TYPES;
    static final String[] VNAMES = {"Bike / Scooty", "Auto", "Car"};
    static final Pattern BIKE = Pattern.compile("\\b(bike|scooty|scooter|moto)\\b");
    static final Pattern AUTO = Pattern.compile("\\bauto\\b");
    static final Pattern CAR = Pattern.compile("\\b(cab|car|sedan|suv|taxi|mini|prime)\\b");
    static final int NUM = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL;

    // ---------- colour tokens: every colour in the app (and in the overlays drawn by AcceptService) comes from here. All solid. ----------
    static int ACCENT, ON_PRIMARY, ACCENT_FG, ACCENT_SOFT, BG, SURFACE, LINE, TEXT, SUBTLE, WARN, WARN_SOFT, AMBER, THUMB_OFF, TRACK_OFF;
    static boolean dark = false;

    static void applyTheme(SharedPreferences sp) {
        dark = sp.getBoolean("dark", false);
        if (dark) {
            BG = 0xFF0B1210; SURFACE = 0xFF131D19; LINE = 0xFF2A3A34; TEXT = 0xFFEAF2EE; SUBTLE = 0xFFA9BBB3;
            ACCENT = 0xFF3DDBA5; ON_PRIMARY = 0xFF06130E; ACCENT_FG = 0xFF3DDBA5; ACCENT_SOFT = 0xFF173A2D;
            WARN = 0xFFFF8A80; WARN_SOFT = 0xFF3A1D1B; AMBER = 0xFFFFB454; THUMB_OFF = 0xFF8FA39A; TRACK_OFF = 0xFF2A3A34;
        } else {
            BG = 0xFFF6F8F7; SURFACE = 0xFFFFFFFF; LINE = 0xFFD7DFDB; TEXT = 0xFF0F1B17; SUBTLE = 0xFF4B5A54;
            ACCENT = 0xFF0F6B4F; ON_PRIMARY = 0xFFFFFFFF; ACCENT_FG = 0xFF0F6B4F; ACCENT_SOFT = 0xFFE3F1EB;
            WARN = 0xFFB3261E; WARN_SOFT = 0xFFFBE9E7; AMBER = 0xFF9A5B00; THUMB_OFF = 0xFF6B7A73; TRACK_OFF = 0xFFD7DFDB;
        }
    }

    SharedPreferences sp;
    FrameLayout content;
    LinearLayout nav, bottom, runBar;
    TextView runTitle, runHelp;
    Switch runSwitch;
    boolean paintingRun, inSettings;
    int tab = 0, step = 0, period = 0, tripPeriod = 0, pageTok = 0; // tab 0 Home, 1 Trips, 2 Earnings
    long detailT = 0;                                                  // the ride whose details are open; 0 = none
    final List<Runnable> savers = new ArrayList<>();

    // =====================================================================
    // model
    // =====================================================================
    static String appName(String pkg) {
        for (String[] a : APPS) if (a[1].contains(pkg)) return a[0];
        return "Driver app";
    }

    /** Ride type from the offer screen text; falls back to the rider's own vehicle. */
    static String rideType(SharedPreferences sp, String screen) {
        String s = screen.toLowerCase(Locale.ROOT);
        if (BIKE.matcher(s).find()) return "Bike";
        if (AUTO.matcher(s).find()) return "Auto";
        if (CAR.matcher(s).find()) return "Car";
        return sp.getString("vehicle", "Bike");
    }

    /** Fills in settings the rider has never set from assets/defaults.txt: the safety settings for everyone, the starting rule only on a fresh install. */
    static void applyDefaults(Context c, SharedPreferences sp) {
        try (java.io.InputStream in = c.getAssets().open("defaults.txt")) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[2048];
            for (int n; (n = in.read(buf)) > 0; ) bo.write(buf, 0, n);
            Map<String, Map<String, String>> d = Defaults.parse(bo.toString("UTF-8"));
            boolean fresh = !sp.contains("defaults_done") && !sp.getBoolean("onboarded", false);
            Map<String, String> want = new java.util.LinkedHashMap<>();
            if (d.get("always") != null) want.putAll(d.get("always"));
            if (fresh && d.get("new") != null) want.putAll(d.get("new"));
            SharedPreferences.Editor ed = sp.edit();
            for (Map.Entry<String, String> e : Defaults.missing(sp.getAll().keySet(), want).entrySet()) {
                if (PrefsGuard.BOOLEANS.contains(e.getKey())) ed.putBoolean(e.getKey(), Boolean.parseBoolean(e.getValue()));
                else ed.putString(e.getKey(), e.getValue());
            }
            ed.putString("defaults_done", "1").apply();
        } catch (Exception e) { Diag.err("ui:defaults", e); }
    }

    String diagnostics() {
        String v = "dev";
        try { String n = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; if (n != null) v = n; } catch (Exception e) { Diag.err("ui:version", e); }
        return Diag.report(sp.getString("diag_log", ""), v, Build.VERSION.SDK_INT, System.currentTimeMillis())
            + "\nevents seen: " + AcceptService.events + "\nservice connected: " + AcceptService.connected + "\n";
    }

    /** The last screen the service read, with names, addresses and numbers removed (safe to send for support). */
    String redacted() {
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
            return sp.getBoolean("diag", false) ? Redact.dump(sp.getString("dump", "nothing read yet"), p) : L("Turn on Diagnostics in Settings to see the last screen.");
        } catch (Exception e) { return "could not prepare the screen"; }
    }

    static class Ride {
        long t; String app, type; double fare; Double pickup, drop;
        int mins = -1; double bonus; String status = "", pickupAddr = "", dropAddr = "";
        double km() { return (pickup == null ? 0 : pickup) + (drop == null ? 0 : drop); }
        double perKm() { return Engine.perKm(fare, pickup, drop); }
        /** A ride is "ongoing" from the accept until the rider closes it, for at most three hours. */
        boolean ongoing() { return "ongoing".equals(status) && System.currentTimeMillis() - t < 3L * 3600 * 1000; }
        boolean cancelled() { return "cancelled".equals(status); }
        String state() { return cancelled() ? "Cancelled" : ongoing() ? "Ongoing" : "Completed"; }
    }

    static String clean(String s) { return s == null ? "" : s.replace('|', ' ').replace('\n', ' ').replace('\r', ' ').trim(); }

    /** Saves an accepted ride, newest first, capped at 1000: "time|app|fare|pickup|drop|type|mins|bonus|status|pickupAddr|dropAddr". */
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

    /** Rides that count towards earnings (cancelled rides are left out). */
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
            if (r.length < 5) continue;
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
            } catch (Exception e) { Diag.err("ui:skip-bad-record", e); }
        }
        return out;
    }

    /** Skipped rides: one per line "time|reason|fare", newest first, capped at 300. */
    static void addSkip(SharedPreferences sp, String reason, double fare) {
        String rec = System.currentTimeMillis() + "|" + reason.replace('|', ' ').replace('\n', ' ') + "|" + fare;
        String[] old = sp.getString("skips", "").split("\n");
        StringBuilder sb = new StringBuilder(rec);
        for (int i = 0; i < Math.min(old.length, 299); i++) if (!old[i].isEmpty()) sb.append('\n').append(old[i]);
        sp.edit().putString("skips", sb.toString()).apply();
    }

    static long midnight() { return midnight(0); }

    /** Midnight `back` days ago. */
    static long midnight(int back) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.DAY_OF_YEAR, -back);
        return c.getTimeInMillis();
    }

    static Notification.Builder noteBuilder(Context c) {
        if (Build.VERSION.SDK_INT >= 26) {
            ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE))
                .createNotificationChannel(new NotificationChannel("vamsify", "Vamsify", NotificationManager.IMPORTANCE_LOW));
            return new Notification.Builder(c, "vamsify");
        }
        return new Notification.Builder(c);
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

    float scale() { return new float[]{1f, 1.15f, 1.3f, 1.3f}[Math.max(0, Math.min(3, PrefsGuard.getInt(sp, "text_scale", 0)))]; }

    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    /** One corner radius for the whole app (cards, buttons, inputs, nav, bars); small chips clamp to a pill. */
    static final int RAD = 14;
    static boolean animOn = true;      // false when the system "Remove animations" setting is on
    static final android.view.animation.Interpolator EASE = new android.view.animation.DecelerateInterpolator(1.6f);
    boolean animNext;                  // the next page that is built fades and slides in
    final Map<String, Float> counted = new java.util.HashMap<>();
    int runColor, runLineColor; GradientDrawable runBg;

    GradientDrawable shape(int fill, int stroke) { return shapeR(fill, stroke, RAD); }

    GradientDrawable shapeR(int fill, int stroke, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill); g.setCornerRadius(dp(radiusDp));
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    void readAnimScale() {
        try { animOn = Settings.Global.getFloat(getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f; }
        catch (RuntimeException e) { animOn = true; }
        InsightsView.animate = animOn;
    }

    /** Press feedback: shrinks to 97% and dims slightly while a finger is down, then eases back. */
    void soft(View v) {
        v.setOnTouchListener((x, e) -> {
            if (!animOn) return false;
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) x.animate().scaleX(.97f).scaleY(.97f).alpha(.9f).setDuration(90).setInterpolator(EASE).start();
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) x.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(200).setInterpolator(EASE).start();
            return false;
        });
    }

    /** First draw of a new page: the page slides up 12dp and its cards fade in 30 ms apart. */
    void enter(final ScrollView sv, final LinearLayout root) {
        if (!animNext) return;
        animNext = false;
        if (!animOn) return;
        sv.setTranslationY(dp(12));
        sv.animate().translationY(0).setDuration(240).setInterpolator(EASE).start();
        root.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                root.getViewTreeObserver().removeOnPreDrawListener(this);
                int n = Math.min(root.getChildCount(), 9);
                for (int i = 0; i < n; i++) {
                    View c = root.getChildAt(i);
                    c.setAlpha(0f);
                    c.animate().alpha(1f).setStartDelay(30L * i).setDuration(220).setInterpolator(EASE).start();
                }
                return true;
            }
        });
    }

    /** Shows a number that counts up (from 0 the first time, from the last shown value after) when it changes. */
    void count(final TextView t, String key, double to, final java.util.function.DoubleFunction<String> fmt) {
        Float from = counted.put(key, (float) to);
        t.setText(fmt.apply(to));
        float f0 = from == null ? 0f : from;
        if (!animOn || f0 == (float) to) return;
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(f0, (float) to);
        a.setDuration(600); a.setInterpolator(EASE);
        a.addUpdateListener(x -> { if (t.isAttachedToWindow()) t.setText(fmt.apply((Float) x.getAnimatedValue())); });
        a.start();
    }

    /** Rounded dialog that fades in (the system dialog animation) with the theme colours. */
    AlertDialog soft(AlertDialog d) {
        d.show();
        d.getWindow().setBackgroundDrawable(new android.graphics.drawable.InsetDrawable(shape(SURFACE, LINE), dp(8)));
        return d;
    }

    /** Text: size in sp before the rider's text-size choice; medium = sans-serif-medium for titles and numbers. */
    TextView tv(String s, int size, int color, boolean medium) {
        TextView t = new TextView(this);
        t.setText(L(s)); t.setTextSize(size * scale()); t.setTextColor(color);
        t.setTypeface(Typeface.create(medium ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return t;
    }

    /** Adds a text view with a top margin in dp. */
    TextView label(ViewGroup p, String s, int size, int color, boolean medium, int top) {
        TextView t = tv(s, size, color, medium);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(top);
        p.addView(t, lp);
        return t;
    }

    LinearLayout row() { LinearLayout r = new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL); return r; }
    LinearLayout col() { LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); return c; }
    LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, -2, 1); }

    /** Equal-width cell for a row; every cell but the first has a 16dp gap on its left. */
    LinearLayout.LayoutParams cell(boolean first) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        if (!first) lp.leftMargin = dp(16);
        return lp;
    }

    LinearLayout card(ViewGroup root, int top) {
        LinearLayout c = col();
        c.setPadding(dp(16), dp(16), dp(16), dp(16));
        c.setBackground(shape(SURFACE, LINE));
        if (Build.VERSION.SDK_INT >= 21) c.setElevation(dp(2)); // a very soft lift; the hairline stays
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(top);
        root.addView(c, lp);
        return c;
    }

    void divider(ViewGroup box, int top, int bottom) {
        View d = new View(this);
        d.setBackgroundColor(LINE);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, dp(1));
        dl.topMargin = dp(top); dl.bottomMargin = dp(bottom);
        box.addView(d, dl);
    }

    LinearLayout newPage() {
        content.removeAllViews();
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout root = col();
        root.setPadding(dp(20), dp(16), dp(20), dp(24));
        sv.addView(root);
        content.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        savers.clear(); pageTok++;
        enter(sv, root);
        return root;
    }

    /** Screen heading (22) or a section title (16) with an optional plain action on the right. */
    void section(LinearLayout root, String title, String action, Runnable onAction, int top) {
        LinearLayout r = row();
        r.addView(tv(title, 16, TEXT, true), weight());
        if (action != null) {
            TextView a = tv(action, 14, ACCENT_FG, true);
            a.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
            a.setMinHeight(dp(48)); a.setMinWidth(dp(48));
            a.setOnClickListener(v -> onAction.run());
            r.addView(a);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(top); lp.bottomMargin = dp(8);
        root.addView(r, lp);
    }

    FrameLayout iconBtn(int res, int size, int fg, int bg, int stroke) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(shape(bg, stroke));
        ImageView i = new ImageView(this);
        i.setImageResource(res); i.setColorFilter(fg);
        i.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        f.addView(i, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return f;
    }

    static int vehicleIcon(String type) { return "Bike".equals(type) ? R.drawable.ic_bike : "Auto".equals(type) ? R.drawable.ic_auto : R.drawable.ic_car; }

    /** Low / Average / Worth it: a solid red / amber / green block with white text. */
    TextView chip(int v) {
        TextView t = tv(new String[]{"Low", "Average", "Worth it"}[v], 12, 0xFFFFFFFF, true);
        t.setBackground(shape(AcceptService.CHIP_BG[v], 0));
        t.setPadding(dp(8), dp(4), dp(8), dp(4));
        return t;
    }

    /** A small status block: solid fill, text on it. */
    TextView pill(String s, int fg, int bg) {
        TextView t = tv(s, 12, fg, true);
        t.setBackground(shape(bg, 0));
        t.setPadding(dp(8), dp(4), dp(8), dp(4));
        return t;
    }

    Switch toggle(boolean checked) {
        Switch s = new Switch(this);
        int[][] st = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(st, new int[]{ACCENT, THUMB_OFF}));
        s.setTrackTintList(new ColorStateList(st, new int[]{ACCENT_SOFT, TRACK_OFF}));
        s.setChecked(checked);
        return s;
    }

    /** A row with a title, an optional caption and a switch that saves straight to the setting. */
    Switch switchRow(LinearLayout p, String title, String caption, String key, boolean def, Runnable after) {
        LinearLayout r = row();
        r.setMinimumHeight(dp(48));
        LinearLayout t = col();
        t.addView(tv(title, 14, TEXT, true));
        if (caption != null) t.addView(tv(caption, 12, SUBTLE, false));
        r.addView(t, weight());
        Switch s = toggle(sp.getBoolean(key, def));
        s.setContentDescription(L(title));
        s.setOnCheckedChangeListener((v, c) -> { sp.edit().putBoolean(key, c).apply(); if (after != null) after.run(); });
        r.addView(s);
        r.setOnClickListener(v -> s.toggle());
        soft(r);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        p.addView(r, lp);
        return s;
    }

    CheckBox check(String text, boolean checked) {
        CheckBox c = new CheckBox(this);
        c.setText(L(text)); c.setChecked(checked); c.setTextSize(16 * scale()); c.setTextColor(TEXT); c.setMinHeight(dp(48));
        c.setButtonTintList(ColorStateList.valueOf(ACCENT_FG));
        return c;
    }

    /** A 48dp number box; the value is saved when it loses focus, when the page changes and when the app pauses. */
    EditText numInput(String key, String hint, Runnable changed) {
        final EditText e = new EditText(this);
        e.setId(View.generateViewId());
        e.setInputType(NUM); e.setSingleLine(true);
        e.setImeOptions(EditorInfo.IME_ACTION_DONE);
        String v = sp.getString(key, "");
        e.setText(Engine.pref(sp, key, 0) == 0 && !"delay_min".equals(key) ? "" : v);
        e.setHint(L(hint)); e.setHintTextColor(SUBTLE);
        e.setTextColor(TEXT); e.setTextSize(18 * scale());
        e.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        e.setBackground(shape(BG, LINE));
        e.setPadding(dp(12), 0, dp(12), 0);
        e.setMinHeight(dp(48));
        final Runnable save = () -> {
            String t = e.getText().toString().trim();
            if (!t.equals(sp.getString(key, "").equals("0") ? "" : sp.getString(key, ""))) {
                sp.edit().putString(key, t).apply();
                if (changed != null) changed.run();
            }
        };
        e.setOnFocusChangeListener((v1, has) -> { if (!has) save.run(); });
        e.setOnEditorActionListener((v1, a, ev) -> { if (a == EditorInfo.IME_ACTION_DONE) { save.run(); e.clearFocus(); } return false; });
        savers.add(save);
        return e;
    }

    /** Caption above a 48dp number box, in one grid cell. */
    LinearLayout field(String name, String key, String hint, int lines, Runnable changed) {
        LinearLayout c = col();
        TextView l = tv(name, 12, SUBTLE, true);
        l.setMinLines(lines);
        c.addView(l);
        EditText e = numInput(key, hint, changed);
        l.setLabelFor(e.getId());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(48));
        lp.topMargin = dp(8);
        c.addView(e, lp);
        return c;
    }

    /** Two or three fields in one equal-width row. */
    void fieldRow(LinearLayout p, int top, LinearLayout... cells) {
        LinearLayout r = new LinearLayout(this);
        for (int i = 0; i < cells.length; i++) r.addView(cells[i], cell(i == 0));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(top);
        p.addView(r, lp);
    }

    void flush() { for (Runnable r : new ArrayList<>(savers)) { try { r.run(); } catch (Exception e) { Diag.err("ui:save-field", e); } } }

    /** Buttons: primary = solid green, 56dp; secondary = outlined, 48dp. */
    Button button(LinearLayout p, String s, boolean primary, int top) {
        Button b = new Button(this);
        b.setText(L(s)); b.setAllCaps(false); b.setTextSize(16 * scale());
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setTextColor(primary ? ON_PRIMARY : ACCENT_FG);
        android.graphics.drawable.Drawable face = primary ? shape(ACCENT, 0) : shape(SURFACE, LINE);
        b.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x22000000), face, shape(0xFFFFFFFF, 0)));
        b.setStateListAnimator(null);
        b.setElevation(0);
        soft(b);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(primary ? 56 : 48));
        lp.topMargin = dp(top);
        p.addView(b, lp);
        return b;
    }

    /** Equal-width choices in one row; the chosen one has a solid green block. */
    void segmented(LinearLayout parent, String[] names, int sel, int top, java.util.function.IntConsumer pick) {
        LinearLayout seg = new LinearLayout(this);
        TextView[] o = new TextView[names.length];
        int[] cur = {sel};
        Runnable paint = () -> {
            for (int i = 0; i < o.length; i++) {
                boolean s = i == cur[0];
                o[i].setBackground(shape(s ? ACCENT : SURFACE, s ? ACCENT : LINE));
                o[i].setTextColor(s ? ON_PRIMARY : TEXT);
                o[i].setContentDescription(L(names[i]) + (s ? ", " + L("selected") : ""));
            }
        };
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            o[i] = tv(names[i], 14, TEXT, true);
            o[i].setGravity(Gravity.CENTER);
            o[i].setMinHeight(dp(48));
            o[i].setOnClickListener(v -> { cur[0] = idx; paint.run(); pick.accept(idx); });
            soft(o[i]);
            seg.addView(o[i], cell(i == 0));
            ((LinearLayout.LayoutParams) o[i].getLayoutParams()).leftMargin = i == 0 ? 0 : dp(8);
        }
        paint.run();
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2);
        sl.topMargin = dp(top);
        parent.addView(seg, sl);
    }

    /** Four or fewer equal columns of a number over a caption. */
    void stats(LinearLayout c, String[][] vals, int top) {
        LinearLayout r = new LinearLayout(this);
        for (int i = 0; i < vals.length; i++) {
            LinearLayout k = col();
            k.addView(tv(vals[i][0], 16, TEXT, true));
            k.addView(tv(vals[i][1], 12, SUBTLE, false));
            r.addView(k, cell(i == 0));
            ((LinearLayout.LayoutParams) k.getLayoutParams()).leftMargin = i == 0 ? 0 : dp(8);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(top);
        c.addView(r, lp);
    }

    void logoInto(ImageView v) {
        try (java.io.InputStream in = getAssets().open("logo.png")) {
            v.setImageBitmap(android.graphics.BitmapFactory.decodeStream(in));
        } catch (java.io.IOException ex) { Diag.err("ui:name-only", ex); }
    }

    String signed(double v) { return (v < 0 ? "\u2212\u20B9" : "\u20B9") + Math.abs(Math.round(v)); }

    // =====================================================================
    // first run: welcome, service, driver apps
    // =====================================================================
    static final int ONB_STEPS = 3;

    void numbered(LinearLayout parent, int n, String text, int top) {
        LinearLayout r = row();
        TextView num = tv(String.valueOf(n), 14, ACCENT_FG, true);
        num.setGravity(Gravity.CENTER);
        num.setBackground(shapeR(ACCENT_SOFT, 0, 16));
        r.addView(num, new LinearLayout.LayoutParams(dp(32), dp(32)));
        TextView t = tv(text, 16, TEXT, false);
        t.setPadding(dp(16), 0, 0, 0);
        r.addView(t, weight());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(top);
        parent.addView(r, lp);
    }

    void onboard() {
        appBar.setVisibility(View.GONE); bottom.setVisibility(View.GONE); runBar.setVisibility(View.GONE);
        content.removeAllViews();
        LinearLayout shell = col();
        shell.setBackgroundColor(BG);

        LinearLayout dots = new LinearLayout(this);
        dots.setPadding(dp(20), dp(24), dp(20), 0);
        for (int s = 0; s < ONB_STEPS; s++) {
            View d = new View(this);
            d.setBackground(shapeR(s <= step ? ACCENT : LINE, 0, 2));
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(0, dp(4), 1);
            if (s > 0) dl.leftMargin = dp(8);
            dots.addView(d, dl);
        }
        shell.addView(dots, new LinearLayout.LayoutParams(-1, -2));

        ScrollView sv = new ScrollView(this);
        LinearLayout body = col();
        body.setPadding(dp(20), dp(32), dp(20), dp(24));
        sv.addView(body);
        shell.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        final Runnable[] next = new Runnable[1];
        String cta = "Continue";
        boolean on = AcceptService.connected;
        if (step == 0) {
            body.setGravity(Gravity.CENTER);
            sv.setFillViewport(true);
            ImageView hero = new ImageView(this);
            logoInto(hero);
            body.addView(hero, new LinearLayout.LayoutParams(dp(96), dp(96)));
            label(body, "Welcome to Vamsify", 28, TEXT, true, 32).setGravity(Gravity.CENTER);
            label(body, "Know which rides pay. Accept the right ones for you.", 16, SUBTLE, false, 16).setGravity(Gravity.CENTER);
            cta = "Get started";
            next[0] = () -> { step = 1; onboard(); };
        } else if (step == 1) {
            label(body, "Turn on the service", 28, TEXT, true, 0);
            label(body, "Vamsify reads ride requests on your screen. Nothing leaves your phone.", 16, SUBTLE, false, 8);
            LinearLayout st = card(body, 24);
            LinearLayout sr = row();
            sr.addView(iconBtn(on ? R.drawable.ic_check_circle : R.drawable.ic_error, 40, on ? ACCENT_FG : WARN, on ? ACCENT_SOFT : WARN_SOFT, 0));
            TextView sl = tv(on ? "Service is on" : "Service is off", 16, TEXT, true);
            sl.setPadding(dp(16), 0, 0, 0);
            sr.addView(sl, weight());
            st.addView(sr);
            LinearLayout steps = col();
            numbered(steps, 1, L("Tap the green button below."), 0);
            numbered(steps, 2, L("Open Installed apps and choose Vamsify."), 16);
            numbered(steps, 3, L("Switch it on."), 16);
            LinearLayout.LayoutParams stl = new LinearLayout.LayoutParams(-1, -2);
            stl.topMargin = dp(24);
            body.addView(steps, stl);
            label(body, "If it is greyed out: open App info, tap the menu at the top right and choose Allow restricted settings.", 12, SUBTLE, false, 24);
            if (!on) cta = "Open Accessibility settings";
            next[0] = () -> { if (AcceptService.connected) { step = 2; onboard(); } else startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); };
        } else {
            label(body, "Choose your driver apps", 28, TEXT, true, 0);
            label(body, "Vamsify only works inside the apps you select.", 16, SUBTLE, false, 8);
            LinearLayout c = card(body, 24);
            final CheckBox[] boxes = appChecks(c);
            cta = "Done";
            next[0] = () -> {
                sp.edit().putString("pkgs", pkgsFrom(boxes)).putBoolean("onboarded", true).apply();
                askNotificationPermission();
                show(0);
            };
        }

        LinearLayout foot = col();
        foot.setBackgroundColor(BG);
        foot.setPadding(dp(20), dp(8), dp(20), dp(16));
        button(foot, cta, true, 0).setOnClickListener(v -> next[0].run());
        if (step == 1 && !on) {
            TextView later = tv("Continue without it", 14, ACCENT_FG, true);
            later.setGravity(Gravity.CENTER); later.setMinHeight(dp(48));
            later.setOnClickListener(v -> { step = 2; onboard(); });
            foot.addView(later, new LinearLayout.LayoutParams(-1, -2));
        } else if (step > 0) {
            TextView back = tv("Back", 14, ACCENT_FG, true);
            back.setGravity(Gravity.CENTER); back.setMinHeight(dp(48));
            back.setOnClickListener(v -> { step--; onboard(); });
            foot.addView(back, new LinearLayout.LayoutParams(-1, -2));
        }
        shell.addView(foot, new LinearLayout.LayoutParams(-1, -2));
        content.addView(shell, new FrameLayout.LayoutParams(-1, -1));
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
    // Home
    // =====================================================================
    boolean driverAppInstalled() {
        for (String[] a : APPS)
            if (sp.getString("pkgs", DEFAULT_PKGS).contains(a[1].split(",")[0]))
                for (String p : a[1].split(","))
                    try { getPackageManager().getPackageInfo(p, 0); return true; } catch (Exception e) { Diag.err("ui:try-next", e); }
        return false;
    }

    /** Allowed when the system says so, or when the rider confirmed it (some makers never report their own "No restrictions" setting). */
    boolean batteryOk() {
        return sp.getBoolean("batt_ok", false) || ((PowerManager) getSystemService(POWER_SERVICE)).isIgnoringBatteryOptimizations(getPackageName());
    }

    /** One slim, dismissible row on Home; gone once allowed, confirmed or closed. Never a dialog. */
    void batteryRow(LinearLayout root) {
        if (batteryOk() || sp.getBoolean("batt_hide", false)) return;
        LinearLayout c = col();
        c.setPadding(dp(16), dp(8), dp(8), dp(8));
        c.setBackground(shape(SURFACE, LINE));
        LinearLayout top = row();
        LinearLayout t = col();
        t.addView(tv("Allow background use", 14, TEXT, true));
        t.addView(tv("So rides are not missed while the screen is off.", 12, SUBTLE, false));
        top.addView(t, weight());
        FrameLayout x = iconBtn(R.drawable.ic_close, 48, SUBTLE, SURFACE, 0);
        x.setContentDescription(L("Dismiss"));
        x.setOnClickListener(v -> { sp.edit().putBoolean("batt_hide", true).apply(); home(); });
        top.addView(x);
        c.addView(top);
        LinearLayout acts = row();
        TextView allow = tv("Allow", 14, ACCENT_FG, true), done = tv("I have allowed it", 14, ACCENT_FG, true);
        for (TextView a : new TextView[]{allow, done}) { a.setMinHeight(dp(48)); a.setGravity(Gravity.CENTER_VERTICAL); a.setPadding(0, 0, dp(24), 0); acts.addView(a); }
        allow.setOnClickListener(v -> openBatterySettings());
        done.setOnClickListener(v -> { sp.edit().putBoolean("batt_ok", true).apply(); home(); });
        c.addView(acts);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(16);
        root.addView(c, lp);
    }

    /** Settings line that always shows the state and re-opens the system screen. */
    void batteryStatus(LinearLayout p) {
        LinearLayout r = row();
        r.setMinimumHeight(dp(48));
        LinearLayout t = col();
        t.addView(tv("Background use", 14, TEXT, true));
        t.addView(tv(batteryOk() ? "Allowed" : "Not allowed. Tap to change.", 12, batteryOk() ? SUBTLE : WARN, false));
        r.addView(t, weight());
        r.setOnClickListener(v -> openBatterySettings());
        soft(r);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        p.addView(r, lp);
    }

    /** Opens the system screen where the rider allows background use. */
    void openBatterySettings() {
        Intent i;
        if (getPackageManager().checkPermission("android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", getPackageName()) == android.content.pm.PackageManager.PERMISSION_GRANTED)
            i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse("package:" + getPackageName()));
        else i = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
        try { startActivity(i); }
        catch (RuntimeException e) { Diag.err("ui:battery-screen", e); try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (RuntimeException e2) { Diag.err("ui:settings-screen", e2); } }
    }

    /** Only shown when something stops Vamsify from working; each line fixes itself when tapped. */
    void issuesBanner(LinearLayout p, boolean svc, boolean batt, boolean app, boolean read) {
        LinearLayout c = col();
        c.setPadding(dp(16), dp(16), dp(16), dp(16));
        c.setBackground(shape(WARN_SOFT, 0));
        c.addView(tv("Needs attention", 16, WARN, true));
        String[][] items = {
            {"Turn on the service", "Tap to open Accessibility settings."},
            {"", ""},
            {"Driver app not found", "No selected driver app is installed on this phone."},
            {"Some ride details are not read", "Recent ride cards often had no distance. The driver app may have changed."}};
        boolean[] ok = {svc, batt, app, read};
        for (int i = 0; i < 4; i++) {
            if (ok[i] || i == 1) continue;
            final int idx = i;
            LinearLayout r = col();
            r.setMinimumHeight(dp(48));
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.addView(tv(items[i][0], 14, TEXT, true));
            r.addView(tv(items[i][1], 12, SUBTLE, false));
            if (i == 0) r.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
            rl.topMargin = dp(8);
            c.addView(r, rl);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(16);
        p.addView(c, lp);
    }

    void home() {
        LinearLayout root = newPage();
        boolean svc = AcceptService.connected, batt = true, app = driverAppInstalled(), read = !Health.needsAttention(sp.getString("h_recent", ""));
        boolean running = sp.getBoolean("run", true), auto = sp.getBoolean("on", false);
        if (!(svc && app && read)) issuesBanner(root, svc, true, app, read);
        batteryRow(root);

        // ---- Auto-accept: the focal point
        LinearLayout cc = card(root, 0);
        LinearLayout r1 = row();
        r1.setMinimumHeight(dp(56));
        LinearLayout t1 = col();
        t1.addView(tv("Auto-accept", 16, TEXT, true));
        String gd = sp.getString("guard", ""), why;
        int whyColor = SUBTLE;
        if (!running) why = L("Start the app to turn this on");
        else if (auto && !gd.isEmpty()) { why = gd; whyColor = AMBER; }
        else if (auto) why = L("On. Taking rides that match your rules.");
        else why = L("Off. Rides are only rated.");
        TextView wt = tv("", 14, whyColor, false);
        wt.setText(why);
        t1.addView(wt);
        r1.addView(t1, weight());
        final Switch sw = toggle(auto);
        sw.setContentDescription(L("Auto-accept"));
        sw.setOnCheckedChangeListener((v, c) -> { sp.edit().putBoolean("on", c).apply(); v.post(this::home); });
        r1.addView(sw);
        r1.setOnClickListener(v -> sw.toggle());
        soft(r1);
        cc.addView(r1);
        if (!running) sw.setEnabled(false); // stopped: only this switch is locked; everything else stays usable

        ongoingCard(root);

        // ---- today
        double fare = 0, km = 0, fuel = 0; int cnt = 0;
        for (Ride x : parseRides(sp)) {
            if (x.t < midnight()) continue;
            cnt++; fare += x.fare; km += x.km(); fuel += Engine.costPerKm(sp, x.type) * x.km();
        }
        LinearLayout hero = card(root, 16);
        LinearLayout top = row();
        top.addView(tv("Today", 14, SUBTLE, true), weight());
        top.addView(tv(new SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(new Date()), 12, SUBTLE, false));
        hero.addView(top);
        count(label(hero, "", 36, TEXT, true, 4), "home_fare", fare, v -> "\u20B9" + Math.round(v));
        double goal = Engine.pref(sp, "goal", 0);
        if (goal > 0) {
            LinearLayout gr = row();
            gr.addView(tv("Daily goal", 12, SUBTLE, false), weight());
            gr.addView(tv(fare >= goal ? L("Goal reached") : "\u20B9" + Math.round(goal - fare) + " " + L("to go"), 12, fare >= goal ? ACCENT_FG : TEXT, true));
            LinearLayout.LayoutParams grl = new LinearLayout.LayoutParams(-1, -2);
            grl.topMargin = dp(8);
            hero.addView(gr, grl);
            LinearLayout track = new LinearLayout(this);
            track.setWeightSum(1f);
            track.setBackground(shapeR(LINE, 0, 4));
            View bar = new View(this);
            bar.setBackground(shapeR(ACCENT, 0, 4));
            track.addView(bar, new LinearLayout.LayoutParams(0, -1, (float) Math.min(1, fare / goal)));
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, dp(8));
            tl.topMargin = dp(8);
            hero.addView(track, tl);
        }
        divider(hero, 16, 16);
        stats(hero, new String[][]{
            {String.valueOf(cnt), cnt == 1 ? "Ride" : "Rides"},
            {km > 0 ? Engine.num(km, 1) : "\u2013", "Km"},
            {"\u20B9" + Math.round(fare - fuel), "You keep"},
            {km > 0 ? "\u20B9" + Engine.n(Math.rint(fare / km * 10) / 10) : "\u2013", "Per km"}}, 0);

        rulesCard(root, 16);
        recentRides(root);
    }

    /** The one filter: four numbers, a 2x2 grid, saved as they are typed. */
    void rulesCard(LinearLayout root, int top) {
        LinearLayout c = card(root, top);
        c.addView(tv("Your rules", 16, TEXT, true));
        final TextView sum = tv("", 12, SUBTLE, false);
        final Runnable upd = () -> {
            String s = Engine.summary(sp);
            sum.setText(s.isEmpty() ? L("No limits set. Every ride is accepted.") : L("Accepts rides") + " " + s);
        };
        upd.run();
        fieldRow(c, 16, field("Minimum fare (\u20B9)", "fare", "No limit", 1, upd), field("Minimum earning per km (\u20B9)", "perkm", "No limit", 1, upd));
        fieldRow(c, 16, field("Maximum pickup distance (km)", "dist", "No limit", 1, upd), field("Maximum drop distance (km)", "dropmax", "No limit", 1, upd));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2);
        sl.topMargin = dp(16);
        c.addView(sum, sl);
    }

    /** Home: the ride you accepted and have not closed yet. */
    void ongoingCard(LinearLayout root) {
        Ride on = null;
        for (Ride r : parseAllRides(sp)) if (r.ongoing()) { on = r; break; }
        if (on == null) return;
        final Ride x = on;
        LinearLayout c = card(root, 16);
        c.setBackground(shape(ACCENT_SOFT, ACCENT));
        LinearLayout r = row();
        LinearLayout t = col();
        t.addView(tv("Ongoing ride", 14, ACCENT_FG, true));
        String drop = x.dropAddr.isEmpty() ? "" : "  \u00B7  " + (x.dropAddr.length() > 30 ? x.dropAddr.substring(0, 30) + "\u2026" : x.dropAddr);
        t.addView(tv("\u20B9" + Math.round(x.fare) + drop, 16, TEXT, true));
        r.addView(t, weight());
        ImageView chev = new ImageView(this);
        chev.setImageResource(R.drawable.ic_chevron_right);
        chev.setColorFilter(ACCENT_FG);
        chev.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        r.addView(chev, new LinearLayout.LayoutParams(dp(24), dp(24)));
        c.addView(r);
        c.setOnClickListener(v -> openRide(x.t));
        c.setContentDescription(L("Ongoing ride") + ", \u20B9" + Math.round(x.fare));
    }

    /** Home: the last five accepted rides. */
    void recentRides(LinearLayout root) {
        int max = (int) Math.max(1, Engine.pref(sp, "home_recent", 5));
        section(root, "Recent rides", "See all trips", () -> show(1), 24);
        LinearLayout box = card(root, 0);
        List<Ride> rs = parseAllRides(sp);
        if (rs.isEmpty()) box.addView(tv("No rides accepted yet", 14, SUBTLE, false));
        SimpleDateFormat f = new SimpleDateFormat("d MMM, h:mm a", Locale.getDefault());
        for (int i = 0; i < Math.min(max, rs.size()); i++) {
            if (i > 0) divider(box, 0, 0);
            tripRow(box, rs.get(i), null, f);
        }
    }

    // =====================================================================
    // Trips: accepted and skipped rides, grouped by day
    // =====================================================================
    static final class TripItem { long t; Ride ride; String reason = ""; double fare; }

    /** One row: fare and status on the first line, time and distances under it, and for a skipped ride the short reason. */
    void tripRow(LinearLayout box, Ride x, TripItem s, SimpleDateFormat f) {
        LinearLayout r = col();
        r.setPadding(0, dp(12), 0, dp(12));
        LinearLayout l1 = row();
        l1.addView(tv("\u20B9" + Engine.n(x != null ? Math.round(x.fare) : s.fare), 22, TEXT, true), weight());
        if (x != null) l1.addView(x.ongoing() ? pill("Ongoing", ACCENT_FG, ACCENT_SOFT) : x.cancelled() ? pill("Cancelled", AMBER, WARN_SOFT) : pill("Accepted", ON_PRIMARY, ACCENT));
        else l1.addView(pill("Skipped", TEXT, LINE));
        r.addView(l1);
        long t = x != null ? x.t : s.t;
        String sub = f.format(new Date(t));
        if (x != null) {
            sub += "  \u00B7  " + (x.pickup == null ? "\u2013" : Engine.num(x.pickup, 1)) + " \u2192 " + (x.drop == null ? "\u2013" : Engine.num(x.drop, 1)) + " km";
            double pk = x.perKm();
            if (!Double.isNaN(pk)) sub += "  \u00B7  \u20B9" + String.format(Locale.US, "%.1f", pk) + "/km";
        }
        r.addView(tv(sub, 12, SUBTLE, false));
        if (x == null) r.addView(tv(s.reason, 12, AMBER, false));
        if (x != null) {
            final long rideT = x.t;
            r.setOnClickListener(v -> openRide(rideT));
            r.setContentDescription(L("Ride details") + ", \u20B9" + Math.round(x.fare) + ", " + x.app);
        }
        box.addView(r, new LinearLayout.LayoutParams(-1, -2));
    }

    List<TripItem> tripItems(long start) {
        List<TripItem> items = new ArrayList<>();
        for (Ride x : parseAllRides(sp)) {
            if (x.t < start) continue;
            TripItem it = new TripItem(); it.t = x.t; it.ride = x; it.fare = x.fare;
            items.add(it);
        }
        for (String ln : sp.getString("skips", "").split("\n")) {
            String[] r = ln.split("\\|", 3);
            if (r.length < 3) continue;
            try {
                TripItem it = new TripItem(); it.t = Long.parseLong(r[0]); it.reason = r[1]; it.fare = Double.parseDouble(r[2]);
                if (it.t >= start) items.add(it);
            } catch (Exception e) { Diag.err("ui:skip-bad-record", e); }
        }
        Collections.sort(items, (a, b) -> Long.compare(b.t, a.t));
        return items;
    }

    void openRide(long t) { detailT = t; animNext = true; show(1); }

    void trips() {
        if (detailT > 0) { rideDetail(); return; }
        LinearLayout root = newPage();
        label(root, "Trips", 22, TEXT, true, 0);
        segmented(root, new String[]{"Today", "Week", "All"}, tripPeriod, 16, i -> { tripPeriod = i; trips(); });
        long start = tripPeriod == 0 ? midnight() : tripPeriod == 1 ? midnight(6) : 0;
        List<TripItem> items = tripItems(start);
        if (items.isEmpty()) {
            LinearLayout e = card(root, 16);
            e.addView(tv("No rides yet", 16, TEXT, true));
            e.addView(tv("Accepted and skipped rides appear here.", 14, SUBTLE, false));
        }
        SimpleDateFormat day = new SimpleDateFormat("EEE, d MMM", Locale.getDefault()), tf = new SimpleDateFormat("h:mm a", Locale.getDefault());
        String lastDay = "";
        LinearLayout box = null;
        for (int i = 0; i < Math.min(100, items.size()); i++) {
            TripItem it = items.get(i);
            String d = day.format(new Date(it.t));
            if (!d.equals(lastDay)) {
                lastDay = d;
                long diff = (midnight() - dayStart(it.t)) / 86400000L;
                section(root, diff == 0 ? L("Today") : diff == 1 ? L("Yesterday") : d, null, null, 24);
                box = card(root, 0);
            } else divider(box, 0, 0);
            tripRow(box, it.ride, it, tf);
        }
        LinearLayout more = new LinearLayout(this);
        Button csv = button(more, "Export CSV", false, 0), clear = button(more, "Clear history", false, 0);
        ((LinearLayout.LayoutParams) csv.getLayoutParams()).width = 0; ((LinearLayout.LayoutParams) csv.getLayoutParams()).weight = 1;
        ((LinearLayout.LayoutParams) clear.getLayoutParams()).width = 0; ((LinearLayout.LayoutParams) clear.getLayoutParams()).weight = 1;
        ((LinearLayout.LayoutParams) clear.getLayoutParams()).leftMargin = dp(16);
        csv.setOnClickListener(v -> exportCsv(parseRides(sp)));
        clear.setOnClickListener(v -> soft(new AlertDialog.Builder(this).setMessage(L("Clear all accepted-ride history?"))
            .setNegativeButton(L("Cancel"), null)
            .setPositiveButton(L("Clear"), (d2, w2) -> { sp.edit().remove("hist").remove("skips").apply(); trips(); }).create()));
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(-1, -2);
        ml.topMargin = dp(24);
        root.addView(more, ml);
    }

    static long dayStart(long ts) {
        Calendar c = Calendar.getInstance(); c.setTimeInMillis(ts);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    void exportCsv(List<Ride> rs) {
        List<Analytics.Row> rows = new ArrayList<>();
        for (Ride x : rs) rows.add(toRow(x));
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "Vamsify ride history").putExtra(Intent.EXTRA_TEXT, Analytics.csv(rows, "yyyy-MM-dd HH:mm"));
        startActivity(Intent.createChooser(i, L("Export CSV")));
    }

    // =====================================================================
    // ride details
    // =====================================================================
    void kv(LinearLayout box, String k, String v, boolean bold, int top) {
        LinearLayout r = row();
        r.addView(tv(k, bold ? 16 : 14, bold ? TEXT : SUBTLE, bold), weight());
        r.addView(tv(v, bold ? 16 : 14, TEXT, true));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(top);
        box.addView(r, lp);
    }

    void place(LinearLayout box, String head, String addr, String sub, int top) {
        label(box, head, 12, SUBTLE, true, top);
        label(box, addr.isEmpty() ? L("Not recorded") : addr, 14, addr.isEmpty() ? SUBTLE : TEXT, true, 4);
        if (!sub.isEmpty()) label(box, sub, 12, SUBTLE, false, 0);
    }

    void rideDetail() {
        Ride found = null;
        for (Ride r : parseAllRides(sp)) if (r.t == detailT) { found = r; break; }
        if (found == null) { detailT = 0; trips(); return; }
        final Ride x = found;
        LinearLayout root = newPage();
        LinearLayout head = row();
        FrameLayout backBtn = iconBtn(R.drawable.ic_chevron_right, 48, TEXT, BG, 0);
        backBtn.setRotation(180);
        backBtn.setContentDescription(L("Back"));
        backBtn.setOnClickListener(v -> { detailT = 0; trips(); });
        head.addView(backBtn);
        ((LinearLayout.LayoutParams) backBtn.getLayoutParams()).leftMargin = -dp(12);
        TextView title = tv("Ride details", 22, TEXT, true);
        title.setPadding(dp(8), 0, 0, 0);
        head.addView(title, weight());
        root.addView(head);

        double pk = x.perKm(), fuel = Engine.costPerKm(sp, x.type) * x.km(), keep = x.fare - fuel;
        SimpleDateFormat f = new SimpleDateFormat("EEE, d MMM yyyy, h:mm a", Locale.getDefault());
        LinearLayout top = card(root, 16);
        LinearLayout t1 = row();
        LinearLayout t2 = col();
        t2.addView(tv("\u20B9" + Math.round(x.fare), 36, TEXT, true));
        t2.addView(tv(x.app + "  \u00B7  " + L(x.type), 12, SUBTLE, false));
        t1.addView(t2, weight());
        t1.addView(x.cancelled() ? pill("Cancelled", AMBER, WARN_SOFT) : x.ongoing() ? pill("Ongoing", ACCENT_FG, ACCENT_SOFT) : pill("Completed", ON_PRIMARY, ACCENT));
        top.addView(t1);
        if (!Double.isNaN(pk)) {
            LinearLayout vr = row();
            vr.addView(chip(Engine.verdict(pk, Engine.target(sp))));
            TextView rate = tv("\u20B9" + String.format(Locale.US, "%.1f", pk) + "/km", 14, TEXT, true);
            rate.setPadding(dp(8), 0, 0, 0);
            vr.addView(rate);
            LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(-1, -2);
            vl.topMargin = dp(16);
            top.addView(vr, vl);
        }

        section(root, "Route", null, null, 24);
        LinearLayout rc = card(root, 0);
        place(rc, "Pickup", x.pickupAddr, x.pickup == null ? "" : Engine.fmtDist(x.pickup) + " " + L("away"), 0);
        divider(rc, 16, 0);
        place(rc, "Drop", x.dropAddr, (x.drop == null ? "" : Engine.fmtDist(x.drop)) + (x.mins >= 0 ? (x.drop == null ? "" : "  \u00B7  ") + x.mins + " " + L("min") : ""), 16);

        section(root, "Fare", null, null, 24);
        LinearLayout ec = card(root, 0);
        if (x.bonus > 0) {
            kv(ec, L("Base fare"), "\u20B9" + Math.round(x.fare - x.bonus), false, 0);
            kv(ec, L("Extra from customer"), "+\u20B9" + Math.round(x.bonus), false, 8);
        }
        kv(ec, L("Total fare"), "\u20B9" + Math.round(x.fare), false, x.bonus > 0 ? 8 : 0);
        kv(ec, L("Total distance"), x.km() > 0 ? Engine.fmtDist(x.km()) : "\u2013", false, 8);
        kv(ec, L("Fuel cost"), "\u2212\u20B9" + Math.round(fuel), false, 8);
        divider(ec, 16, 16);
        kv(ec, L("You keep"), signed(keep), true, 0);
        label(ec, L("Accepted") + ": " + f.format(new Date(x.t)), 12, SUBTLE, false, 16);

        if (!x.dropAddr.isEmpty()) {
            button(root, "Navigate to drop", true, 24).setOnClickListener(v -> {
                try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("geo:0,0?q=" + android.net.Uri.encode(x.dropAddr)))); }
                catch (RuntimeException ex) { Toast.makeText(this, L("No maps app found"), Toast.LENGTH_SHORT).show(); }
            });
        }
        if (x.ongoing()) button(root, "Mark completed", x.dropAddr.isEmpty(), 16).setOnClickListener(v -> { setRideStatus(sp, x.t, "completed"); rideDetail(); });
        if (!x.cancelled())
            button(root, "Cancel ride", false, 16).setOnClickListener(v -> soft(new AlertDialog.Builder(this)
                .setMessage(L("Cancel this ride? It will no longer count towards your earnings."))
                .setNegativeButton(L("No"), null)
                .setPositiveButton(L("Cancel ride"), (d, w) -> { setRideStatus(sp, x.t, "cancelled"); rideDetail(); }).create()));
        button(root, "Delete ride", false, 8).setOnClickListener(v -> soft(new AlertDialog.Builder(this)
            .setMessage(L("Delete this ride from your history?"))
            .setNegativeButton(L("Cancel"), null)
            .setPositiveButton(L("Delete"), (d, w) -> { setRideStatus(sp, x.t, null); detailT = 0; trips(); }).create()));
    }

    // =====================================================================
    // Earnings
    // =====================================================================
    Analytics.Row toRow(Ride x) {
        return new Analytics.Row(x.t, x.app, x.type, x.fare, x.pickup == null ? Double.NaN : x.pickup, x.drop == null ? Double.NaN : x.drop,
            x.mins, Engine.costPerKm(sp, x.type) * x.km(), true, "", "");
    }

    void earnings() {
        LinearLayout root = newPage();
        label(root, "Earnings", 22, TEXT, true, 0);
        segmented(root, new String[]{"Today", "7 days", "Month"}, period, 16, i -> { period = i; earnings(); });

        Calendar m = Calendar.getInstance();
        int dom = m.get(Calendar.DAY_OF_MONTH);
        final long start = period == 0 ? midnight() : period == 1 ? midnight(6) : midnight(dom - 1);
        double earn = 0, fuel = 0, km = 0; int cnt = 0;
        final int days = period == 2 ? Math.max(7, dom) : 7;      // bars in the chart: the last 7 days, or the month so far
        float[] perDay = new float[days];
        for (Ride x : parseRides(sp)) {
            int back = (int) ((midnight() - dayStart(x.t)) / 86400000L);
            if (back >= 0 && back < days) perDay[days - 1 - back] += x.fare;
            if (x.t < start) continue;
            cnt++; earn += x.fare; km += x.km(); fuel += Engine.costPerKm(sp, x.type) * x.km();
        }
        LinearLayout hero = card(root, 16);
        hero.addView(tv("Earned", 14, SUBTLE, true));
        count(label(hero, "", 36, TEXT, true, 4), "earn" + period, earn, v -> "\u20B9" + Math.round(v));
        divider(hero, 16, 16);
        stats(hero, new String[][]{
            {String.valueOf(cnt), cnt == 1 ? "Ride" : "Rides"},
            {km > 0 ? Engine.num(km, 1) : "\u2013", "Km"},
            {km > 0 ? "\u20B9" + Engine.n(Math.rint(earn / km * 10) / 10) : "\u2013", "Per km"}}, 0);
        stats(hero, new String[][]{
            {"\u20B9" + Math.round(fuel), "Fuel cost"},
            {signed(earn - fuel), "You keep"},
            {"\u2013", "Accepted"}}, 16);
        final TextView accView = (TextView) ((LinearLayout) ((LinearLayout) hero.getChildAt(hero.getChildCount() - 1)).getChildAt(2)).getChildAt(0);

        section(root, "Earnings by day", null, null, 24);
        LinearLayout c = card(root, 0);
        String[] dl = new String[days], ds = new String[days];
        SimpleDateFormat df = new SimpleDateFormat("d", Locale.getDefault()), dfl = new SimpleDateFormat("d MMM", Locale.getDefault());
        for (int i = 0; i < days; i++) {
            Calendar d = Calendar.getInstance();
            d.add(Calendar.DAY_OF_YEAR, -(days - 1 - i));
            dl[i] = df.format(d.getTime());
            ds[i] = dfl.format(d.getTime()) + ": \u20B9" + Math.round(perDay[i]);
        }
        InsightsView bars = new InsightsView(this, ACCENT, WARN, LINE, SUBTLE, TEXT);
        bars.setBars(L("Earnings by day"), dl, perDay, ds, L("No rides yet"));
        c.addView(bars, new LinearLayout.LayoutParams(-1, dp(160)));

        section(root, "Each app, each day", null, null, 24);
        final LinearLayout appCard = card(root, 0);
        appCard.addView(tv("Reading your saved offers\u2026", 14, SUBTLE, false));

        LinearLayout more = new LinearLayout(this);
        Button tt = button(more, "Timetable", false, 0), csv = button(more, "Export CSV", false, 0);
        for (Button b : new Button[]{tt, csv}) { ((LinearLayout.LayoutParams) b.getLayoutParams()).width = 0; ((LinearLayout.LayoutParams) b.getLayoutParams()).weight = 1; }
        ((LinearLayout.LayoutParams) csv.getLayoutParams()).leftMargin = dp(16);
        tt.setOnClickListener(v -> timetable());
        csv.setOnClickListener(v -> exportCsv(parseRides(sp)));
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(-1, -2);
        ml.topMargin = dp(24);
        root.addView(more, ml);

        // background: acceptance rate from the saved offers, then the per-app day cards
        final int tok = pageTok;
        final Context ctx = this;
        new Thread(() -> {
            List<Offer> offers = Store.get(ctx).recent(5000);
            List<Analytics.Row> orows = new ArrayList<>();
            for (Offer o : offers) if (o.ts >= start)
                orows.add(new Analytics.Row(o.ts, "", o.type, o.fare, o.pickup == null ? Double.NaN : o.pickup, o.drop == null ? Double.NaN : o.drop, o.mins, 0, o.accepted, o.reason, ""));
            final Analytics.Acceptance acc = Analytics.acceptance(orows);
            runOnUiThread(() -> { if (tok == pageTok && !isFinishing()) accView.setText(acc.offered == 0 ? "\u2013" : Analytics.num(acc.rate(), 0) + "%"); });
            try { // per app per day: refresh today's totals, give the database writer a moment, then read the last week
                long t = System.currentTimeMillis();
                java.util.TimeZone tz = java.util.TimeZone.getDefault();
                AppDay.Mileage mile = ty -> Engine.pref(sp, "mile_" + ty, Engine.DEF_MILEAGE[Math.max(0, Arrays.asList(Engine.TYPES).indexOf(ty))]);
                for (String pkg : sp.getString("pkgs", DEFAULT_PKGS).split(",")) {
                    if (pkg.trim().isEmpty()) continue;
                    Store.get(ctx).refreshDay(AppDay.dayKey(t, tz), pkg.trim(), AppDay.dayStart(t, tz), AppDay.nextDay(t, tz), mile,
                        Engine.pref(sp, "petrol", 105), sp.getString("vehicle", Engine.TYPES[0]));
                }
                Thread.sleep(400);
                final List<AppDay.Card> cards = AppDay.cards(Store.get(ctx).appDays(AppDay.dayKey(t - 7L * 86400000, tz)), p -> {
                    for (String[] a : APPS) if (a[1].contains(p)) return a[0];
                    return AppDay.label(p);
                });
                runOnUiThread(() -> {
                    if (tok != pageTok || isFinishing()) return;
                    appCard.removeAllViews();
                    if (cards.isEmpty()) { appCard.addView(tv("No app activity recorded yet.", 14, SUBTLE, false)); return; }
                    for (int i = 0; i < cards.size(); i++) {
                        if (i > 0) divider(appCard, 12, 12);
                        appCard.addView(tv(cards.get(i).title, 14, TEXT, true));
                        label(appCard, cards.get(i).text, 12, SUBTLE, false, 0);
                    }
                });
            } catch (Exception e) { Diag.err("ui:app-day", e); }
        }).start();
    }

    // =====================================================================
    // Timetable: one day per page
    // =====================================================================
    long idleLimitMs() {
        boolean duty = sp.getBoolean("duty_seen", false);
        return (long) (Engine.pref(sp, duty ? "duty_idle_min" : "idle_min", duty ? 60 : 15) * 60000);
    }

    /** Closes an open session that cannot still be running (see Sessions.repair). */
    void repairSessions() {
        String o = sp.getString("sess", "");
        String n = Sessions.repair(o, System.currentTimeMillis(), AcceptService.connected, sp.getLong("drv_last", 0), idleLimitMs());
        if (!n.equals(o)) sp.edit().putString("sess", n).apply();
    }

    Sessions.Day dayOf(String sess, long[] b, long now) { return Sessions.day(sess, b[0], b[1], now, sp.getLong("drv_last", 0), idleLimitMs()); }

    void timetable() {
        final SimpleDateFormat tf = new SimpleDateFormat("h:mm a", Locale.getDefault()), df = new SimpleDateFormat("EEE d MMM", Locale.getDefault());
        final long now = System.currentTimeMillis();
        repairSessions();
        final String s = sp.getString("sess", "");
        final List<long[]> days = new ArrayList<>();
        for (int back = 0; back < 30; back++) {
            long[] b = {midnight(back), midnight(back - 1)};
            if (!dayOf(s, b, now).rows.isEmpty()) days.add(b);
        }
        ScrollView sv = new ScrollView(this);
        final LinearLayout box = col();
        box.setPadding(dp(20), dp(20), dp(20), dp(8));
        sv.addView(box);
        final int[] at = {0};
        final Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            box.removeAllViews();
            box.addView(tv("Timetable", 22, TEXT, true));
            if (days.isEmpty()) {
                label(box, "No sessions yet. The timetable starts when you open your driver app.", 14, SUBTLE, false, 16);
                return;
            }
            long[] b = days.get(at[0]);
            Sessions.Day d = dayOf(s, b, now);
            label(box, df.format(new Date(b[0])), 16, TEXT, true, 24);
            label(box, F("Day %s of %s", String.valueOf(at[0] + 1), String.valueOf(days.size())), 12, SUBTLE, false, 0);
            LinearLayout head = new LinearLayout(this);
            head.addView(tv("In", 12, SUBTLE, true), weight());
            head.addView(tv("Out", 12, SUBTLE, true), weight());
            LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, -2);
            hl.topMargin = dp(16);
            box.addView(head, hl);
            for (long[] x : d.rows) {
                LinearLayout r = row();
                r.setMinimumHeight(dp(48));
                r.addView(tv(tf.format(new Date(x[0])), 16, ACCENT_FG, true), weight());
                boolean openNow = d.open && x == d.rows.get(d.rows.size() - 1) && x[1] >= now - 1000;
                r.addView(tv(openNow ? L("now") : tf.format(new Date(x[1])), 16, openNow ? SUBTLE : TEXT, true), weight());
                box.addView(r, new LinearLayout.LayoutParams(-1, -2));
            }
            divider(box, 8, 8);
            label(box, L("Effective hours") + " " + Sessions.dur(d.effective) + "  \u00B7  " + L("Gross hours") + " " + Sessions.dur(d.gross), 12, SUBTLE, false, 0);
            LinearLayout nav2 = new LinearLayout(this);
            Button older = button(nav2, "Previous day", false, 0), newer = button(nav2, "Next day", false, 0);
            for (Button bt : new Button[]{older, newer}) { ((LinearLayout.LayoutParams) bt.getLayoutParams()).width = 0; ((LinearLayout.LayoutParams) bt.getLayoutParams()).weight = 1; }
            ((LinearLayout.LayoutParams) newer.getLayoutParams()).leftMargin = dp(16);
            older.setEnabled(at[0] < days.size() - 1); newer.setEnabled(at[0] > 0);
            older.setOnClickListener(v -> { at[0]++; draw[0].run(); });
            newer.setOnClickListener(v -> { at[0]--; draw[0].run(); });
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-1, -2);
            nl.topMargin = dp(24);
            box.addView(nav2, nl);
        };
        draw[0].run();
        AlertDialog dlg = new AlertDialog.Builder(this).setView(sv).setPositiveButton(L("Close"), null).create();
        soft(dlg);
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(ACCENT_FG);
    }

    // =====================================================================
    // Settings: one short scrolling page opened from the gear. Everything saves as it is changed.
    // =====================================================================
    void openSettings() { flush(); inSettings = true; animNext = true; paintNav(-1); settings(); }

    void helpDialog() {
        LinearLayout box = col();
        box.setPadding(dp(20), dp(20), dp(20), dp(8));
        box.addView(tv("How it works", 22, TEXT, true));
        numbered(box, 1, L("Turn on Vamsify under Accessibility settings."), 24);
        numbered(box, 2, L("Set your rules on Home."), 16);
        numbered(box, 3, L("Switch on Start, then go online in your driver app."), 16);
        label(box, "What the chip colours mean", 14, TEXT, true, 24);
        String[] legend = {L("Worth it") + ": " + L("pays at least your minimum per km."), L("Average") + ": " + L("within 25% of it."), L("Low") + ": " + L("pays well below it.")};
        for (int q = 0; q < 3; q++) {
            LinearLayout r = row();
            View sw = new View(this);
            sw.setBackgroundColor(AcceptService.CHIP_BG[2 - q]);
            r.addView(sw, new LinearLayout.LayoutParams(dp(12), dp(12)));
            TextView t = tv("", 14, TEXT, false);
            t.setText(legend[q]); t.setPadding(dp(8), 0, 0, 0);
            r.addView(t, weight());
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
            rl.topMargin = dp(8);
            box.addView(r, rl);
        }
        button(box, "Try a sample ride", false, 24).setOnClickListener(v -> {
            if (AcceptService.instance == null) Toast.makeText(this, L("Turn on the service first"), Toast.LENGTH_LONG).show();
            else startActivity(new Intent(this, SampleActivity.class)); // a test screen with several cards
        });
        button(box, "Replay intro", false, 8).setOnClickListener(v -> { inSettings = false; step = 0; onboard(); });
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        AlertDialog dlg = new AlertDialog.Builder(this).setView(sv).setPositiveButton(L("Close"), null).create();
        soft(dlg);
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(ACCENT_FG);
    }

    void languageDialog() {
        int cur = Math.max(0, Arrays.asList(LANGS).indexOf(sp.getString("lang", "en")));
        AlertDialog dlg = new AlertDialog.Builder(this).setSingleChoiceItems(LANG_NAMES, cur, (d, which) -> {
            d.dismiss();
            if (!LANGS[which].equals(sp.getString("lang", "en"))) { sp.edit().putString("lang", LANGS[which]).apply(); recreate(); }
        }).create();
        soft(dlg);
    }

    void settings() {
        LinearLayout root = newPage();
        LinearLayout head = row();
        FrameLayout backBtn = iconBtn(R.drawable.ic_chevron_right, 48, TEXT, BG, 0);
        backBtn.setRotation(180);
        backBtn.setContentDescription(L("Back"));
        backBtn.setOnClickListener(v -> show(0));
        head.addView(backBtn);
        ((LinearLayout.LayoutParams) backBtn.getLayoutParams()).leftMargin = -dp(12);
        TextView ttl = tv("Settings", 22, TEXT, true);
        ttl.setPadding(dp(8), 0, 0, 0);
        head.addView(ttl, weight());
        root.addView(head);

        // ---- look
        section(root, "Appearance", null, null, 16);
        LinearLayout c = card(root, 0);
        LinearLayout lr = row();
        lr.setMinimumHeight(dp(48));
        lr.addView(tv("Language", 14, TEXT, true), weight());
        lr.addView(tv(LANG_NAMES[Math.max(0, Arrays.asList(LANGS).indexOf(sp.getString("lang", "en")))], 14, ACCENT_FG, true));
        lr.setOnClickListener(v -> languageDialog());
        c.addView(lr);
        switchRow(c, "Dark mode", null, "dark", false, this::recreate);
        label(c, "Text size", 14, TEXT, true, 16);
        segmented(c, new String[]{"Normal", "Large", "Larger"}, Math.min(2, PrefsGuard.getInt(sp, "text_scale", 0)), 8, k -> { sp.edit().putInt("text_scale", k).apply(); recreate(); });

        // ---- vehicle and fuel
        section(root, "Vehicle and fuel", null, null, 24);
        c = card(root, 0);
        final int vi = Math.max(0, Arrays.asList(TYPES).indexOf(sp.getString("vehicle", "Bike")));
        segmented(c, VNAMES, vi, 0, k -> { sp.edit().putString("vehicle", TYPES[k]).apply(); settings(); });
        String vt = TYPES[vi];
        fieldRow(c, 16, field("Petrol price (\u20B9 per litre)", "petrol", "105", 2, null), field("Mileage (km per litre)", "mile_" + vt, String.valueOf((long) Engine.DEF_MILEAGE[vi]), 2, null));
        fieldRow(c, 16, field("Daily goal (\u20B9, optional)", "goal", "None", 2, null), new LinearLayout(this));

        // ---- apps
        section(root, "Driver apps", null, null, 24);
        c = card(root, 0);
        final CheckBox[] boxes = appChecks(c);
        for (CheckBox b : boxes) b.setOnCheckedChangeListener((x, on) -> sp.edit().putString("pkgs", pkgsFrom(boxes)).apply());

        // ---- safety
        section(root, "Safety", null, null, 24);
        c = card(root, 0);
        label(c, "Auto-accept holds off when any of these is true.", 12, SUBTLE, false, 0);
        fieldRow(c, 16, field("Battery below (%)", "min_battery", "Off", 2, null), field("Hold after an accept (minutes)", "trip_hold", "Off", 2, null));
        switchRow(c, "Pause when there is no internet", null, "need_network", false, null);
        batteryStatus(c);
        label(c, "Delay before tapping Accept (milliseconds)", 14, TEXT, true, 16);
        fieldRow(c, 8, field("Delay", "delay", "1500", 1, null), field("Shortest", "delay_min", "500", 1, null), field("Longest", "delay_max", "5000", 1, null));

        // ---- floating things
        section(root, "On screen", null, null, 24);
        c = card(root, 0);
        switchRow(c, "Floating bubble", "Tap it to turn auto-accept on or off.", "bubble", true, null);
        switchRow(c, "Earnings chip on each ride", null, "chip", true, null);
        switchRow(c, "Sound for a Worth it ride", null, "alert", true, null);
        switchRow(c, "Notification with Pause", null, "notif", true, () -> { if (sp.getBoolean("notif", true)) askNotificationPermission(); });

        // ---- support
        section(root, "Support", null, null, 24);
        c = card(root, 0);
        switchRow(c, "Save the last screen for support", "Personal details are removed.", "diag", false, null);
        button(c, "Share diagnostics", false, 16).setOnClickListener(v -> startActivity(Intent.createChooser(
            new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, diagnostics() + "\n" + redacted()), null)));
        button(root, "Help", false, 24).setOnClickListener(v -> helpDialog());
    }

    // =====================================================================
    // shell: app bar, the pinned Start/Stop bar, the page and the bottom nav share the same edges
    // =====================================================================
    /** The Start/Stop bar, pinned on every screen: the app reads and tracks only while it is running. */
    void buildRunBar() {
        runBar = row();
        runBar.setMinimumHeight(dp(56));
        runBar.setPadding(dp(16), dp(8), dp(12), dp(8));
        LinearLayout t = col();
        runTitle = tv("App is running", 16, ON_PRIMARY, true);
        runHelp = tv("", 12, SUBTLE, false);
        t.addView(runTitle);
        t.addView(runHelp);
        runBar.addView(t, weight());
        runSwitch = toggle(true);
        runSwitch.setMinimumHeight(dp(48));
        runSwitch.setOnCheckedChangeListener((v, c) -> {
            if (paintingRun) return;
            sp.edit().putBoolean("run", c).apply();
            paintRun();
            if (!inSettings && tab == 0 && detailT == 0) home();
        });
        runBar.addView(runSwitch);
        runBar.setOnClickListener(v -> runSwitch.toggle());
        soft(runBar);
    }

    void paintRun() {
        boolean running = sp.getBoolean("run", true);
        paintingRun = true;
        runSwitch.setChecked(running);
        paintingRun = false;
        int toFill = running ? ACCENT : SURFACE, toLine = running ? ACCENT : LINE;
        if (runBg == null) { runBg = shape(toFill, toLine); runBar.setBackground(runBg); runColor = toFill; runLineColor = toLine; }
        else if (runColor != toFill) {
            final int f0 = runColor, l0 = runLineColor;
            runColor = toFill; runLineColor = toLine;
            if (!animOn) { runBg.setColor(toFill); runBg.setStroke(dp(1), toLine); }
            else {
                android.animation.ValueAnimator va = android.animation.ValueAnimator.ofFloat(0f, 1f);
                va.setDuration(220); va.setInterpolator(EASE);
                final android.animation.ArgbEvaluator ev = new android.animation.ArgbEvaluator();
                va.addUpdateListener(x -> { float q = x.getAnimatedFraction(); runBg.setColor((Integer) ev.evaluate(q, f0, toFill)); runBg.setStroke(dp(1), (Integer) ev.evaluate(q, l0, toLine)); });
                va.start();
            }
        }
        runTitle.setText(L(running ? "App is running" : "App is stopped"));
        runTitle.setTextColor(running ? ON_PRIMARY : TEXT);
        runHelp.setText(L(running ? "Reading ride requests." : "Nothing is read or tracked until you start."));
        runHelp.setTextColor(running ? ON_PRIMARY : SUBTLE);
        runSwitch.setContentDescription(L(running ? "App is running" : "App is stopped"));
        // on the green bar the switch thumb and track must still be visible
        int[][] st = {{android.R.attr.state_checked}, {}};
        runSwitch.setThumbTintList(new ColorStateList(st, new int[]{ACCENT, THUMB_OFF}));
        runSwitch.setTrackTintList(new ColorStateList(st, new int[]{ON_PRIMARY, TRACK_OFF}));
    }

    void paintNav(int sel) {
        for (int i = 0; i < nav.getChildCount(); i++) {
            LinearLayout item = (LinearLayout) nav.getChildAt(i);
            int c = i == sel ? ACCENT_FG : SUBTLE;
            item.setBackground(i == sel ? shape(ACCENT_SOFT, 0) : null);
            ((ImageView) item.getChildAt(0)).setColorFilter(c);
            ((TextView) item.getChildAt(1)).setTextColor(c);
        }
    }

    @Override protected void onCreate(Bundle b) {
        sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        Diag.init(sp);
        applyDefaults(this, sp);
        PrefsGuard.sanitize(sp); // repair settings saved with another type by an older version
        applyTheme(sp);
        setTheme(dark ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(b);
        readAnimScale();
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(SURFACE);
        getWindow().getDecorView().setSystemUiVisibility(dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            | (Build.VERSION.SDK_INT >= 26 ? View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0));
        if (b != null) { tab = b.getInt("tab", 0); inSettings = b.getBoolean("settings", false); detailT = b.getLong("detail", 0); }

        LinearLayout frame = col();
        frame.setBackgroundColor(BG);

        // slim app bar: logo and name on the left, settings on the right
        LinearLayout bar = row();
        bar.setPadding(dp(20), dp(8), dp(12), dp(8));
        bar.setBackgroundColor(BG);
        ImageView logo = new ImageView(this);
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        logoInto(logo);
        bar.addView(logo, new LinearLayout.LayoutParams(dp(32), dp(32)));
        TextView name = tv("Vamsify", 18, TEXT, true);
        name.setPadding(dp(8), 0, 0, 0);
        bar.addView(name, weight());
        FrameLayout gear = iconBtn(R.drawable.ic_settings, 48, TEXT, BG, 0);
        gear.setContentDescription(L("Settings"));
        gear.setOnClickListener(v -> openSettings());
        bar.addView(gear);
        bar.setId(View.generateViewId());
        frame.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        appBar = bar;

        buildRunBar();
        LinearLayout.LayoutParams rbl = new LinearLayout.LayoutParams(-1, -2);
        rbl.leftMargin = dp(20); rbl.rightMargin = dp(20); rbl.bottomMargin = dp(8);
        frame.addView(runBar, rbl);
        content = new FrameLayout(this);
        frame.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));

        bottom = col();
        nav = new LinearLayout(this);
        nav.setBackgroundColor(SURFACE);
        nav.setPadding(dp(16), dp(8), dp(16), dp(8));
        View navLine = new View(this);
        navLine.setBackgroundColor(LINE);
        bottom.addView(navLine, new LinearLayout.LayoutParams(-1, dp(1)));
        String[] names = {"Home", "Trips", "Earnings"};
        int[] icons = {R.drawable.ic_home, R.drawable.ic_history, R.drawable.ic_trending_up};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            LinearLayout item = col();
            item.setGravity(Gravity.CENTER);
            item.setMinimumHeight(dp(56));
            ImageView ic = new ImageView(this);
            ic.setImageResource(icons[i]);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(24), dp(24));
            il.gravity = Gravity.CENTER_HORIZONTAL;
            item.addView(ic, il);
            TextView t = tv(names[i], 12, SUBTLE, true);
            t.setGravity(Gravity.CENTER);
            item.addView(t, new LinearLayout.LayoutParams(-1, -2));
            item.setOnClickListener(v -> { detailT = 0; animNext = idx != tab || inSettings; show(idx); });
            soft(item);
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) nl.leftMargin = dp(8);
            nav.addView(item, nl);
        }
        bottom.addView(nav, new LinearLayout.LayoutParams(-1, -2));
        frame.addView(bottom, new LinearLayout.LayoutParams(-1, -2));
        setContentView(frame);
        if (!sp.getBoolean("onboarded", false)) step = 0;
    }

    View appBar;

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", tab); out.putBoolean("settings", inSettings); out.putLong("detail", detailT);
    }

    /** Home redraws itself when the service changes what it shows, unless the rider is typing. */
    final SharedPreferences.OnSharedPreferenceChangeListener liveListener = (p, key) -> {
        if (inSettings || tab != 0 || detailT != 0 || !sp.getBoolean("onboarded", false)) return;
        if (!("guard".equals(key) || "hist".equals(key) || "on".equals(key))) return;
        if (getCurrentFocus() instanceof EditText) return;
        content.post(() -> { if (!inSettings && tab == 0 && !(getCurrentFocus() instanceof EditText)) home(); });
    };

    void show(int t) {
        flush();
        tab = t; inSettings = false;
        appBar.setVisibility(View.VISIBLE);
        bottom.setVisibility(View.VISIBLE);
        runBar.setVisibility(View.VISIBLE);
        paintNav(t);
        paintRun();
        if (t == 0) home(); else if (t == 1) trips(); else earnings();
    }

    /** Back goes up one level: settings, a ride's details or any tab returns to Home; an intro step to the previous one. Only Home exits. */
    @Override public void onBackPressed() {
        if (!sp.getBoolean("onboarded", false)) {
            if (step > 0) { step--; onboard(); return; }
            super.onBackPressed();
            return;
        }
        animNext = true;
        if (inSettings) { show(0); return; }
        if (tab == 1 && detailT > 0) { detailT = 0; trips(); return; }
        if (tab != 0) { show(0); return; }
        super.onBackPressed();
    }

    @Override protected void onPause() {
        flush();
        sp.unregisterOnSharedPreferenceChangeListener(liveListener);
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        readAnimScale();
        repairSessions();
        sp.registerOnSharedPreferenceChangeListener(liveListener);
        if (!sp.getBoolean("onboarded", false)) { appBar.setVisibility(View.GONE); onboard(); return; }
        if (inSettings) { paintRun(); settings(); } else show(tab); // refresh service status and history
    }
}
