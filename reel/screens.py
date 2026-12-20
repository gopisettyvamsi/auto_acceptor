"""
Captures the app screens used in the scrolling strip on the download page, from one clean run on the emulator.
Needs the ride-test build (python reel/build_ridetest.py) so the sample screen's ride is saved for the History screens.
Output: reel/shots/NN_name.png (full size). Then: python reel/make_site_images.py
Run: python reel/screens.py
"""
import os, sys, time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import check_details as cd

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "shots")
os.makedirs(OUT, exist_ok=True)
sh, go, find, texts, settle, ensure_service = cd.sh, cd.go, cd.find, cd.texts, cd.settle, cd.ensure_service


def shot(name):
    import subprocess
    png = subprocess.run([cd.ADB, "exec-out", "screencap", "-p"], capture_output=True, env=cd.ENV).stdout
    with open(os.path.join(OUT, name + ".png"), "wb") as f:
        f.write(png)


def back(wait=1.4):
    sh("input", "keyevent", "4")
    time.sleep(wait)


def type_into(label, value):
    x, y = find(label)
    sh("input", "tap", str(x), str(y + 120))
    time.sleep(0.6)
    for _ in range(6):
        sh("input", "keyevent", "67")
    sh("input", "text", str(value))
    time.sleep(0.7)
    back(0.6)


def main():
    settle()
    for f in os.listdir(OUT):
        os.remove(os.path.join(OUT, f))
    sh("pm", "clear", cd.APP)
    sh("am", "start", "-n", cd.APP + "/.MainActivity")
    time.sleep(7)
    shot("01_welcome")
    for label in ("Continue", "Continue", "Continue", "Get started"):
        go(label, 2.2)
    try:
        go("Allow", 2.5)
    except SystemExit:
        pass
    ensure_service()

    # settings screens
    go("Settings", 1.8)
    shot("08_settings_menu")
    go("Ride filters", 2.2)
    type_into("Minimum fare (₹)", 30)
    type_into("Maximum pickup distance (km)", 2)
    type_into("Minimum earnings per km (₹)", 9)
    shot("09_ride_filters")
    go("Save changes", 2.2)
    go("Chip style", 2.5)
    shot("10_chip_style")
    back()
    go("Accessibility", 2.2)
    shot("11_accessibility")
    back()
    go("Advanced", 2.0)
    shot("12_advanced")
    go("Accept speed", 2.2)
    type_into("Response delay (seconds)", 6)        # long enough to photograph the chips before the tap
    go("Save changes", 2.2)
    back(1.2)

    # Home, then the sample screen: chips, then the accepted ride
    go("Home", 2.0)
    go("Auto-accept", 2.2)                           # the switch
    go("Sample ride", 5.0)
    shot("03_chips")
    time.sleep(2.0)
    time.sleep(2.5)
    shot("04_trip_card")
    time.sleep(2.0)
    sh("input", "tap", "951", "2005")                # OK on the trip card
    time.sleep(2)
    back()
    go("Auto-accept", 2.0)                           # off again so nothing else is accepted
    shot("02_home")

    # history and the ride's details
    go("History", 2.2)
    shot("05_history")
    go("Ride details", 2.4, contains=True)
    shot("06_ride_details")
    back()
    go("Earnings", 2.2)
    shot("07_money")
    print("done: " + ", ".join(sorted(os.listdir(OUT))))


if __name__ == "__main__":
    main()
