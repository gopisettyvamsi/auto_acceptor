"""
Drives the ride-test build on the emulator: first-run setup, auto-accept a sample ride, open it from Home and from History,
read the details screen, mark it completed, cancel it, delete it. Saves real screenshots.
Run: python reel/build_ridetest.py && python reel/check_details.py
"""
import os, re, subprocess, sys, time
import xml.etree.ElementTree as ET

ADB = os.path.expandvars(r"$LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe")
APP = "com.edvenswa.autoaccept"
ENV = dict(os.environ, MSYS_NO_PATHCONV="1")
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "check")
os.makedirs(OUT, exist_ok=True)


def sh(*a):
    return subprocess.run([ADB, "shell", *a], capture_output=True, env=ENV)


def nodes():
    sh("uiautomator", "dump", "/sdcard/u.xml")
    xml = subprocess.run([ADB, "exec-out", "cat", "/sdcard/u.xml"], capture_output=True, env=ENV).stdout.decode("utf-8", "ignore")
    try:
        root = ET.fromstring(xml)
    except ET.ParseError:
        return []
    out = []
    for n in root.iter("node"):
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", ""))
        if m:
            out.append((n.get("text", ""), n.get("content-desc", ""), tuple(int(v) for v in m.groups())))
    return out


def texts():
    return [t for t, _, _ in nodes() if t]


def find(label, contains=False, tries=8):
    for i in range(tries):
        for text, desc, (l, t, r, b) in nodes():
            for s in (text.strip().lower(), desc.strip().lower()):
                if s == label.lower() or (contains and label.lower() in s):
                    return (l + r) // 2, (t + b) // 2
        if i >= 1:   # screens grew taller (progress card on Home): look further down
            sh("input", "swipe", "540", "1900", "540", "900", "350")
        time.sleep(1.2)
    raise SystemExit("not found on screen: " + label)


def go(label, wait=1.8, contains=False):
    x, y = find(label, contains)
    sh("input", "tap", str(x), str(y))
    time.sleep(wait)


def shot(name):
    # the screenshot is read as bytes by this process, never through a shell redirect (which corrupts PNGs on Windows)
    png = subprocess.run([ADB, "exec-out", "screencap", "-p"], capture_output=True, env=ENV).stdout
    with open(os.path.join(OUT, name + ".png"), "wb") as f:
        f.write(png)


def settle():
    quiet = 0
    for i in range(60):
        ns = nodes()
        if any("isn't responding" in t for t, _, _ in ns):
            quiet = 0
            for t, _, (l, tp, r, b) in ns:
                if t == "Wait":
                    sh("input", "tap", str((l + r) // 2), str((tp + b) // 2))
        else:
            quiet += 1
        if quiet >= 6:
            return
        time.sleep(8)
    raise SystemExit("the emulator never settled")


def ensure_service():
    svc = APP + "/" + APP + ".AcceptService"
    for _ in range(5):
        sh("settings", "put", "secure", "enabled_accessibility_services", svc)
        sh("settings", "put", "secure", "accessibility_enabled", "1")
        sh("am", "force-stop", APP)
        time.sleep(2)
        sh("settings", "put", "secure", "enabled_accessibility_services", svc)
        sh("am", "start", "-n", APP + "/.MainActivity")
        time.sleep(7)
        if "label=Vamsify" in sh("dumpsys", "accessibility").stdout.decode("utf-8", "ignore"):
            return
        sh("settings", "put", "secure", "enabled_accessibility_services", "")
        time.sleep(2)
    raise SystemExit("the accessibility service would not turn on")


def check(cond, msg):
    print(("PASS  " if cond else "FAIL  ") + msg, flush=True)
    if not cond:
        check.failed += 1


check.failed = 0


def main():
    settle()
    sh("pm", "clear", APP)
    sh("am", "start", "-n", APP + "/.MainActivity")
    time.sleep(7)
    for label in ("Continue", "Continue", "Continue", "Get started"):
        go(label, 2.2)
    try:
        go("Allow", 2.5)
    except SystemExit:
        pass
    ensure_service()

    # accept a ride from the sample screen with auto-accept on
    go("Auto-accept", 2.0)                           # the switch (exact match: its description is just "Auto-accept")
    go("Sample ride", 9.0)
    time.sleep(8)                                    # response delay, then the tap and the trip card
    shot("d1_after_accept")
    sh("input", "tap", "951", "2005")                # OK on the trip card
    time.sleep(2)
    sh("input", "keyevent", "4")
    time.sleep(2)

    # Home: the ongoing ride card
    ts = texts()
    check("Ongoing ride" in ts, "Home shows an 'Ongoing ride' card after accepting")
    shot("d2_home_ongoing")

    # open it from Home
    go("Ongoing ride", 2.5, contains=True)
    ts = texts()
    shot("d3_details_ongoing")
    check("Ride details" in ts, "tapping the ongoing card opens 'Ride details'")
    check("Ongoing" in ts, "the details say Ongoing")
    check("Not recorded" not in ts, "the pickup and drop addresses are both recorded")
    check(any(t.endswith("away") for t in ts), "the pickup distance is shown ('... away')")
    check(any(t.startswith("Pickup") or t == "PICKUP" for t in ts) and "DROP" in ts, "the Pickup and Drop sections are present")
    check("Base fare" in ts and "Extra from customer" in ts, "the fare is split into base fare and the customer's extra")
    sh("input", "swipe", "540", "2000", "540", "700", "400")
    time.sleep(1.2)
    ts = texts()
    shot("d3b_details_buttons")
    check("Mark completed" in ts and "Cancel ride" in ts and "Navigate to drop" in ts and "Delete ride" in ts, "the action buttons are present")

    # mark completed
    go("Mark completed", 2.0)
    ts = texts()
    check("Completed" in ts and "Mark completed" not in ts, "after 'Mark completed' the state is Completed and the button is gone")
    shot("d4_details_completed")

    # Back goes to the history list; open the same ride from there
    sh("input", "keyevent", "4")
    time.sleep(1.5)
    ts = texts()
    check("Ride history" in ts, "Back from the details returns to the history list")
    go("Ride details", 2.0, contains=True)           # the row's description starts with these words
    check("Ride details" in texts() and "ROUTE" in texts(), "tapping a row in History opens the details")
    shot("d5_details_from_history")

    # cancel: the ride stops counting
    sh("input", "swipe", "540", "2000", "540", "700", "400")
    time.sleep(1.0)
    go("Cancel ride", 1.5)
    go("Cancel ride", 2.0)                           # the dialog's confirm button has the same text
    ts = texts()
    check("Cancelled" in ts and "Cancel ride" not in ts, "after cancelling the state is Cancelled")
    shot("d6_details_cancelled")
    sh("input", "keyevent", "4")
    time.sleep(1.5)
    go("Ride details", 2.0, contains=True)            # the same ride again, from the list
    check("Cancelled" in texts(), "the cancelled ride shows as Cancelled when opened again")
    sh("input", "keyevent", "4")
    time.sleep(1.5)

    # no ride is recorded twice: the sample screen offers three different rides, so at most three can exist
    go("Home", 2.0)
    rides_today = [t for t in texts() if t.endswith("rides accepted today") or t.endswith("ride accepted today")]
    print("Home says:", rides_today, flush=True)
    check(bool(rides_today) and int(rides_today[0].split()[0]) <= 3, "no ride was accepted twice (at most 3 rides for 3 different cards)")

    # delete every ride, one by one
    go("History", 2.0)
    for _ in range(6):
        if "Nothing here yet." in texts():
            break
        go("Ride details", 2.0, contains=True)
        sh("input", "swipe", "540", "2000", "540", "700", "400")
        time.sleep(1.0)
        go("Delete ride", 1.5)
        go("Delete", 2.0)
    check("Ride history" in texts() and "Nothing here yet." in texts(), "after deleting them all, History is empty again")

    print("RESULT: %d failed" % check.failed)
    print("done")


if __name__ == "__main__":
    main()
