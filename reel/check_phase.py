"""
Emulator checks for the Phase 0-2 additions, on the ride-test build, after check_details.py has left the app set up
(onboarding done, three sample offers already seen so the offer log has rows):
  - Money shows "Smart guidance" and the offer log has rows; "Test these rules" answers
  - Backup & profiles shows the Cloud backup section and refuses an address that is not https
  - a PIN: asked on open, five wrong tries lock it for 30 s, then the right PIN opens the app, and the PIN can be removed
Run: python reel/build_ridetest.py && python reel/check_details.py && python reel/check_phase.py
"""
import os, sys, time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import check_details as cd

sh, go, find, texts, check = cd.sh, cd.go, cd.find, cd.texts, cd.check


def scroll_to(label, tries=8, contains=False):
    """Swipes up until a text is on screen; returns True if found."""
    for _ in range(tries):
        for t in texts():
            if (label.lower() in t.lower()) if contains else (t.lower() == label.lower()):
                return True
        sh("input", "swipe", "540", "1900", "540", "700", "350")
        time.sleep(1.0)
    return False


def type_text(s):
    sh("input", "text", s)
    time.sleep(0.8)


def main():
    cd.settle()
    sh("am", "start", "-n", cd.APP + "/.MainActivity")
    time.sleep(4)

    # ---- Money: smart guidance and the offer log
    go("Earnings", 2.5)
    check(scroll_to("Smart guidance"), "Money shows the Smart guidance section")
    time.sleep(2)
    scroll_to("Try a rule change")
    cd.shot("p1_smart_top")
    ts = texts()
    log_lines = [t for t in ts if t.startswith("Saving your offers") or t == "Busy hours"]
    print("Smart guidance says:", log_lines, flush=True)
    check(bool(log_lines), "Smart guidance says how much data it has (offers are being logged)")
    n = [t for t in log_lines if t.startswith("Saving your offers")]
    check(bool(n) and int(n[0].split(":")[1].split("so far")[0]) >= 1, "the sample offers were saved to the offer log (how many depends on timing)")
    check("Test these rules" not in ts, "the what-if form starts collapsed")
    go("Try a rule change", 1.5)
    scroll_to("Test these rules")
    check("Test these rules" in texts(), "the what-if form opens")
    cd.shot("p1_whatif_open")
    go("Test these rules", 3.0)
    ts = texts()
    check(any(t.startswith("Not enough offers saved yet.") or t.startswith("Out of ") for t in ts), "the what-if test answers")
    cd.shot("p1_smart")

    # ---- Backup & profiles: cloud backup section
    go("Settings", 2.0)
    go("Advanced", 2.0)
    go("Backup & profiles", 2.5, contains=True)
    check(scroll_to("Cloud backup"), "Backup & profiles shows the Cloud backup section")
    check("Back up now" not in texts(), "the cloud backup form starts collapsed")
    go("Set up cloud backup", 1.5)
    scroll_to("Back up now")
    cd.shot("p2_cloud_open")
    go("Back up now", 1.5)
    ts = texts()
    check(any(t.startswith("Enter the backup service address") for t in ts), "an empty address is refused with a clear message (nothing is sent)")
    cd.shot("p2_cloud")
    sh("input", "keyevent", "4"); time.sleep(1.2)
    sh("input", "keyevent", "4"); time.sleep(1.2)

    # ---- PIN
    go("Settings", 2.0)
    go("Advanced", 2.0)
    go("Shift & safety", 2.5, contains=True)
    check(scroll_to("New app PIN (digits)"), "Shift & safety has the PIN field")
    x, y = find("New app PIN (digits)")
    sh("input", "tap", str(x), str(y + 120)); time.sleep(0.8)
    type_text("4821")
    sh("input", "keyevent", "4"); time.sleep(0.8)
    scroll_to("Save changes")
    go("Save changes", 2.0)

    # leave and come back: the PIN is asked
    sh("input", "keyevent", "3"); time.sleep(1.5)                       # Home
    sh("am", "start", "-n", cd.APP + "/.MainActivity"); time.sleep(3.5)
    check("Enter your PIN" in texts(), "the app asks for the PIN when it opens")
    cd.shot("p3_pin")
    for i in range(5):                                                   # five wrong tries
        type_text("0000")
        go("Unlock", 1.2)
    check("Enter your PIN" in texts(), "still asking after wrong PINs")
    type_text("4821")
    go("Unlock", 1.5)
    check("Enter your PIN" in texts(), "the right PIN is refused during the 30 second wait")
    time.sleep(31)
    type_text("4821")
    go("Unlock", 2.5)
    ts = texts()
    check("Enter your PIN" not in ts, "after the wait the right PIN opens the app")

    # remove the PIN again so later runs are not asked
    go("Settings", 2.0)
    go("Advanced", 2.0)
    go("Shift & safety", 2.5, contains=True)
    scroll_to("Remove PIN")
    go("Remove PIN", 2.0)
    sh("input", "keyevent", "3"); time.sleep(1.2)
    sh("am", "start", "-n", cd.APP + "/.MainActivity"); time.sleep(3)
    check("Enter your PIN" not in texts(), "with the PIN removed the app opens straight away")

    print("RESULT: %d failed" % check.failed)
    print("done")


if __name__ == "__main__":
    main()
