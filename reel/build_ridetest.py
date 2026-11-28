"""
TEST-ONLY build: lets the in-app "3 Orders" sample screen save accepted rides to the history, so the ride list and the
ride details screen can be tried on an emulator. The real app never does this. Never publish this build.
Run: python reel/build_ridetest.py    then restore the real app with: python reel/restore_app.py
"""
import io, os, shutil, subprocess, sys

PROJECT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DST = os.path.join(os.environ["LOCALAPPDATA"], "Temp", "ridetest_build")
ADB = os.path.expandvars(r"$LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe")

if os.path.exists(DST):
    shutil.rmtree(DST)
os.makedirs(os.path.join(DST, "public"))
shutil.copytree(os.path.join(PROJECT, "app"), os.path.join(DST, "app"))
for f in ("build.ps1", "debug.keystore"):
    shutil.copy(os.path.join(PROJECT, f), os.path.join(DST, f))

p = os.path.join(DST, "app", "src", "com", "edvenswa", "autoaccept", "AcceptService.java")
s = io.open(p, encoding="utf-8").read()
n = s.count("if (!pkg.equals(getPackageName())) { MainActivity.addRide(")
assert n == 2, n
s = s.replace("if (!pkg.equals(getPackageName())) { MainActivity.addRide(", "if (true) { MainActivity.addRide(")
s = s.replace("LOG_SAMPLE = false", "LOG_SAMPLE = true")   # the sample screen's offers feed the offer log in this build
io.open(p, "w", encoding="utf-8", newline="\n").write(s)

r = subprocess.run(["powershell", "-NoProfile", "-File", os.path.join(DST, "build.ps1")], cwd=DST, capture_output=True, text=True)
if "error:" in r.stdout + r.stderr or not os.path.exists(os.path.join(DST, "public", "auto-acceptor.apk")):
    print((r.stdout + r.stderr)[-1500:]); sys.exit("test build failed")
env = dict(os.environ, MSYS_NO_PATHCONV="1")
print(subprocess.run([ADB, "install", "-r", os.path.join(DST, "public", "auto-acceptor.apk")], capture_output=True, text=True, env=env).stdout.strip())
print("ride-test build installed (emulator only).")
