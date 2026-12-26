package com.edvenswa.autoaccept;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.Notification;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Vibrator;
import android.speech.tts.TextToSpeech;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class AcceptService extends AccessibilityService {
    static final String ACTION_TOGGLE = "com.edvenswa.autoaccept.TOGGLE";
    static final int[] CHIP_BG = {0xFFB3261E, 0xFFB26A00, 0xFF1E8E4E}; // low, average, worth it
    static final int[] CHIP_FG = {Color.WHITE, Color.WHITE, Color.WHITE};
    static final String[] CHIP_NAME = {"Low", "Average", "Worth it"};

    static {
        I18n.a("Pickup %s is farther than your limit of %s", "पिकअप %s आपकी सीमा %s से अधिक दूर है", "పిక్‌అప్ %s మీ పరిమితి %s కంటే ఎక్కువ దూరం");
        I18n.a("Drop %s is farther than your limit of %s", "ड्रॉप %s आपकी सीमा %s से अधिक दूर है", "డ్రాప్ %s మీ పరిమితి %s కంటే ఎక్కువ దూరం");
        I18n.a("Drop distance not shown, so it can't be checked", "ड्रॉप दूरी नहीं दिखी, इसलिए जाँच नहीं हो सकती", "డ్రాప్ దూరం చూపలేదు, అందువల్ల తనిఖీ చేయలేము");
        I18n.a("Drop is outside your Go To areas", "ड्रॉप आपके गो टू इलाकों से बाहर है", "డ్రాప్ మీ గో టు ప్రాంతాల వెలుపల ఉంది");
        I18n.a("Ride is outside your Stay In areas", "राइड आपके स्टे इन इलाकों से बाहर है", "రైడ్ మీ స్టే ఇన్ ప్రాంతాల వెలుపల ఉంది");
        I18n.a("Ride is outside your Go To and Stay In areas", "राइड आपके गो टू और स्टे इन इलाकों से बाहर है", "రైడ్ మీ గో టు, స్టే ఇన్ ప్రాంతాల వెలుపల ఉంది");
        I18n.a("No distance", "दूरी नहीं", "దూరం లేదు");
        I18n.a("Keep", "बचत", "మిగులు");
        I18n.a("Ride accepted", "राइड स्वीकार की गई", "రైడ్ అంగీకరించబడింది");
        I18n.a("Pickup", "पिकअप", "పికప్");
        I18n.a("Drop", "ड्रॉप", "డ్రాప్");
        I18n.a("away", "दूर", "దూరంలో");
        I18n.a("min", "मिनट", "నిమిషాలు");
        I18n.a("Navigate to drop", "ड्रॉप तक नेविगेट करें", "డ్రాప్‌కు నావిగేట్ చేయండి");
        I18n.a("OK", "ठीक है", "సరే");
        I18n.a("Sample pickup street, Gachibowli", "नमूना पिकअप सड़क, गचिबोवली", "నమూనా పికప్ వీధి, గచ్చిబొవ్లి");
        I18n.a("Sample drop point, Hitech City", "नमूना ड्रॉप पॉइंट, हाइटेक सिटी", "నమూనా డ్రాప్ పాయింట్, హైటెక్ సిటీ");
    }

    static volatile AcceptService instance;
    static volatile int events;       // same process as the UI, so statics are visible to it
    static volatile String lastPkg = "none";
    static volatile boolean connected;

    /** One ride request card on the driver app's screen. */
    static class Card { // one ride request card on the driver app's screen
        AccessibilityNodeInfo accept, node, reject;
        Rect acceptBounds = new Rect(), fareBounds = new Rect(), distBounds = new Rect();
        String text = "", pickupAddr = "", dropAddr = "", type = "Bike", key = "", reason;
        boolean hold;  // waiting for the address lookup of an avoided area
        double fare, base, bonus, perKm, dist, fuel; // fare = base + any extra the customer added
        int rank;      // 2 = matches Go To, 1 = matches Stay In, 0 = neither
        String tag = "";
        String status = "";      // why this ride is or is not being auto-accepted, shown on its chip
        boolean statusGood;
        Double pickup, drop;
        int mins = -1, verdict = -1;
    }

    final Handler h = new Handler(Looper.getMainLooper());
    final Runnable hideChips = this::removeChips;
    final Runnable hideTrip = this::removeTrip;
    long lastClick, lastRun, autoTapUntil, pendingUntil;
    String pendingKey = "";
    final java.util.Map<String, Long> acceptedAt = new java.util.HashMap<>(); // ride key -> when it was accepted

    /** True if this same ride (same fare and distances) was accepted in the last two minutes. */
    boolean recentlyAccepted(String key, long now) {
        Long t = acceptedAt.get(key);
        return t != null && now - t < 120000;
    }
    final Set<String> alerted = new HashSet<>(), skipped = new HashSet<>(), offered = new HashSet<>();
    static final boolean LOG_SAMPLE = false; // the in-app sample screen never feeds the offer log (a test build flips this)
    List<Card> lastCards = new ArrayList<>();
    final List<ChipView> chips = new ArrayList<>();
    final List<int[]> chipBase = new ArrayList<>(); // per chip: x, y beside the fare, fare height, pickup-row top, pickup-row height
    final Map<String, int[]> drag = new HashMap<>(); // offset of a chip the driver dragged; only for the offer on screen, never saved
    LinearLayout tripView;
    int pBg, pFg, pSub, pLine, pAcc; // trip popup colours, set from the theme each time it opens
    ImageView bubble;
    WindowManager.LayoutParams bubbleLp;

    // pause / resume from the notification action
    final BroadcastReceiver toggleRcv = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            SharedPreferences s = prefs();
            if (!s.getBoolean("run", true)) { s.edit().putBoolean("run", true).apply(); return; } // Resume on a stopped app starts it
            s.edit().putBoolean("on", !s.getBoolean("on", false)).apply();
        }
    };
    final SharedPreferences.OnSharedPreferenceChangeListener prefL = (s, k) -> {
        if ("on".equals(k) || "notif".equals(k) || "lang".equals(k)) refreshNote();
        if ("on".equals(k)) {
            updateBubbleRing();
            if (s.getBoolean("voice", false)) say(s, lang -> I18n.tl(lang, s.getBoolean("on", false) ? "Auto-accept is on" : "Auto-accept is paused"));
        }
        if ("bubble".equals(k) && !s.getBoolean("bubble", true)) removeBubble();
        if ("run".equals(k)) {
            refreshNote();
            if (!s.getBoolean("run", true)) { // stopped: take everything down and do no work until started again
                h.removeCallbacksAndMessages(null);
                removeChips(); removeTrip(); removeBubble();
                logSession(s, false);
                flushApp(s, trk(s).closeAll(System.currentTimeMillis(), true));
            }
        }
    };

    /** In/out timetable, independent of the auto-accept switch. */
    static void logSession(SharedPreferences s, boolean on) { logSession(s, on, System.currentTimeMillis()); }

    static void logSession(SharedPreferences s, boolean on, long at) {
        String old = s.getString("sess", ""), now = Sessions.mark(old, on, at);
        if (!now.equals(old)) s.edit().putString("sess", now).apply();
    }

    // Attendance without a recognised duty switch: working = the driver app is being used. A session ends at the last time the
    // driver app was seen once it has been quiet for IDLE_MS. Once the app's own duty switch has been read, that switch decides instead.
    static final long IDLE_MS = 15 * 60_000;
    long lastDriverSeen, lastDriverSave;
    final Runnable idleClose = () -> {
        SharedPreferences sp = prefs();
        // a session never stays open past the last time the driver app was seen: after IDLE_MS, or the longer duty_idle_min when the app's duty label is read
        long idle = sp.getBoolean("duty_seen", false) ? dutyIdleMs(sp) : IDLE_MS;
        if (System.currentTimeMillis() - lastDriverSeen >= idle) logSession(sp, false, lastDriverSeen);
    };

    // ---- time per driver app (AppDay.Tracker): one session per app, saved in "appsess" so a restart can close it at the last time it was seen
    AppDay.Tracker trk;
    final java.util.TimeZone tz = java.util.TimeZone.getDefault();
    long lastTrack;
    long idleMs(SharedPreferences sp) { return (long) (Engine.pref(sp, "idle_min", 15) * 60000); }
    long dutyIdleMs(SharedPreferences sp) { return (long) (Engine.pref(sp, "duty_idle_min", 60) * 60000); }
    AppDay.Tracker trk(SharedPreferences sp) { if (trk == null) trk = AppDay.Tracker.load(sp.getString("appsess", "")); return trk; }

    /** Saves the tracker and, for every session that just closed, adds its time to the day cards. */
    void flushApp(SharedPreferences sp, List<AppDay.Seg> segs) {
        sp.edit().putString("appsess", trk(sp).save()).apply();
        if (segs.isEmpty()) return;
        List<AppDay.Piece> ps = new ArrayList<>();
        for (AppDay.Seg g : segs) { ps.addAll(AppDay.pieces(g, tz)); refreshApp(sp, g.pkg, g.end); }
        Store.get(this).addPieces(ps);
    }

    /** Recomputes the day's rides, distance and fuel for one app from the offers log. */
    void refreshApp(SharedPreferences sp, String pkg, long at) {
        try {
            Store.get(this).refreshDay(AppDay.dayKey(at, tz), pkg, AppDay.dayStart(at, tz), AppDay.nextDay(at, tz),
                ty -> Engine.pref(sp, "mile_" + ty, Engine.DEF_MILEAGE[Math.max(0, java.util.Arrays.asList(Engine.TYPES).indexOf(ty))]),
                Engine.pref(sp, "petrol", 105), Engine.TYPES[0]);
        } catch (RuntimeException e) { Diag.err("svc:app-day", e); }
    }

    final Runnable appSweep = () -> {
        SharedPreferences sp = prefs();
        flushApp(sp, trk(sp).sweep(System.currentTimeMillis(), idleMs(sp), dutyIdleMs(sp)));
    };

    /** A watched app showed an event. At most once every 30 s. */
    void trackApp(SharedPreferences sp, String pkg) {
        long t = System.currentTimeMillis();
        if (t - lastTrack < 30_000) return;
        lastTrack = t;
        flushApp(sp, trk(sp).seen(pkg, t, idleMs(sp), dutyIdleMs(sp)));
        h.removeCallbacks(appSweep);
        h.postDelayed(appSweep, idleMs(sp) + 1000);
    }

    void noteDriverActive(SharedPreferences sp) {
        long t = System.currentTimeMillis();
        lastDriverSeen = t;
        boolean duty = sp.getBoolean("duty_seen", false);
        if (t - lastDriverSave > 30_000) { // at most one write every 30 s
            lastDriverSave = t;
            sp.edit().putLong("drv_last", t).apply();
            if (!duty) logSession(sp, true, t); // with a readable duty label, the label opens and closes the session
        }
        h.removeCallbacks(idleClose);
        h.postDelayed(idleClose, (duty ? dutyIdleMs(sp) : IDLE_MS) + 1000);
    }

    /** After a restart or a kill, an open session ends when the driver app was last seen. */
    void closeStaleSession(SharedPreferences sp) {
        long last = sp.getLong("drv_last", 0);
        long idle = sp.getBoolean("duty_seen", false) ? dutyIdleMs(sp) : IDLE_MS;
        if (last > 0 && System.currentTimeMillis() - last >= idle) logSession(sp, false, last);
    }

    long lastDutyLook;
    void checkDuty(String pkg) {
        long t = System.currentTimeMillis();
        if (t - lastDutyLook < 1500) return; // cheap: at most one look per 1.5 s
        lastDutyLook = t;
        List<AccessibilityNodeInfo> roots = new ArrayList<>();
        for (AccessibilityWindowInfo w : getWindows()) {
            if (w.getType() == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue; // not our own bubble
            AccessibilityNodeInfo wr = w.getRoot();
            if (wr != null && pkg.contentEquals(wr.getPackageName())) roots.add(wr);
        }
        if (roots.isEmpty()) {
            AccessibilityNodeInfo ar = getRootInActiveWindow();
            if (ar != null && pkg.contentEquals(ar.getPackageName())) roots.add(ar);
        }
        int duty = -1;
        StringBuilder seen = new StringBuilder(); // what the app showed, so a label that is not recognised can be seen in the Timetable
        for (AccessibilityNodeInfo root : roots) for (String q : new String[]{"duty", "online", "offline"}) {
            List<AccessibilityNodeInfo> hits = root.findAccessibilityNodeInfosByText(q);
            if (hits == null) continue;
            for (AccessibilityNodeInfo n : hits) {
                String tx = n.getText() == null ? "" : n.getText().toString(), ds = n.getContentDescription() == null ? "" : n.getContentDescription().toString();
                int v = Math.max(Duty.parse(tx), Duty.parse(ds));
                if (v >= 0) duty = v;
                if (seen.length() < 300) seen.append(tx.isEmpty() ? ds : tx).append(v >= 0 ? " [ok]" : "").append(" | ");
            }
        }
        SharedPreferences sp = prefs();
        String dbg = seen.toString();
        if (!dbg.equals(sp.getString("duty_dbg", ""))) sp.edit().putString("duty_dbg", dbg).apply();
        if (duty < 0) return;
        flushApp(sp, trk(sp).duty(pkg, duty == 1, t, idleMs(sp), dutyIdleMs(sp)));
        if (!sp.getBoolean("duty_seen", false)) sp.edit().putBoolean("duty_seen", true).apply();
        logSession(sp, duty == 1);
    }

    SharedPreferences prefs() { return getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE); }
    float density() { return getResources().getDisplayMetrics().density; }
    WindowManager wm() { return (WindowManager) getSystemService(WINDOW_SERVICE); }

    @Override protected void onServiceConnected() {
        connected = true; instance = this;
        PrefsGuard.sanitize(prefs());
        Diag.init(prefs());
        MainActivity.applyDefaults(this, prefs());
        IntentFilter f = new IntentFilter(ACTION_TOGGLE);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(toggleRcv, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(toggleRcv, f);
        prefs().edit().remove("chip_dx").remove("chip_dy").apply(); // older builds saved one drag offset for every chip
        prefs().registerOnSharedPreferenceChangeListener(prefL);
        closeStaleSession(prefs());
        appSweep.run(); // a phone restart or a killed app: sessions end when the app was last seen
        refreshNote();
        MainActivity.scheduleSummary(this);
    }

    @Override public boolean onUnbind(Intent i) {
        connected = false; instance = null;
        removeChips(); removeBubble(); removeTrip(); removeFlash();
        releaseSpeech();
        try { unregisterReceiver(toggleRcv); } catch (RuntimeException ex) { Diag.err("svc:not-registered", ex); }
        prefs().unregisterOnSharedPreferenceChangeListener(prefL);
        logSession(prefs(), false); // service stopped: the session ends here
        flushApp(prefs(), trk(prefs()).closeAll(System.currentTimeMillis(), true));
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(1);
        return super.onUnbind(i);
    }

    @Override public void onInterrupt() { removeChips(); }

    void refreshNote() {
        SharedPreferences sp = prefs();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (!sp.getBoolean("notif", true)) { nm.cancel(1); return; }
        boolean running = sp.getBoolean("run", true), on = running && sp.getBoolean("on", false);
        PendingIntent toggle = PendingIntent.getBroadcast(this, 1,
            new Intent(ACTION_TOGGLE).setPackage(getPackageName()), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent open = PendingIntent.getActivity(this, 2, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = MainActivity.noteBuilder(this).setSmallIcon(R.drawable.ic_bolt)
            .setContentTitle("Vamsify")
            .setContentText(I18n.t(sp, !running ? "Stopped. Open the app to start" : on ? "Auto-accept is on" : "Auto-accept is paused"))
            .setOngoing(true).setContentIntent(open)
            .addAction(R.drawable.ic_bolt, I18n.t(sp, on ? "Pause" : "Resume"), toggle).build();
        nm.notify(1, n);
    }

    // =====================================================================
    // event handling
    // =====================================================================
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        SharedPreferences sp = prefs();
        if (e.getPackageName() == null || !sp.getBoolean("run", true)) return; // stopped by the driver: no reading, no timers, no overlays
        String pkg = e.getPackageName().toString();
        if (pkg.equals(getPackageName())) { AccessibilityNodeInfo es = e.getSource(); if (es != null && isOverlay(es)) return; }
        events++; lastPkg = pkg; // diagnostics, shown via long-press on the app name
        boolean watched = sp.getString("pkgs", MainActivity.DEFAULT_PKGS).contains(pkg)
            || (SampleActivity.visible && pkg.equals(getPackageName())); // the in-app test screen counts as a driver app

        // floating round bubble: visible over the driver app, hidden when another app comes to the front
        if (sp.getBoolean("bubble", true)) {
            if (watched) showBubble(sp);
            else if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && !pkg.startsWith("com.android.systemui") && !pkg.contains("inputmethod") && !pkg.contains("keyboard")) removeBubble();
        }
        if (watched && !pkg.equals(getPackageName())) { checkDuty(pkg); noteDriverActive(sp); trackApp(sp, pkg); }
        boolean auto = sp.getBoolean("on", false), showChip = sp.getBoolean("chip", true), reject = sp.getBoolean("reject", false);
        boolean trip = sp.getBoolean("trip", true);
        // rides are logged whatever the switches say, so a watched driver app is always read (chips only show if enabled)
        if (!watched) { if (!auto && !showChip && !reject && !trip) removeChips(); return; }
        if (e.getEventType() == AccessibilityEvent.TYPE_VIEW_CLICKED) { onClick(e, sp, pkg); return; }
        // throttle bursts of events, but always process the final one so the chip never shows a previous order
        if (System.currentTimeMillis() - lastRun < 150) { trailPkg = pkg; h.removeCallbacks(trail); h.postDelayed(trail, 180); return; }
        analyze(pkg, e.getSource());
    }

    static boolean isOverlay(AccessibilityNodeInfo n) {
        AccessibilityWindowInfo w = n.getWindow();
        return w != null && w.getType() == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY;
    }

    String trailPkg = "";
    final Runnable trail = () -> analyze(trailPkg, null);
    String curPkg = "";
    // Rapido slides cards around without telling accessibility, so while cards are showing we look again every 0.7 s
    final Runnable tick = () -> { if (!chips.isEmpty()) analyze(curPkg, null); };

    /** The screen text is kept only while the driver has diagnostics on, and then with names, addresses and numbers removed. */
    void saveDump(SharedPreferences sp, String raw) {
        if (sp.getBoolean("diag", false)) sp.edit().putString("dump", Redact.dump(raw, Profile.cur)).apply();
        else if (sp.contains("dump")) sp.edit().remove("dump").apply();
    }

    /** The response delay the driver set, kept inside the allowed minimum and maximum (also settings). */
    static long delayMs(SharedPreferences sp) {
        return Guards.delayMs(MainActivity.pref(sp, "delay", 1500), MainActivity.pref(sp, "delay_min", 500), MainActivity.pref(sp, "delay_max", 5000));
    }

    // ---- when auto-accept holds off: low battery, no network, a trip in progress
    long lastAcceptMs = -1, batteryAt; int batteryPct = -1; boolean charging;
    String guardReason(SharedPreferences sp, long now) {
        if (now - batteryAt > 15000) { // the battery reading is a cheap sticky broadcast, but not worth repeating on every event
            batteryAt = now;
            Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b != null) {
                int lv = b.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1), sc = b.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100);
                batteryPct = lv < 0 ? -1 : lv * 100 / Math.max(1, sc);
                charging = b.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0;
            }
        }
        double minBat = MainActivity.pref(sp, "min_battery", 0);
        boolean needNet = sp.getBoolean("need_network", false);
        boolean online = true;
        if (needNet) {
            try {
                android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
                android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
                online = nc != null && nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
            } catch (RuntimeException e) { Diag.err("svc:network-state", e); }
        }
        long hold = (long) (MainActivity.pref(sp, "trip_hold", 0) * 60000);
        switch (Guards.check(batteryPct, charging, minBat, online, needNet, lastAcceptMs < 0 ? -1 : now - lastAcceptMs, hold)) {
            case Guards.BATTERY: return String.format(Locale.US, I18n.t(sp, "Battery is at %s%%, below your limit of %s%%"), String.valueOf(batteryPct), MainActivity.n(minBat));
            case Guards.NETWORK: return I18n.t(sp, "No internet connection");
            case Guards.TRIP: return I18n.t(sp, "A ride was accepted a moment ago. Waiting for the trip to finish");
            default: return null;
        }
    }

    // ---- per-app screen config (assets/apps.txt, replaced by files/apps.txt when present)
    Profile.Set profs; long profStamp = -1;
    void useProfile(String pkg) {
        File f = new File(getFilesDir(), "apps.txt");
        long stamp = f.exists() ? f.lastModified() : 0;
        if (profs == null || stamp != profStamp) {
            try (InputStream in = stamp != 0 ? new FileInputStream(f) : getAssets().open("apps.txt")) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n; (n = in.read(buf)) > 0; ) bo.write(buf, 0, n);
                Profile.Set ps = Profile.parse(bo.toString("UTF-8"), prefs().getString("lang", "en"));
                if (ps.byPkg.get("*").fare != null) { profs = ps; profStamp = stamp; }
            } catch (Exception e) { android.util.Log.w("Vamsify", "apps.txt not read: " + e); }
        }
        if (profs != null) Profile.cur = profs.get(pkg);
    }

    void analyze(String pkg, AccessibilityNodeInfo src) {
        useProfile(pkg);
        SharedPreferences sp = prefs();
        long now = System.currentTimeMillis();
        String guard = sp.getBoolean("on", false) ? guardReason(sp, now) : null; // why auto-accept holds off right now, shown on the status card
        if (!java.util.Objects.equals(guard == null ? "" : guard, sp.getString("guard", ""))) sp.edit().putString("guard", guard == null ? "" : guard).apply();
        boolean auto = sp.getBoolean("on", false) && guard == null, showChip = sp.getBoolean("chip", true), reject = sp.getBoolean("reject", false);
        boolean trip = sp.getBoolean("trip", true);
        lastRun = now;
        h.removeCallbacks(trail);

        List<AccessibilityNodeInfo> roots = new ArrayList<>();
        for (AccessibilityWindowInfo w : getWindows()) {
            if (w.getType() == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue; // our own chips, bubble and popup are never card text
            AccessibilityNodeInfo r = w.getRoot();
            if (r != null && pkg.contentEquals(r.getPackageName())) roots.add(r);
        }
        if (src != null && !isOverlay(src)) { // read the window that fired the event
            AccessibilityNodeInfo top = src;
            for (AccessibilityNodeInfo p = src.getParent(); p != null; p = p.getParent()) top = p;
            roots.add(top);
        }
        if (roots.isEmpty()) {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r != null) roots.add(r);
        }
        if (roots.isEmpty()) return;

        // read each ride card by where its text sits on screen, so several cards (and cards whose Accept is hidden) all work
        StringBuilder text = new StringBuilder(), dump = new StringBuilder();
        List<AccessibilityNodeInfo> accepts = new ArrayList<>(), rejects = new ArrayList<>();
        for (AccessibilityNodeInfo r : roots) { collect(r, text, dump); findAll(r, Profile.cur.accept, accepts); findAll(r, Profile.cur.reject, rejects); }
        List<Card> cards = readCards(roots, accepts, rejects);
        if (cards.isEmpty()) cards = cardsFromButtons(accepts, sp);
        lastCards = cards;

        if (cards.isEmpty()) {
            alerted.clear(); skipped.clear(); offered.clear(); firstSeen.clear();
            h.removeCallbacks(tick);
            removeChips();
            saveDump(sp, "pkg=" + pkg + "\nresult=no ride request on screen\n\n" + dump);
            return;
        }

        StringBuilder summary = new StringBuilder();
        refreshAway(sp);
        breakReminder(sp);
        // Go To / Stay In: the driver's own priority rules, matched against the addresses on the card
        boolean goOn = sp.getBoolean("goto_on", false), stayOn = sp.getBoolean("stay_on", false);
        boolean strictGo = goOn && sp.getBoolean("goto_strict", false), strictStay = stayOn && sp.getBoolean("stay_strict", false);
        String goAreas = sp.getString("goto_areas", ""), stayAreas = sp.getString("stay_areas", "");
        List<Avoid.Zone> avoidZones = Avoid.parse(sp.getString("avoid", ""));
        boolean avoidPick = sp.getBoolean("avoid_pick", true), avoidDrop = sp.getBoolean("avoid_drop", true);
        for (Card c : cards) {
            double dist = (c.pickup == null ? 0 : c.pickup) + (c.drop == null ? 0 : c.drop);
            c.type = MainActivity.rideType(sp, c.text);
            c.perKm = MainActivity.perKm(c.fare, c.pickup, c.drop);
            c.dist = dist;
            c.fuel = MainActivity.costPerKm(sp, c.type) * dist;
            c.verdict = Double.isNaN(c.perKm) ? -1 : MainActivity.verdict(c.perKm, MainActivity.targetFor(sp, c.type));
            c.key = c.fare + "|" + c.pickup + "|" + c.drop;
            c.reason = auto ? decide(sp, c.fare, c.pickup, c.drop, c.mins, c.type) : null;
            boolean go = goOn && AreaMatch.hasAny(c.dropAddr, goAreas);
            boolean stay = stayOn && AreaMatch.hasAny(c.pickupAddr, stayAreas) && AreaMatch.hasAny(c.dropAddr, stayAreas);
            c.rank = go ? 2 : stay ? 1 : 0;
            c.tag = go ? "Go To" : stay ? "Stay In" : "";
            if (auto && c.reason == null && (strictGo || strictStay) && !((strictGo && go) || (strictStay && stay)))
                c.reason = I18n.t(sp, strictGo && strictStay ? "Ride is outside your Go To and Stay In areas"
                    : strictGo ? "Drop is outside your Go To areas" : "Ride is outside your Stay In areas");
            if (!avoidZones.isEmpty()) { // areas picked on the map: "" = still looking the address up, a name = inside that area
                String av = avoidCheck(c, avoidZones, avoidPick, avoidDrop, now);
                if (av != null && av.isEmpty()) c.hold = true;
                else if (av != null) {
                    c.tag = "Avoid"; c.rank = 0;
                    if (auto && c.reason == null) c.reason = I18n.t(sp, "In an area you avoid") + ": " + av;
                }
            }
            summary.append("card fare=").append(c.fare).append(" pickup=").append(c.pickup).append(" drop=").append(c.drop)
                .append(" mins=").append(c.mins).append(" type=").append(c.type)
                .append(" reason=").append(c.reason).append('\n');
        }
        saveDump(sp, "pkg=" + pkg + " cards=" + cards.size() + "\n" + summary + "\n" + dump);

        // which card auto-accept takes, and a plain-language status for every card (shown on its chip)
        Card pick = null;
        boolean cooling = auto && now - lastClick < MainActivity.pref(sp, "cool", 4) * 1000;
        if (auto && !cooling)
            for (Card c : cards)
                if (c.accept != null && c.reason == null && !c.hold && !recentlyAccepted(c.key, now) && (pick == null || better(c, pick, PrefsGuard.getInt(sp, "sort", 0)))) pick = c;
        for (Card c : cards) {
            boolean pending = c.key.equals(pendingKey) && now < pendingUntil; // chosen already, waiting out the response delay
            c.statusGood = c == pick || pending;
            if (!auto) c.status = guard != null ? guard : I18n.t(sp, "Auto-accept is paused");
            else if (c == pick || pending) c.status = I18n.t(sp, "Accepting this ride") + (c.dist > 0 ? "  ·  " + I18n.t(sp, "Score") + " " + MainActivity.score(sp, c.fare, c.dist, c.type) : "");
            else if (recentlyAccepted(c.key, now)) c.status = I18n.t(sp, "Already accepted");
            else if (c.reason != null) c.status = c.reason;
            else if (c.hold) c.status = I18n.t(sp, "Checking the area");
            else if (c.accept == null) c.status = I18n.t(sp, "Accept button not visible");
            else if (cooling) c.status = I18n.t(sp, "Waiting after the last accept");
            else c.status = I18n.t(sp, "Another ride has priority");
        }

        if (showChip) showChips(cards); else removeChips();
        curPkg = pkg;
        h.removeCallbacks(tick);
        if (showChip) h.postDelayed(tick, 450);

        Card bestNew = null; // one alert per new ride; when several appear together, for the best-rated
        for (Card c : cards) {
            if (alerted.add(c.key) && c.verdict >= 0 && (bestNew == null || c.verdict > bestNew.verdict)) bestNew = c;
            if (c.reason != null && skipped.add(c.key)) MainActivity.addSkip(sp, c.reason, c.fare);
            if (offered.add(c.key) && (LOG_SAMPLE || !pkg.equals(getPackageName()))) { // first sight of this offer: remember it for the forecasts, never in the way
                try { Store.get(this).log(now, pkg, c.key, c.fare, c.pickup, c.drop, c.mins, c.type, c.reason); Health.record(sp, c.pickup, c.drop); } catch (Exception ex) { Diag.err("svc:optional", ex); }
            }
        }
        if (bestNew != null) notifyRide(sp, bestNew);

        if (pick != null) {
            final Card chosen = pick;
            long delay = delayMs(sp);
            lastClick = now; lastAcceptMs = now; autoTapUntil = now + delay + 2500;
            pendingKey = chosen.key; pendingUntil = now + delay + 1500;
            acceptedAt.put(chosen.key, now);
            if (!pkg.equals(getPackageName())) { MainActivity.addRide(sp, pkg, chosen); geocodePickup(sp, chosen.pickupAddr, chosen.fare); }
            try { Store.get(this).markAccepted(chosen.key); } catch (Exception ex) { Diag.err("svc:optional", ex); }
            refreshApp(sp, pkg, now);
            h.postDelayed(() -> tap(chosen.accept), delay);
            if (trip) h.postDelayed(() -> showTrip(chosen), delay + 700);
        } else if (reject && now - lastClick >= 4000) {
            // optional: decline a card rated Low (only when nothing was accepted)
            for (Card c : cards) {
                if (c.verdict != 0) continue;
                if (c.reject != null) {
                    final AccessibilityNodeInfo rj = c.reject;
                    lastClick = now;
                    MainActivity.addSkip(sp, I18n.t(sp, "Declined: rated Low"), c.fare);
                    h.postDelayed(() -> tap(rj), delayMs(sp));
                    break;
                }
            }
        }
    }

    // ---- areas to avoid (picked on the map)
    // Decision order: area name in the address (instant, offline) -> remembered coordinates (GeoCache, survives restarts) -> a
    // short hold while one background lookup runs. A slow or failed lookup never blocks the decision for longer than avoid_wait_ms.
    GeoCache geo;
    final Set<String> geoPending = new HashSet<>();   // normalised addresses being looked up (main thread only)
    final Map<String, Long> firstSeen = new HashMap<>();
    long geoFailUntil;                                // after a failed lookup (no network...) stop asking until then
    volatile long geoLastEnd;                         // when the last lookup finished, for the gap between lookups
    java.util.concurrent.ThreadPoolExecutor geoPool;  // one worker: lookups run one after another

    GeoCache geoCache(SharedPreferences sp, long now) {
        if (geo == null) {
            geo = new GeoCache((int) Math.min(2000, MainActivity.pref(sp, "geo_cache_max", 500)),
                (long) (MainActivity.pref(sp, "geo_cache_days", 30) * 86_400_000d), (long) (MainActivity.pref(sp, "geo_miss_min", 30) * 60_000d));
            geo.load(sp.getString("geo_cache", ""), now);
        }
        return geo;
    }

    /** null = not in an avoided area, "" = the address is still being looked up (hold briefly), otherwise the name of the area it is in. */
    String avoidCheck(Card c, List<Avoid.Zone> zs, boolean pick, boolean drop, long now) {
        SharedPreferences sp = prefs();
        long wait = (long) Math.max(0, Math.min(3000, MainActivity.pref(sp, "avoid_wait_ms", 800)));
        GeoCache gc = geoCache(sp, System.currentTimeMillis());
        boolean unknown = false;
        for (String addr : new String[]{pick ? c.pickupAddr : null, drop ? c.dropAddr : null}) {
            if (addr == null || addr.trim().length() < 4) continue;
            String byName = Avoid.nameHit(zs, addr); // instant, works offline
            if (byName != null) return byName;
            double[] co = gc.get(addr, System.currentTimeMillis());
            if (co == null) { if (lookup(sp, addr)) unknown = true; }
            else if (co.length == 2) { String hit = Avoid.hit(zs, co[0], co[1]); if (hit != null) return hit; }
        }
        if (!unknown || wait == 0) return null; // nothing to wait for: decided by name only
        Long t0 = firstSeen.get(c.key);
        if (t0 == null) { if (firstSeen.size() > 200) firstSeen.clear(); firstSeen.put(c.key, now); return ""; }
        return now - t0 < wait ? "" : null;
    }

    /** Starts one background lookup unless it is cached, already running, rate limited or pointless. True = an answer is on its way. */
    boolean lookup(SharedPreferences sp, final String addr) {
        final String key = GeoCache.norm(addr);
        if (key.isEmpty() || !android.location.Geocoder.isPresent()) return false;
        if (geoPending.contains(key)) return true;
        long nowMs = System.currentTimeMillis();
        if (nowMs < geoFailUntil || geoPending.size() >= 6) return false;
        geoPending.add(key);
        final long gap = (long) Math.max(0, Math.min(10_000, MainActivity.pref(sp, "geo_gap_ms", 400)));
        final long failMs = (long) (Math.max(0, MainActivity.pref(sp, "geo_fail_s", 60)) * 1000);
        final android.location.Location near = lastLocation(this);
        if (geoPool == null) {
            geoPool = new java.util.concurrent.ThreadPoolExecutor(1, 1, 30, java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.LinkedBlockingQueue<Runnable>());
            geoPool.allowCoreThreadTimeOut(true);
        }
        geoPool.execute(() -> {
            double[] found = null; // null = the lookup itself failed (no network, no service); empty = it worked and found nothing
            try {
                long idle = geoLastEnd + gap - android.os.SystemClock.elapsedRealtime();
                if (idle > 0 && idle <= gap) Thread.sleep(idle);
                android.location.Geocoder g = new android.location.Geocoder(this, Locale.getDefault());
                List<android.location.Address> r = near == null ? g.getFromLocationName(addr, 1)
                    : g.getFromLocationName(addr, 1, near.getLatitude() - 0.5, near.getLongitude() - 0.5, near.getLatitude() + 0.5, near.getLongitude() + 0.5);
                found = r != null && !r.isEmpty() ? new double[]{r.get(0).getLatitude(), r.get(0).getLongitude()} : new double[0];
            } catch (Exception e) { Diag.err("svc:geocode", e); }
            geoLastEnd = android.os.SystemClock.elapsedRealtime();
            final double[] result = found;
            h.post(() -> {
                geoPending.remove(key);
                long t = System.currentTimeMillis();
                if (result == null) { geoFailUntil = t + failMs; return; }
                GeoCache gc = geoCache(prefs(), t);
                if (result.length == 2) gc.put(addr, result[0], result[1], t); else gc.putMiss(addr, t);
                prefs().edit().putString("geo_cache", gc.save()).apply();
            });
        });
        return true;
    }

    static String shorten(String s) { return s.length() > 90 ? s.substring(0, 90) + "\u2026" : s; }

    /** Go To beats Stay In beats neither; ties follow the driver's sort choice, then the nearest pickup. */
    static boolean better(Card a, Card b, int sort) {
        return RideOrder.better(a.rank, a.perKm, a.fare, a.fare - a.fuel, a.pickup, b.rank, b.perKm, b.fare, b.fare - b.fuel, b.pickup, sort);
    }

    static boolean nearer(Card a, Card b) {
        return (a.pickup == null ? 1e9 : a.pickup) < (b.pickup == null ? 1e9 : b.pickup);
    }

    /** The rider tapped Accept themselves: log the ride and show the trip details. */
    void onClick(AccessibilityEvent e, SharedPreferences sp, String pkg) {
        useProfile(pkg);
        AccessibilityNodeInfo src = e.getSource();
        if (src == null || walk(src, Profile.cur.accept) == null) return; // not an Accept button
        long now = System.currentTimeMillis();
        if (now < autoTapUntil) return; // our own tap, already handled
        Rect r = new Rect();
        src.getBoundsInScreen(r);
        int slack = (int) (40 * density());
        Card hit = null;
        for (Card c : lastCards) {
            if (c.acceptBounds.isEmpty()) continue;
            Rect a = new Rect(c.acceptBounds);
            a.inset(-slack, -slack);
            if (a.contains(r.centerX(), r.centerY())) { hit = c; break; }
        }
        if (hit == null) { // the tapped view was a wrapper around the button: take the card whose Accept button is closest
            int best = Integer.MAX_VALUE;
            for (Card c : lastCards) {
                if (c.acceptBounds.isEmpty()) continue;
                int d = Math.abs(c.acceptBounds.centerY() - r.centerY());
                if (d < best) { best = d; hit = c; }
            }
        }
        if (hit == null) return;
        lastClick = now;
        if (recentlyAccepted(hit.key, now)) return; // already saved
        acceptedAt.put(hit.key, now);
        lastAcceptMs = now;
        if (!pkg.equals(getPackageName())) { MainActivity.addRide(sp, pkg, hit); geocodePickup(sp, hit.pickupAddr, hit.fare); }
        try { Store.get(this).markAccepted(hit.key); } catch (Exception ex) { Diag.err("svc:optional", ex); }
        refreshApp(sp, pkg, now);
        if (sp.getBoolean("trip", true)) showTrip(hit);
    }

    // =====================================================================
    // reading the cards
    // =====================================================================
    /** Reads every ride card on screen by where its text sits (see CardLayout); each card gets its own Accept and Reject. */
    List<Card> readCards(List<AccessibilityNodeInfo> roots, List<AccessibilityNodeInfo> accepts, List<AccessibilityNodeInfo> rejects) {
        List<CardLayout.Box> boxes = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (AccessibilityNodeInfo r : roots) addBoxes(r, boxes, seen);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        List<Card> out = new ArrayList<>();
        for (CardLayout.Region rg : CardLayout.split(boxes, dm.widthPixels, dm.heightPixels)) {
            List<String> lines = rg.lines();
            String t = TextUtils.join("\n", lines);
            double[] fs = FareParser.parse(lines);
            List<Double> kms = distances(lines, t);
            if (fs == null || kms.isEmpty()) continue;
            Card c = fromLines(lines, t, fs, kms);
            c.node = (AccessibilityNodeInfo) rg.head.ref;
            c.fareBounds.set(rg.head.left, rg.head.top, rg.head.right, rg.head.bottom);
            if (rg.dist1 != null) c.distBounds.set(rg.dist1.left, rg.dist1.top, rg.dist1.right, rg.dist1.bottom);
            c.accept = firstIn(accepts, rg.start, rg.end); // may be null when the app hides this card's button
            if (c.accept != null) c.accept.getBoundsInScreen(c.acceptBounds);
            c.reject = firstIn(rejects, rg.start, rg.end);
            out.add(c);
        }
        return out;
    }

    /** Fallback for layouts CardLayout cannot read: climb from each Accept button to the container holding a fare and a distance. */
    List<Card> cardsFromButtons(List<AccessibilityNodeInfo> accepts, SharedPreferences sp) {
        List<Card> cards = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (AccessibilityNodeInfo a : accepts) {
            Rect r = new Rect();
            a.getBoundsInScreen(r);
            if (!seen.add(r.toShortString())) continue; // same window reached twice
            Card c = buildCard(a, sp);
            if (c != null) { c.acceptBounds = r; cards.add(c); }
        }
        return cards;
    }

    static AccessibilityNodeInfo firstIn(List<AccessibilityNodeInfo> nodes, int start, int end) {
        AccessibilityNodeInfo best = null;
        int bestTop = Integer.MAX_VALUE;
        Rect r = new Rect();
        for (AccessibilityNodeInfo n : nodes) {
            n.getBoundsInScreen(r);
            if (r.top >= start && r.top < end && r.top < bestTop) { best = n; bestTop = r.top; }
        }
        return best;
    }

    static void addBoxes(AccessibilityNodeInfo n, List<CardLayout.Box> out, Set<String> seen) {
        if (n == null) return;
        CharSequence tx = n.getText(), d = n.getContentDescription();
        String s = (tx != null ? tx.toString() : d != null ? d.toString() : "").trim();
        if (!s.isEmpty()) {
            Rect b = new Rect();
            n.getBoundsInScreen(b);
            if (!b.isEmpty() && seen.add(b.toShortString() + s)) out.add(new CardLayout.Box(s, b.left, b.top, b.right, b.bottom, n));
        }
        for (int i = 0; i < n.getChildCount(); i++) addBoxes(n.getChild(i), out, seen);
    }

    /** Builds a Card from a card's text lines: price, distances, pickup and drop places, drop duration. */
    static Card fromLines(List<String> lines, String t, double[] fs, List<Double> kms) {
        Card c = new Card();
        c.text = t; c.fare = fs[0] + fs[1]; c.base = fs[0]; c.bonus = fs[1];
        c.pickup = kms.get(0);
        c.drop = kms.size() > 1 ? kms.get(1) : null;
        int ik = -1, ik2 = -1;
        for (int i = 0; i < lines.size(); i++) {
            String s = lines.get(i);
            if (s.length() <= 24 && Profile.cur.dist.matcher(s).find()) {
                if (ik < 0) ik = i; else { ik2 = i; break; }
            }
        }
        if (ik >= 0) c.pickupAddr = place(lines, ik + 1, ik2 < 0 ? lines.size() : ik2);
        if (ik2 >= 0) {
            c.dropAddr = place(lines, ik2 + 1, lines.size());
            for (int i = ik2; i < Math.min(lines.size(), ik2 + 4); i++) {
                Matcher m = Profile.cur.mins.matcher(lines.get(i));
                if (m.find()) { c.mins = Integer.parseInt(m.group(1)); break; }
            }
        }
        return c;
    }

    /** Climbs from an Accept button to the smallest container that holds one fare and a distance (the card). */
    Card buildCard(AccessibilityNodeInfo accept, SharedPreferences sp) {
        for (AccessibilityNodeInfo p = accept.getParent(); p != null; p = p.getParent()) {
            if (countAccept(p) > 1) return null; // reached the list holding several cards
            List<String> lines = new ArrayList<>();
            gather(p, lines);
            String t = TextUtils.join("\n", lines);
            double[] fs = FareParser.parse(lines);
            List<Double> kms = distances(lines, t);
            if (fs == null || kms.isEmpty()) continue;
            Card c = fromLines(lines, t, fs, kms);
            c.accept = accept; c.node = p;
            AccessibilityNodeInfo fn = fareNode(p);
            if (fn != null) fn.getBoundsInScreen(c.fareBounds);
            return c;
        }
        return null;
    }

    /** Distances in km from the card's short text lines ("0.9 km", "400 m"); falls back to any "x km" in the text. */
    static List<Double> distances(List<String> lines, String text) {
        List<Double> out = new ArrayList<>();
        for (String s : lines) {
            if (s.length() > 24) continue;
            Matcher m = Profile.cur.dist.matcher(s);
            if (m.find()) {
                double v = Double.parseDouble(m.group(1));
                out.add(m.group(2).equalsIgnoreCase("m") ? v / 1000 : v);
            }
        }
        return out.isEmpty() ? all(Profile.cur.km, text) : out;
    }

    /** First reasonably long text line in [from, to): a street or place name, not a distance or button. */
    static String place(List<String> lines, int from, int to) {
        for (int i = from; i < Math.min(to, lines.size()); i++) {
            String s = lines.get(i).trim();
            if (s.length() > 10 && !Profile.cur.dist.matcher(s).find() && !Profile.cur.mins.matcher(s).find() && !Profile.cur.fare.matcher(s).find())
                return s;
        }
        return "";
    }

    static void gather(AccessibilityNodeInfo n, List<String> lines) {
        if (n == null) return;
        if (n.getText() != null) lines.add(n.getText().toString());
        if (n.getContentDescription() != null) lines.add(n.getContentDescription().toString());
        for (int i = 0; i < n.getChildCount(); i++) gather(n.getChild(i), lines);
    }

    static AccessibilityNodeInfo fareNode(AccessibilityNodeInfo n) {
        if (n == null) return null;
        CharSequence s = n.getText();
        if (s != null && s.length() < 14 && Profile.cur.fare.matcher(s).find()) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo f = fareNode(n.getChild(i));
            if (f != null) return f;
        }
        return null;
    }

    static int countAccept(AccessibilityNodeInfo n) {
        if (n == null) return 0;
        int c = 0;
        for (CharSequence s : new CharSequence[]{n.getText(), n.getContentDescription()})
            if (s != null) if (Profile.isLabel(s, Profile.cur.accept)) { c++; break; }
        for (int i = 0; i < n.getChildCount(); i++) c += countAccept(n.getChild(i));
        return c;
    }

    // =====================================================================
    // earnings chips: one small chip per card, beside the fare, draggable
    // =====================================================================
    void showChips(List<Card> cards) {
        SharedPreferences sp = prefs();
        float d = density();
        List<int[]> pos = new ArrayList<>();
        List<Card> shown = new ArrayList<>();
        for (Card c : cards) {
            if (c.node != null && !c.node.isVisibleToUser()) continue;
            int x, y;
            if (!c.fareBounds.isEmpty()) { x = c.fareBounds.right + (int) (10 * d); y = c.fareBounds.top - (int) (2 * d); }
            else { x = c.acceptBounds.left; y = c.acceptBounds.top - (int) (46 * d); }
            pos.add(new int[]{x, y, c.fareBounds.height(), c.distBounds.isEmpty() ? -1 : c.distBounds.top, c.distBounds.height(), c.fareBounds.bottom, c.distBounds.right});
            shown.add(c);
        }
        render(sp, shown, pos);
    }

    Bitmap logoBmp;

    Bitmap logo() {
        if (logoBmp == null)
            try (java.io.InputStream in = getAssets().open("logo.png")) { logoBmp = BitmapFactory.decodeStream(in); }
            catch (java.io.IOException ex) { Diag.err("svc:chip-just-has-no-logo", ex); }
        return logoBmp;
    }

    void render(SharedPreferences sp, List<Card> cs, List<int[]> pos) {
        float d = density();
        DisplayMetrics dm = getResources().getDisplayMetrics();
        while (chips.size() > cs.size()) { removeChipView(chips.remove(chips.size() - 1)); chipBase.remove(chipBase.size() - 1); }
        while (chips.size() < cs.size()) { chips.add(newChip()); chipBase.add(new int[7]); }
        for (int i = 0; i < cs.size(); i++) {
            Card c = cs.get(i);
            chips.get(i).fit = 1f;
            chips.get(i).bind(c, sp);
            chips.get(i).key = c.key;
            System.arraycopy(pos.get(i), 0, chipBase.get(i), 0, 7);
        }
        relayoutChips(dm);
        h.removeCallbacks(hideChips);
        h.postDelayed(hideChips, 20000); // safety: never leave chips up if events stop
    }

    /**
     * Puts each chip where it covers nothing: beside the fare when there is room, otherwise on the pickup-distance row
     * to the right of the distance (never above the fare line, never over the distance number). When the free space is
     * too small the chip shrinks its own text to fit.
     */
    void relayoutChips(DisplayMetrics dm) {
        float d = density();
        int margin = (int) (8 * d), gap = (int) (8 * d);
        int pos = PrefsGuard.getInt(prefs(), "chip_pos", 0); // 0 automatic (beside the fare when it fits), 1 always beside the distance
        for (int i = 0; i < chips.size(); i++) {
            ChipView t = chips.get(i);
            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) t.getLayoutParams();
            int[] b = chipBase.get(i); // x, y beside the fare, fare height, distance top, distance height, fare bottom, distance right
            int bx = b[0], by = b[1], w, hh;

            int[] nat = t.naturalSize();
            boolean besideFare = pos == 0 && bx + nat[0] <= dm.widthPixels - margin;
            boolean hasRow = b[3] >= 0;
            if (besideFare || !hasRow) {
                int availW = dm.widthPixels - margin - bx;
                if (!besideFare) t.fitTo(Math.max(availW, nat[0] / 2), 0);   // no row known: shrink to the space beside the fare
                else t.fit = 1f;
                w = Math.max(t.getMeasuredWidth(), 1); hh = Math.max(t.getMeasuredHeight(), 1);
                if (!besideFare) { bx = dm.widthPixels - margin - w; by = b[1] + b[2] + (int) (4 * d); }
            } else {
                // the pickup-distance row: from the fare's bottom edge down to the distance row's bottom edge, right of the distance
                int left = Math.max(b[6] + gap, dm.widthPixels / 3);
                int availW = dm.widthPixels - margin - left;
                int rowBottom = b[3] + b[4], maxH = rowBottom - b[5] - (int) (2 * d);
                t.fitTo(availW, maxH);
                w = Math.max(t.getMeasuredWidth(), 1); hh = Math.max(t.getMeasuredHeight(), 1);
                bx = dm.widthPixels - margin - w;
                by = hh <= b[4] ? b[3] + (b[4] - hh) / 2 : rowBottom - hh;   // taller than the row: sit on its bottom edge and grow upward, not above the fare
                by = Math.max(by, b[5] + (int) (2 * d));
            }
            int[] off = drag.get(t.key);
            if (off != null) { bx += off[0]; by += off[1]; }
            lp.x = Math.max(0, Math.min(dm.widthPixels - margin - w, bx));             // never off the screen
            lp.y = Math.max(0, Math.min(dm.heightPixels - margin - hh, by));
            try { wm().updateViewLayout(t, lp); } catch (RuntimeException ex) { Diag.err("svc:removed-meanwhile", ex); }
        }
    }

    /** Tap on a chip: move every chip to the next position. A switch for drivers who cannot drag. */
    void cyclePosition() {
        SharedPreferences sp = prefs();
        int p = (Math.min(1, PrefsGuard.getInt(sp, "chip_pos", 0)) + 1) % 2;
        sp.edit().putInt("chip_pos", p).apply();
        drag.clear();
        relayoutChips(getResources().getDisplayMetrics());
        Toast.makeText(this, I18n.t(sp, new String[]{"Automatic", "Beside the distance"}[p]), Toast.LENGTH_SHORT).show();
    }

    ChipView newChip() {
        ChipView t = new ChipView(this, logo());
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        // drag a chip to move that chip only (lasts while this offer is on screen); a plain tap moves all chips to the next position
        t.setOnTouchListener(new View.OnTouchListener() {
            float sx, sy; int ox, oy; boolean moved;
            @Override public boolean onTouch(View v, MotionEvent ev) {
                String k = ((ChipView) v).key;
                float slop = 8 * density();
                switch (ev.getAction()) {
                    case MotionEvent.ACTION_DOWN: {
                        int[] cur = drag.get(k);
                        sx = ev.getRawX(); sy = ev.getRawY(); ox = cur == null ? 0 : cur[0]; oy = cur == null ? 0 : cur[1]; moved = false;
                        return true;
                    }
                    case MotionEvent.ACTION_MOVE:
                        if (Math.abs(ev.getRawX() - sx) > slop || Math.abs(ev.getRawY() - sy) > slop) moved = true;
                        if (moved) {
                            drag.put(k, new int[]{ox + (int) (ev.getRawX() - sx), oy + (int) (ev.getRawY() - sy)});
                            relayoutChips(getResources().getDisplayMetrics());
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved) cyclePosition();
                        return true;
                }
                return false;
            }
        });
        wm().addView(t, lp);
        return t;
    }

    void removeChipView(View t) {
        try { wm().removeView(t); } catch (RuntimeException ex) { Diag.err("svc:already-gone", ex); }
    }

    void removeChips() {
        h.removeCallbacks(hideChips);
        h.removeCallbacks(tick);
        for (ChipView t : chips) removeChipView(t);
        chips.clear(); chipBase.clear(); drag.clear();
    }

    // =====================================================================
    // trip details after accepting
    // =====================================================================
    /** Ride chaining: finds the drop on the map and, if the driver's own history has a good pickup area near it, adds one line to the trip card. */
    void chainHint(final SharedPreferences sp, final Card c, final LinearLayout box) {
        if (c.dropAddr == null || c.dropAddr.trim().length() < 4 || sp.getString("zones", "").isEmpty() || !android.location.Geocoder.isPresent()) return;
        final android.location.Location near = lastLocation(this);
        final java.util.Calendar arrive = java.util.Calendar.getInstance();
        arrive.add(java.util.Calendar.MINUTE, Math.max(0, c.mins));   // the hour the driver will be at the drop
        final int hour = arrive.get(java.util.Calendar.HOUR_OF_DAY);
        final String addr = c.dropAddr;
        new Thread(() -> {
            try {
                android.location.Geocoder g = new android.location.Geocoder(this, Locale.getDefault());
                List<android.location.Address> r = near == null ? g.getFromLocationName(addr, 1)
                    : g.getFromLocationName(addr, 1, near.getLatitude() - 0.5, near.getLongitude() - 0.5, near.getLatitude() + 0.5, near.getLongitude() + 0.5);
                if (r == null || r.isEmpty()) return;
                List<Chaining.Area> best = Chaining.rank(sp.getString("zones", ""), r.get(0).getLatitude(), r.get(0).getLongitude(), hour, 4, 2, 1);
                if (best.isEmpty()) return;
                final Chaining.Area a = best.get(0);
                final String line = I18n.t(sp, "Next") + ": " + a.name + "  ·  " + MainActivity.fmtDist(sp, a.distKm) + " " + I18n.t(sp, "from the drop")
                    + "  ·  " + I18n.t(sp, "usually") + " ₹" + Math.round(a.avgFare);
                h.post(() -> {
                    if (tripView != box) return;   // the card was closed meanwhile
                    TextView t = text(line, 13, pSub, false);
                    LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
                    tl.topMargin = (int) (10 * density());
                    box.addView(t, Math.max(0, box.getChildCount() - 1), tl);   // the buttons are the last child, so this goes just above them
                });
            } catch (Exception e) { Diag.err("svc:no-network-or-no-result-", e); }
        }).start();
    }

    void showTrip(Card c) {
        removeTrip();
        SharedPreferences sp = prefs();
        boolean dk = sp.getBoolean("dark", false);
        pBg = dk ? 0xFF151A25 : Color.WHITE; pFg = dk ? 0xFFF5F7FA : 0xFF0B0F19; pSub = dk ? 0xFFD2D8E4 : 0xFF1F2937;
        pLine = dk ? 0xFF2A3345 : 0xFFE6E8EE; pAcc = dk ? 0xFFF5F5F5 : 0xFF111111;
        float d = density();
        DisplayMetrics dm = getResources().getDisplayMetrics();

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (20 * d), (int) (18 * d), (int) (20 * d), (int) (16 * d));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(pBg); bg.setCornerRadius(0); bg.setStroke((int) d, pLine);
        box.setBackground(bg);

        TextView title = text(I18n.t(sp, "Ride accepted"), 20, pFg, true);
        box.addView(title);
        if (c.verdict >= 0) {
            TextView chip = text(I18n.t(sp, CHIP_NAME[c.verdict]) + "  ·  ₹" + String.format(Locale.US, "%.2f", c.perKm) + "/km", 13, CHIP_FG[c.verdict], true);
            GradientDrawable cb = new GradientDrawable();
            cb.setColor(CHIP_BG[c.verdict]); cb.setCornerRadius(0);
            chip.setBackground(cb);
            chip.setPadding((int) (10 * d), (int) (3 * d), (int) (10 * d), (int) (3 * d));
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2);
            cl.topMargin = (int) (8 * d);
            box.addView(chip, cl);
        }

        info(box, I18n.t(sp, "Pickup"), c.pickupAddr.isEmpty() ? "\u2013" : shorten(c.pickupAddr),
            c.pickup == null ? "" : MainActivity.fmtDist(sp, c.pickup) + " " + I18n.t(sp, "away"));
        String dropSub = (c.drop == null ? "" : MainActivity.fmtDist(sp, c.drop)) + (c.mins >= 0 ? "  ·  " + c.mins + " " + I18n.t(sp, "min") : "");
        info(box, I18n.t(sp, "Drop"), c.dropAddr.isEmpty() ? "\u2013" : shorten(c.dropAddr), dropSub);

        TextView money = text(I18n.t(sp, "Fare") + " ₹" + Math.round(c.fare) + (c.bonus > 0 ? " (\u20B9" + Math.round(c.base) + " + \u20B9" + Math.round(c.bonus) + ")" : "") + "  ·  " + I18n.t(sp, "fuel") + " ₹" + Math.round(c.fuel)
            + "  ·  " + I18n.t(sp, "You keep") + " ₹" + Math.round(c.fare - c.fuel), 14, pFg, true);
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(-1, -2);
        ml.topMargin = (int) (16 * d);
        box.addView(money, ml);

        LinearLayout buttons = new LinearLayout(this);
        TextView nav = button(I18n.t(sp, "Navigate to drop"), false);
        TextView ok = button(I18n.t(sp, "OK"), true);
        final String dropQuery = c.dropAddr;
        nav.setOnClickListener(v -> {
            if (!dropQuery.isEmpty()) {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(dropQuery))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
                catch (RuntimeException ex) { Toast.makeText(this, "No maps app found", Toast.LENGTH_SHORT).show(); }
            }
            removeTrip();
        });
        ok.setOnClickListener(v -> removeTrip());
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, (int) (46 * d), 1);
        b1.rightMargin = (int) (8 * d);
        buttons.addView(nav, b1);
        buttons.addView(ok, new LinearLayout.LayoutParams(0, (int) (46 * d), 1));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2);
        bl.topMargin = (int) (18 * d);
        box.addView(buttons, bl);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams((int) (dm.widthPixels * 0.9f), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.CENTER;
        tripView = box;
        wm().addView(box, lp);
        try { chainHint(sp, c, box); } catch (Exception ex) { Diag.err("svc:a-hint-is-optional", ex); }
        if (sp.getBoolean("voice", false)) sayTrip(sp, c);
        h.removeCallbacks(hideTrip);
        h.postDelayed(hideTrip, sp.getBoolean("voice", false) ? 10000 : 90000); // voice-first closes the card itself; otherwise never block the screen for good
    }

    void removeTrip() {
        h.removeCallbacks(hideTrip);
        if (tripView != null) {
            try { wm().removeView(tripView); } catch (RuntimeException ex) { Diag.err("svc:already-gone", ex); }
            tripView = null;
        }
    }

    TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif-medium", bold ? Typeface.BOLD : Typeface.NORMAL));
        return t;
    }

    void info(LinearLayout box, String label, String main, String sub) {
        float d = density();
        TextView l = text(label.toUpperCase(), 11, pSub, true);
        l.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, -2);
        ll.topMargin = (int) (16 * d);
        box.addView(l, ll);
        box.addView(text(main, 15, pFg, true));
        if (!sub.isEmpty()) box.addView(text(sub, 13, pSub, true));
    }

    TextView button(String s, boolean primary) {
        float d = density();
        TextView t = text(s, 14, primary ? (pAcc == 0xFF111111 ? Color.WHITE : 0xFF111111) : pFg, true);
        t.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(0);
        g.setColor(primary ? pAcc : pBg);
        if (!primary) g.setStroke((int) d, pAcc);
        t.setBackground(g);
        return t;
    }

    // =====================================================================
    // floating bubble
    // =====================================================================
    void showBubble(SharedPreferences sp) {
        updateBubbleRing();
        if (bubble != null) return;
        float d = density();
        int size = (int) (52 * d);
        bubble = new ImageView(this);
        bubble.setPadding((int) (5 * d), (int) (5 * d), (int) (5 * d), (int) (5 * d));
        try (java.io.InputStream in = getAssets().open("logo.png")) {
            bubble.setImageBitmap(android.graphics.BitmapFactory.decodeStream(in));
        } catch (java.io.IOException ex) { Diag.err("svc:ring-only", ex); }
        bubbleLp = new WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        bubbleLp.gravity = Gravity.TOP | Gravity.START;
        bubbleLp.x = PrefsGuard.getInt(sp, "bx", (int) (8 * d));
        bubbleLp.y = PrefsGuard.getInt(sp, "by", (int) (220 * d));
        final WindowManager wm = wm();
        bubble.setOnTouchListener(new View.OnTouchListener() {
            float sx, sy; int ox, oy; boolean moved; long down;
            @Override public boolean onTouch(View v, MotionEvent ev) {
                float slop = 8 * v.getResources().getDisplayMetrics().density;
                switch (ev.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        sx = ev.getRawX(); sy = ev.getRawY(); ox = bubbleLp.x; oy = bubbleLp.y; moved = false; down = System.currentTimeMillis();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (Math.abs(ev.getRawX() - sx) > slop || Math.abs(ev.getRawY() - sy) > slop) moved = true;
                        if (moved) {
                            bubbleLp.x = ox + (int) (ev.getRawX() - sx); bubbleLp.y = oy + (int) (ev.getRawY() - sy);
                            wm.updateViewLayout(v, bubbleLp);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        SharedPreferences s = prefs();
                        if (moved) s.edit().putInt("bx", bubbleLp.x).putInt("by", bubbleLp.y).apply();
                        else if (System.currentTimeMillis() - down > 600)
                            startActivity(new Intent(AcceptService.this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        else {
                            boolean on = !s.getBoolean("on", false);
                            s.edit().putBoolean("on", on).apply();
                            Toast.makeText(AcceptService.this, I18n.t(s, on ? "Auto-accept is on" : "Auto-accept is paused"), Toast.LENGTH_SHORT).show();
                        }
                        return true;
                }
                return false;
            }
        });
        wm.addView(bubble, bubbleLp);
        updateBubbleRing();
    }

    /** Green ring = auto-accept on, grey ring = paused. */
    void updateBubbleRing() {
        if (bubble == null) return;
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(Color.WHITE);
        g.setStroke((int) (3 * density()), prefs().getBoolean("on", false) ? 0xFF1E8E4E : 0xFF98A2B3);
        bubble.setBackground(g);
    }

    void removeBubble() {
        if (bubble != null) {
            try { wm().removeView(bubble); } catch (RuntimeException ex) { Diag.err("svc:already-gone", ex); }
            bubble = null;
        }
    }

    // =====================================================================
    // alerts: vibration by rating, spoken, screen flash
    // =====================================================================
    TextToSpeech tts;
    boolean ttsReady;
    View flashView;

    /** One alert per new ride (the best of any that appear together), in the ways the driver chose. */
    void notifyRide(SharedPreferences sp, Card c) {
        Vibrator vib = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (c.verdict == 2 && sp.getBoolean("alert", true)) alert();
        else if (sp.getBoolean("vib_verdict", false) && c.verdict < 2 && vib != null)
            vib.vibrate(c.verdict == 1 ? new long[]{0, 250} : new long[]{0, 600}, -1); // Average: one medium buzz; Low: one long buzz
        int speak = sp.getBoolean("voice", false) ? 2 : PrefsGuard.getInt(sp, "speak", 0); // voice-first speaks every ride
        if (speak == 2 || (speak == 1 && c.verdict == 2)) speak(sp, c);
        if (sp.getBoolean("flash", false)) flash(c.verdict);
    }

    /** Plays the alerts for a made-up ride, so drivers can check what they chose. */
    void testAlerts(int verdict) {
        Card c = new Card();
        c.fare = new double[]{15, 24, 33}[verdict]; c.dist = 3.7; c.fuel = 9; c.perKm = c.fare / 3.7; c.verdict = verdict;
        notifyRide(prefs(), c);
    }

    void speak(SharedPreferences sp, Card c) {
        say(sp, lang -> I18n.tl(lang, CHIP_NAME[c.verdict]) + ". " + MainActivity.fmtDist(sp, c.dist) + " " + I18n.tl(lang, "total") + ". "
            + I18n.tl(lang, "Keep") + " " + Math.round(c.fare - c.fuel) + " " + I18n.tl(lang, "rupees") + ".");
    }

    /** Speaks a sentence in the app language, or in English when the phone has no voice for it. The engine is started on first use and released when idle. */
    void say(SharedPreferences sp, java.util.function.Function<String, String> build) {
        if (tts == null) {
            pendingSp = sp; pendingMsg = build;
            tts = new TextToSpeech(this, st -> h.post(() -> {
                ttsReady = st == TextToSpeech.SUCCESS;
                java.util.function.Function<String, String> f = pendingMsg;
                pendingMsg = null;
                if (ttsReady && f != null) sayNow(pendingSp, f);
            }));
            return;
        }
        if (!ttsReady) { pendingSp = sp; pendingMsg = build; return; } // still starting: say it as soon as it is ready
        sayNow(sp, build);
    }

    void sayNow(SharedPreferences sp, java.util.function.Function<String, String> build) {
        String lang = sp.getString("lang", "en");
        int r = tts.setLanguage(new Locale(lang, "IN"));
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            lang = "en";
            tts.setLanguage(new Locale("en", "IN"));
        }
        tts.speak(build.apply(lang), TextToSpeech.QUEUE_FLUSH, null, "say");
        h.removeCallbacks(ttsIdle);
        h.postDelayed(ttsIdle, 30000);
    }

    final Runnable ttsIdle = this::releaseSpeech;
    SharedPreferences pendingSp;
    java.util.function.Function<String, String> pendingMsg;

    void releaseSpeech() {
        h.removeCallbacks(ttsIdle);
        pendingMsg = null;
        if (tts != null) { tts.shutdown(); tts = null; ttsReady = false; }
    }

    /** Voice-first mode: reads out what the trip card shows, so the driver never has to look. */
    void sayTrip(SharedPreferences sp, Card c) {
        say(sp, lang -> {
            StringBuilder sb = new StringBuilder(I18n.tl(lang, "Ride accepted")).append(". ");
            if (c.pickup != null) sb.append(I18n.tl(lang, "Pickup")).append(' ').append(MainActivity.fmtDist(sp, c.pickup)).append(' ').append(I18n.tl(lang, "away")).append(". ");
            if (c.drop != null) {
                sb.append(I18n.tl(lang, "Drop")).append(' ').append(MainActivity.fmtDist(sp, c.drop));
                if (c.mins >= 0) sb.append(", ").append(c.mins).append(' ').append(I18n.tl(lang, "min"));
                sb.append(". ");
            }
            return sb.append(I18n.tl(lang, "You keep")).append(' ').append(Math.round(c.fare - c.fuel)).append(' ').append(I18n.tl(lang, "rupees")).append('.').toString();
        });
    }

    /** A brief tint over the whole screen, green / amber / red by rating, for drivers who cannot hear the beep. */
    void flash(int verdict) {
        removeFlash();
        int[] cols = {0x66FF5252, 0x66B26A00, 0x6600C853};
        View v = new View(this);
        v.setBackgroundColor(cols[Math.max(0, Math.min(2, verdict))]);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
        flashView = v;
        try { wm().addView(v, lp); } catch (RuntimeException ex) { flashView = null; return; }
        h.postDelayed(this::removeFlash, 350);
    }

    void removeFlash() {
        if (flashView != null) {
            try { wm().removeView(flashView); } catch (RuntimeException ex) { Diag.err("svc:already-gone", ex); }
            flashView = null;
        }
    }

    void alert() {
        Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (v != null) v.vibrate(new long[]{0, 120, 80, 120}, -1);
        try { new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80).startTone(ToneGenerator.TONE_PROP_ACK, 200); }
        catch (RuntimeException ex) { Diag.err("svc:no-audio-available", ex); }
    }

    // =====================================================================
    // matching helpers
    // =====================================================================
    static List<Double> all(Pattern p, String s) {
        List<Double> out = new ArrayList<>();
        Matcher m = p.matcher(s);
        while (m.find()) out.add(Double.valueOf(m.group(1)));
        return out;
    }

    /** Nudges the driver to rest. ponytail: only checked while a ride card is on screen; use an alarm if that is too late. */
    void breakReminder(SharedPreferences sp) {
        double every = MainActivity.pref(sp, "brk_every", 0);
        if (every <= 0 || sp.getBoolean("break_on", false)) return;
        long first = Long.MAX_VALUE, now = System.currentTimeMillis();
        for (MainActivity.Ride r : MainActivity.parseRides(sp)) if (r.t >= MainActivity.midnight() && r.t < first) first = r.t;
        if (first == Long.MAX_VALUE) return;
        long last = Math.max(first, (long) MainActivity.pref(sp, "brk_last", 0));
        if (now - last <= every * 3600000L) return;
        sp.edit().putString("brk_last", String.valueOf(now)).apply();
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(9, MainActivity.noteBuilder(this).setSmallIcon(R.drawable.ic_bolt)
            .setContentTitle(I18n.t(sp, "Time for a break")).setContentText(MainActivity.n(every) + " h").build());
    }

    /** Looks up the pickup address with the phone's own Geocoder (free, no key) and remembers it for the pickup-areas list. */
    void geocodePickup(final SharedPreferences sp, final String addr, final double fare) {
        if (addr == null || addr.trim().length() < 4 || !android.location.Geocoder.isPresent()) return;
        final android.location.Location near = lastLocation(this);
        final int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        new Thread(() -> {
            try {
                android.location.Geocoder g = new android.location.Geocoder(this, Locale.getDefault());
                List<android.location.Address> r = near == null ? g.getFromLocationName(addr, 1)
                    : g.getFromLocationName(addr, 1, near.getLatitude() - 0.5, near.getLongitude() - 0.5, near.getLatitude() + 0.5, near.getLongitude() + 0.5);
                if (r == null || r.isEmpty()) return;
                double la = r.get(0).getLatitude(), lo = r.get(0).getLongitude();
                float[] d = new float[1];
                if (near != null) { // a match in another city is a wrong match
                    android.location.Location.distanceBetween(near.getLatitude(), near.getLongitude(), la, lo, d);
                    if (d[0] > 60000) return;
                }
                MainActivity.addZone(sp, la, lo, fare, hour, addr.split(",")[0].trim());
            } catch (Exception e) { Diag.err("svc:no-network-or-no-result-", e); }
        }).start();
    }

    static double awayKm = -1; // distance from the driver's base, refreshed on every analyze; -1 = unknown

    /** Freshest last-known fix from any provider, or null (no permission, GPS off). */
    static android.location.Location lastLocation(Context ctx) {
        if (ctx.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) return null;
        android.location.LocationManager lm = (android.location.LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
        android.location.Location best = null;
        try {
            for (String p : lm.getProviders(true)) {
                android.location.Location l = lm.getLastKnownLocation(p);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
        } catch (Exception e) { Diag.err("svc:provider-vanished", e); }
        return best;
    }

    void refreshAway(SharedPreferences sp) {
        awayKm = -1;
        if (MainActivity.pref(sp, "radius", 0) <= 0 || sp.getString("base_lat", "").isEmpty()) return;
        android.location.Location l = lastLocation(this);
        if (l == null) return;
        float[] out = new float[1];
        try { android.location.Location.distanceBetween(l.getLatitude(), l.getLongitude(), Double.parseDouble(sp.getString("base_lat", "")), Double.parseDouble(sp.getString("base_lon", "")), out); }
        catch (Exception e) { return; }
        awayKm = out[0] / 1000.0;
    }

    /** Returns a plain-language reason the ride does not meet the filters, or null if it does. */
    static String decide(SharedPreferences sp, Double fare, Double km, Double drop, int mins, String type) {
        return Engine.decide(sp, fare, km, drop, mins, type, awayKm, () -> {
            Engine.Day d = new Engine.Day();
            long mid = MainActivity.midnight();
            for (MainActivity.Ride r : MainActivity.parseRides(sp)) if (r.t >= mid) { d.rides++; d.km += r.km(); d.earned += r.fare; if (r.t < d.first) d.first = r.t; }
            return d;
        }, java.util.Calendar.getInstance());
    }

    // own tree walk: findAccessibilityNodeInfosByText returns nothing on Rapido's overlay
    static void findAll(AccessibilityNodeInfo n, String[] labels, List<AccessibilityNodeInfo> out) {
        if (n == null) return;
        boolean hit = false;
        for (CharSequence s : new CharSequence[]{n.getText(), n.getContentDescription()})
            if (!hit && s != null) for (String l : labels) if (s.toString().trim().equalsIgnoreCase(l)) { hit = true; break; }
        if (hit) { out.add(n); return; } // no need to look inside a matching node
        for (int i = 0; i < n.getChildCount(); i++) findAll(n.getChild(i), labels, out);
    }

    static AccessibilityNodeInfo walk(AccessibilityNodeInfo n, String[] labels) {
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        findAll(n, labels, out);
        return out.isEmpty() ? null : out.get(0);
    }

    void tap(AccessibilityNodeInfo n) {
        for (AccessibilityNodeInfo c = n; c != null; c = c.getParent())
            if (c.isClickable() && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return;
        // fallback: real touch at the button's centre (works for custom-drawn buttons)
        Rect b = new Rect(); n.getBoundsInScreen(b);
        Path p = new Path(); p.moveTo(b.exactCenterX(), b.exactCenterY());
        dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 80)).build(), null, null);
    }

    static void collect(AccessibilityNodeInfo n, StringBuilder text, StringBuilder dump) {
        if (n == null) return;
        CharSequence tx = n.getText(), d = n.getContentDescription();
        if (tx != null) text.append(tx).append('\n');
        if (d != null) text.append(d).append('\n');
        if (tx != null || d != null || n.isClickable())
            dump.append(n.getClassName()).append(" | ").append(tx).append(" | ").append(d)
                .append(n.isClickable() ? " | clickable" : "").append(n.isSelected() ? " | selected" : "").append(n.isChecked() ? " | checked" : "").append('\n');
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), text, dump);
    }

    static Double first(Pattern p, String s) {
        Matcher m = p.matcher(s);
        return m.find() ? Double.valueOf(m.group(1)) : null;
    }
}
