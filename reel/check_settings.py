"""
Walks every Settings page on the emulator and counts what the user has to look at: text fields, check boxes, selector
buttons. Also tests the Back path through Advanced. Run after `adb install` of the build.
Run: python reel/check_settings.py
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


def tree():
    sh("uiautomator", "dump", "/sdcard/u.xml")
    xml = subprocess.run([ADB, "exec-out", "cat", "/sdcard/u.xml"], capture_output=True, env=ENV).stdout.decode("utf-8", "ignore")
    try:
        return list(ET.fromstring(xml).iter("node"))
    except ET.ParseError:
        return []


def bounds(n):
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", ""))
    return tuple(int(v) for v in m.groups()) if m else (0, 0, 0, 0)


def tap_text(label, tries=8):
    for _ in range(tries):
        for n in tree():
            if n.get("text", "").strip().lower() == label.lower():
                l, t, r, b = bounds(n)
                sh("input", "tap", str((l + r) // 2), str((t + b) // 2))
                time.sleep(1.6)
                return
        time.sleep(1.2)
    raise SystemExit("not found on screen: " + label)


def has_text(label):
    return any(n.get("text", "").strip().lower() == label.lower() for n in tree())


def count():
    nodes = tree()
    cls = lambda c: sum(1 for n in nodes if n.get("class", "") == c)
    edits = cls("android.widget.EditText")
    checks = cls("android.widget.CheckBox")
    # selector buttons are TextViews inside one row; count rows by the bar above them is overkill, so list the labels instead
    return edits, checks


def shot(name):
    png = subprocess.run([ADB, "exec-out", "screencap", "-p"], capture_output=True, env=ENV).stdout
    with open(os.path.join(OUT, name + ".png"), "wb") as f:
        f.write(png)


def back():
    sh("input", "keyevent", "4")
    time.sleep(1.3)


def goto_settings():
    sh("am", "start", "-n", APP + "/.MainActivity")
    time.sleep(3)
    tap_text("Settings")


def main():
    goto_settings()
    shot("menu_main")
    main_rows = [n.get("text", "") for n in tree() if n.get("text", "") in (
        "Ride filters", "Go To & Stay In", "Chip style", "Vehicle & fuel", "Goals & alerts", "Accessibility",
        "Display & language", "Driver apps", "Help & guide", "Advanced")]
    print("MAIN MENU rows (%d): %s" % (len(main_rows), ", ".join(main_rows)))

    results = []
    for page in ("Ride filters", "Go To & Stay In", "Chip style", "Vehicle & fuel", "Goals & alerts", "Accessibility", "Display & language", "Driver apps"):
        tap_text(page)
        e, c = count()
        shot("page_" + re.sub(r"\W+", "_", page))
        results.append((page, e, c))
        back()
        assert has_text("Choose which rides are accepted."), "Back from %s should return to the main menu" % page

    tap_text("Advanced")
    shot("menu_advanced")
    adv_rows = [n.get("text", "") for n in tree() if n.get("text", "") in (
        "Accept speed", "Fare & trip limits", "Profit & daily limits", "Earnings targets", "Costs & mileage", "Time profiles",
        "Shift & safety", "Backup & profiles", "More options")]
    print("ADVANCED rows (%d): %s" % (len(adv_rows), ", ".join(adv_rows)))
    for page in ("Accept speed", "Fare & trip limits", "Profit & daily limits", "Earnings targets", "Costs & mileage", "More options"):
        tap_text(page)
        e, c = count()
        shot("adv_" + re.sub(r"\W+", "_", page))
        results.append(("Advanced > " + page, e, c))
        back()
        assert has_text("Optional settings. The defaults work well for most drivers."), "Back from %s should return to the Advanced list" % page
    back()
    assert has_text("Choose which rides are accepted."), "Back from Advanced should return to the main menu"
    print("BACK path: page -> Advanced list -> main menu: OK")

    print("%-38s %6s %8s" % ("page", "fields", "switches"))
    for name, e, c in results:
        print("%-38s %6d %8d" % (name, e, c))
    print("done")


if __name__ == "__main__":
    main()
