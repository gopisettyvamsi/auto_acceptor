"""
Turns the captured screens (reel/shots/*.png) into small web images in public/shots/ and fills the scrolling strip in
public/index.html between the MARQUEE markers. Each screen appears twice so the strip loops without a jump; the second
copy is hidden from screen readers.
Run: python reel/make_site_images.py
"""
import html, io, os, re
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
PROJECT = os.path.dirname(HERE)
SRC = os.path.join(HERE, "shots")
DST = os.path.join(PROJECT, "public", "shots")
PAGE = os.path.join(PROJECT, "public", "index.html")

# (file, caption, alt text), in the order they scroll
SCREENS = [
    ("01_welcome", "Pick your language", "Welcome screen with a choice of seven languages"),
    ("02_home", "Today at a glance", "Home screen with today's earnings and the ongoing ride"),
    ("03_chips", "A rating on every ride", "Earnings chips on every ride card, each with a reason"),
    ("04_trip_card", "Pickup, drop, what you keep", "Trip details shown after a ride is accepted"),
    ("05_history", "Every ride, saved", "Ride history with a weekly chart"),
    ("06_ride_details", "Full details for any ride", "Ride details with addresses, fare breakdown and what you keep"),
    ("07_money", "Profit and loss", "Money screen with earnings, expenses and profit"),
    ("09_ride_filters", "Your rules, four fields", "Ride filters with four fields"),
    ("08_settings_menu", "Simple settings", "Settings menu with ten short entries"),
    ("10_chip_style", "Make the chip yours", "Chip style with a live preview, size and style choices"),
    ("11_accessibility", "Built for every driver", "Accessibility settings"),
    ("12_advanced", "Advanced, only if you want it", "Advanced settings list"),
]

os.makedirs(DST, exist_ok=True)
for f in os.listdir(DST):
    os.remove(os.path.join(DST, f))

figs = []
for i, (name, caption, alt) in enumerate(SCREENS):
    im = Image.open(os.path.join(SRC, name + ".png")).convert("RGB")
    w = 440
    im = im.resize((w, round(im.height * w / im.width)), Image.LANCZOS)
    out = "%02d.webp" % (i + 1)
    im.save(os.path.join(DST, out), "WEBP", quality=82, method=6)
    figs.append((out, caption, alt, im.size))

def fig(out, caption, alt, size, dup):
    lazy = ' loading="lazy"' if dup or out > "04.webp" else ""
    a = ' class="shot dup" aria-hidden="true"' if dup else ' class="shot"'
    altattr = "" if dup else html.escape(alt, quote=True)
    return ('      <figure%s><img src="/shots/%s" alt="%s" width="220" height="%d"%s><figcaption>%s</figcaption></figure>'
            % (a, out, altattr, round(220 * size[1] / size[0]), lazy, html.escape(caption)))

block = "\n".join([fig(*f, dup=False) for f in figs] + [fig(*f, dup=True) for f in figs])
s = io.open(PAGE, encoding="utf-8").read()
s, n = re.subn(r"<!--MARQUEE-->.*?<!--/MARQUEE-->", lambda m: "<!--MARQUEE-->\n" + block + "\n<!--/MARQUEE-->", s, flags=re.S)
assert n == 1
io.open(PAGE, "w", encoding="utf-8", newline="\n").write(s)
total = sum(os.path.getsize(os.path.join(DST, f)) for f in os.listdir(DST))
print("%d screens, %d KB of images, strip filled" % (len(figs), total // 1024))
