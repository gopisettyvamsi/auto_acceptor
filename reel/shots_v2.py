"""
Captures the screenshots of the redesigned app on the emulator into reel/shots_v2/ (deterministic: same data, same order).

It builds a SCREENSHOT-ONLY copy of the app in %TEMP%\\shots_v2_build and installs it on the emulator. Never publish that copy. What differs from the real app,
only in the temporary copy, never in the project:
  - the "3 Orders" sample screen saves accepted rides and offers (as reel/build_ridetest.py does), so the lists and the chip can be shown;
  - the first start reads extras (s_<key>, b_<key>, i_<key>, hist, skips, sess, offers) and writes them into the settings, so the screens have the same data every run;
  - the setup check counts the emulator as having a driver app (it has none), so Home reads Ready.
The data is made up: rides spread over the last days, a few skipped offers and a short timetable.

Run (emulator running):  python reel/shots_v2.py          (add --nobuild to reuse the installed copy)
"""
import io, os, shutil, subprocess, sys, time

HERE = os.path.dirname(os.path.abspath(__file__))
PROJECT = os.path.dirname(HERE)
sys.path.insert(0, HERE)
import check_details as cd   # generic emulator helpers: sh, nodes, find, go, settle, ensure_service

APP = cd.APP
ADB = cd.ADB
ENV = cd.ENV
OUT = os.path.join(HERE, "shots_v2")
DST = os.path.join(os.environ["LOCALAPPDATA"], "Temp", "shots_v2_build")
os.makedirs(OUT, exist_ok=True)
sh = cd.sh


def rd(p): return io.open(p, encoding="utf-8").read()
def wr(p, s): io.open(p, "w", encoding="utf-8", newline="\n").write(s)


def sub1(s, old, new):
    assert s.count(old) == 1, ("expected one match", old[:70], s.count(old))
    return s.replace(old, new)


def build():
    if os.path.exists(DST):
        shutil.rmtree(DST)
    os.makedirs(os.path.join(DST, "public"))
    shutil.copytree(os.path.join(PROJECT, "app"), os.path.join(DST, "app"))
    for f in ("build.ps1", "debug.keystore"):
        shutil.copy(os.path.join(PROJECT, f), os.path.join(DST, f))
    d = os.path.join(DST, "app", "src", "com", "edvenswa", "autoaccept")
    p = os.path.join(d, "AcceptService.java")
    s = rd(p)
    s = s.replace("if (!pkg.equals(getPackageName())) MainActivity.addRide(", "if (true) MainActivity.addRide(")
    s = sub1(s, "LOG_SAMPLE = false", "LOG_SAMPLE = true")
    wr(p, s)
    p = os.path.join(d, "MainActivity.java")
    s = rd(p)
    s = sub1(s, "        applyDefaults(this, sp);\n        PrefsGuard.sanitize(sp);", """        applyDefaults(this, sp);
        seed(getIntent());
        PrefsGuard.sanitize(sp);""")
    s = sub1(s, "    boolean driverAppInstalled() {", """    boolean driverAppInstalled() { return true; }
    boolean driverAppInstalledReal() {""")
    s = sub1(s, "    void askNotificationPermission() {", """    /** SCREENSHOT BUILD ONLY: writes made-up data given as intent extras. */
    void seed(Intent in) {
        if (in == null || in.getExtras() == null) return;
        SharedPreferences.Editor ed = sp.edit();
        boolean any = false;
        for (String k : in.getExtras().keySet()) {
            Object v = in.getExtras().get(k);
            if (k.startsWith("s_")) { ed.putString(k.substring(2), ((String) v).replace('~', '\\n')); any = true; }
            else if (k.startsWith("b_")) { ed.putBoolean(k.substring(2), (Boolean) v); any = true; }
            else if (k.startsWith("i_")) { ed.putInt(k.substring(2), (Integer) v); any = true; }
            else if (k.startsWith("l_")) { ed.putLong(k.substring(2), Long.parseLong((String) v)); any = true; }
            else if (k.equals("offers")) {
                for (String o : ((String) v).split(";")) {
                    String[] f = o.split(",");
                    long ts = Long.parseLong(f[0]); double fare = Double.parseDouble(f[2]), pk = Double.parseDouble(f[3]), dr = Double.parseDouble(f[4]);
                    boolean acc = f[6].equals("1");
                    String key = fare + "|" + pk + "|" + dr;
                    Store.get(this).log(ts, f[1], key, fare, pk, dr, Integer.parseInt(f[5]), "Bike", acc ? null : "Fare below your minimum");
                    if (acc) Store.get(this).markAccepted(key + "");
                }
                any = true;
            }
        }
        if (any) ed.commit();
    }

    void askNotificationPermission() {""")
    wr(p, s)
    r = subprocess.run(["powershell", "-NoProfile", "-File", os.path.join(DST, "build.ps1")], cwd=DST, capture_output=True, text=True)
    apk = os.path.join(DST, "public", "auto-acceptor.apk")
    if "error:" in r.stdout + r.stderr or not os.path.exists(apk):
        print((r.stdout + r.stderr)[-1500:])
        sys.exit("screenshot build failed")
    out = subprocess.run([ADB, "install", "-r", apk], capture_output=True, text=True, env=ENV).stdout.strip()
    print("installed:", out)


def shot(name):
    png = subprocess.run([ADB, "exec-out", "screencap", "-p"], capture_output=True, env=ENV).stdout
    with open(os.path.join(OUT, name + ".png"), "wb") as f:
        f.write(png)
    print("shot", name, len(png), flush=True)


def tap(label, wait=1.8, contains=False):
    cd.go(label, wait, contains)


SVC = APP + "/" + APP + ".AcceptService"


def start(extras=None, wait=5, svc=True):
    """Cold start of the app, with optional made-up data. The accessibility service is switched on again after the stop."""
    sh("am", "force-stop", APP)
    time.sleep(1)
    sh("settings", "put", "secure", "enabled_accessibility_services", SVC if svc else "")
    sh("settings", "put", "secure", "accessibility_enabled", "1" if svc else "0")
    args = ["am", "start", "-n", APP + "/.MainActivity"]
    for k, v in (extras or {}).items():
        if isinstance(v, bool):
            args += ["--ez", k, "true" if v else "false"]
        elif isinstance(v, int):
            args += ["--ei", k, str(v)]
        else:
            args += ["--es", k, "'" + v + "'"]
    sh(*args)
    time.sleep(wait)


def data():
    """Made-up rides: ids are times in ms. Returns the extras for the first seeded start."""
    now = int(time.time() * 1000)
    MIN, DAY = 60000, 86400000
    # (minutes ago, app, fare, pickup, drop, type, mins, status, pickup address, drop address)
    rides = [
        (6, "Rapido", 62, 1.1, 5.2, "Bike", 18, "ongoing", "Cyber Towers, HITEC City", "Kukatpally Housing Board Colony, Hyderabad"),
        (50, "Rapido", 48, 0.9, 3.6, "Bike", 14, "completed", "Madhapur Metro Station", "Jubilee Hills Check Post"),
        (105, "Uber Driver", 85, 1.6, 7.4, "Bike", 26, "completed", "Gachibowli Stadium", "Banjara Hills Road No 12"),
        (190, "Rapido", 36, 0.4, 2.9, "Bike", 11, "completed", "Kondapur Junction", "Botanical Garden, Kondapur"),
        (24 * 60 + 90, "Rapido", 54, 1.2, 4.8, "Bike", 17, "completed", "Hitech City", "Begumpet Airport"),
        (24 * 60 + 200, "Uber Driver", 120, 2.4, 11.0, "Bike", 34, "completed", "Financial District", "Secunderabad Station"),
        (2 * 24 * 60 + 100, "Rapido", 44, 0.7, 3.9, "Bike", 13, "completed", "Miyapur Metro", "Nizampet Road"),
        (2 * 24 * 60 + 260, "Rapido", 71, 1.5, 6.1, "Bike", 22, "completed", "Gachibowli Stadium", "Mindspace Madhapur"),
        (3 * 24 * 60 + 80, "Rapido", 39, 0.8, 3.1, "Bike", 12, "completed", "Kukatpally", "KPHB Phase 1"),
        (4 * 24 * 60 + 150, "Uber Driver", 96, 1.9, 8.8, "Bike", 29, "completed", "Hitech City", "Charminar"),
        (5 * 24 * 60 + 60, "Rapido", 58, 1.0, 5.0, "Bike", 16, "completed", "Madhapur", "Banjara Hills"),
        (6 * 24 * 60 + 120, "Rapido", 66, 1.3, 5.9, "Bike", 19, "completed", "Kondapur", "Jubilee Hills"),
    ]
    hist, offers = [], []
    for ago, app, fare, pk, dr, ty, mins, st, pa, da in rides:
        t = now - ago * MIN
        hist.append("|".join([str(t), app, str(float(fare)), str(pk), str(dr), ty, str(mins), "", st, pa, da]))
        pkg = "com.ubercab.driver" if app.startswith("Uber") else "com.rapido.rider"
        offers.append("%d,%s,%s,%s,%s,%d,1" % (t, pkg, float(fare), pk, dr, mins))
    skips = [(35, "Fare \u20b920 is below your minimum of \u20b930", 20.0),
             (140, "Pickup 4.2 km is farther than your limit of 3 km", 52.0),
             (24 * 60 + 40, "Pays \u20b94.8 per km, below your minimum of \u20b96", 38.0)]
    sk = ["%d|%s|%s" % (now - a * MIN, r, f) for a, r, f in skips]
    for a, r, f in skips:
        offers.append("%d,com.rapido.rider,%s,%s,%s,%d,0" % (now - a * MIN, f, 4.0, 4.0, 10))
    # timetable: one session today and two earlier days, as "start,end;..."
    sess = []
    import datetime
    midnight = datetime.datetime.now().replace(hour=0, minute=0, second=0, microsecond=0).timestamp() * 1000
    spans = [(2, 8.5, 13.0), (2, 16.0, 20.5), (1, 9.0, 12.5), (1, 17.0, 21.25)]
    for back, a, b in spans:
        sess.append("%d,%d" % (midnight - back * DAY + a * 3600000, midnight - back * DAY + b * 3600000))
    sess.append("%d,%d" % (now - 190 * MIN, now - 20 * MIN))
    return {
        "s_hist": "~".join(hist), "s_skips": "~".join(sk), "s_sess": ";".join(sess), "offers": ";".join(offers),
        "b_onboarded": True, "b_on": True, "s_goal": "900", "s_fare": "30", "s_dist": "3", "s_dropmax": "15", "s_perkm": "6",
        "l_drv_last": str(now - 25 * MIN),
    }


def main(nobuild=False):
    if not nobuild:
        build()
    cd.settle()
    sh("input", "keyevent", "224")      # wake
    sh("dumpsys", "deviceidle", "whitelist", "+" + APP)   # battery use "unrestricted", so Home reads Ready
    sh("settings", "put", "system", "accelerometer_rotation", "0")

    # ---- first run: reset, then the three steps
    sh("pm", "clear", APP)
    sh("settings", "put", "secure", "enabled_accessibility_services", "")
    time.sleep(1)
    start(wait=4, svc=False)
    shot("01_welcome")
    tap("Get started")
    shot("02_service")
    tap("Continue without it")
    shot("03_apps")

    # ---- Home with made-up data. The service is turned on first, so Home reads Ready.
    sh("pm", "clear", APP)
    time.sleep(1)
    cd.ensure_service()
    sh("dumpsys", "deviceidle", "whitelist", "+" + APP)
    start(data(), wait=5)
    sh("am", "start", "-n", APP + "/.MainActivity")
    time.sleep(3)
    shot("05_home_running")
    tap("App is running", 1.5, contains=True)           # the pinned Start/Stop bar: stop
    shot("04_home_stopped")
    tap("App is stopped", 1.5, contains=True)           # start again
    start({"b_dark": True}, wait=4)
    shot("06_home_dark")
    start({"b_dark": False}, wait=4)

    # ---- tabs
    tap("Trips")
    shot("07_trips")
    sh("input", "swipe", "540", "1800", "540", "700", "300")
    time.sleep(1)
    shot("07b_trips_scrolled")
    tap("Earnings")
    time.sleep(2.5)
    shot("08_earnings")
    sh("input", "swipe", "540", "1800", "540", "600", "300")
    time.sleep(1.5)
    shot("08b_earnings_scrolled")
    sh("input", "swipe", "540", "600", "540", "1900", "300")
    time.sleep(1)
    tap("Timetable")
    time.sleep(1.2)
    shot("10_timetable")
    sh("input", "keyevent", "4")
    time.sleep(1)

    # ---- ride details: open the second ride (a completed one) from Trips
    tap("Trips")
    sh("input", "swipe", "540", "700", "540", "1100", "200")
    time.sleep(0.5)
    tap("Ride details", 2.0, contains=True)
    shot("09_ride_detail")
    sh("input", "swipe", "540", "1800", "540", "700", "300")
    time.sleep(1)
    shot("09b_ride_detail_bottom")
    sh("input", "keyevent", "4")
    time.sleep(1)

    # ---- settings
    tap("Settings")
    time.sleep(1.2)
    shot("11_settings_top")
    sh("input", "swipe", "540", "1800", "540", "500", "300")
    time.sleep(1)
    shot("11b_settings_middle")
    sh("input", "swipe", "540", "1800", "540", "400", "300")
    time.sleep(1)
    shot("11c_settings_bottom")

    # ---- the chip on the sample ride screen (rating Low / Average / Worth it against a 12 per km minimum)
    start({"s_perkm": "12", "b_on": False}, wait=4)
    tap("Settings")
    sh("input", "swipe", "540", "1800", "540", "300", "300")
    time.sleep(0.8)
    tap("Help")
    tap("Try a sample ride", 3.0)
    time.sleep(2.5)
    shot("12_chip_on_ride")
    sh("input", "keyevent", "4")
    # restore the rule used everywhere else
    start({"s_perkm": "6"}, wait=3)
    print("done:", OUT)


if __name__ == "__main__":
    main("--nobuild" in sys.argv)
