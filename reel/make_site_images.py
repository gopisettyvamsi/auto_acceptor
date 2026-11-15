"""
Turns the captured screens (reel/shots/*.png) into small web images in public/shots/ and fills the slides and dots of the
slider in public/index.html (between the SLIDES and DOTS markers).
Run: python reel/make_site_images.py
"""
import html, io, os, re
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
PROJECT = os.path.dirname(HERE)
SRC = os.path.join(HERE, "shots")
DST = os.path.join(PROJECT, "public", "shots")
PAGE = os.path.join(PROJECT, "public", "index.html")

# (file, title, description, three short chips, alt text), in the order the slides appear
SCREENS = [
    ("01_welcome", "Start in your language",
     "A four-step setup: language, vehicle and fuel price, accessibility, then your driver apps.",
     ["7 languages", "4 quick steps", "Android 7 or later"], "Welcome screen with a choice of seven languages"),
    ("02_home", "Your day at a glance",
     "Today's earnings, what you keep, and your ongoing ride, with a clear warning if something needs fixing.",
     ["Earnings today", "Ongoing ride", "Setup check"], "Home screen with today's earnings and an ongoing ride"),
    ("03_chips", "A rating on every ride",
     "Each ride card gets its own chip: earnings per km, total distance, fuel cost and what you keep, with the reason a ride was or was not accepted.",
     ["₹ per km", "Fuel cost", "Reason shown"], "Earnings chips on every ride card, each with a reason"),
    ("04_trip_card", "Pickup, drop and what you keep",
     "After a ride is accepted, see the pickup and drop places, the distance and time, and your take-home.",
     ["Pickup and drop", "Drive time", "Navigate to drop"], "Trip details shown after a ride is accepted"),
    ("05_history", "Every ride, saved",
     "A weekly chart, your best day, and the rides that were skipped, with the reason for each.",
     ["7-day chart", "Skipped rides", "Export to CSV"], "Ride history with a weekly chart"),
    ("06_ride_details", "Full details for any ride",
     "Tap a ride to see its addresses, the fare split including the customer's extra, the fuel cost and what you kept.",
     ["Fare breakdown", "Addresses", "Mark completed"], "Ride details with addresses, fare breakdown and what you keep"),
    ("07_money", "Profit and loss",
     "Earnings minus fuel, expenses and fixed costs for today, the week or the month.",
     ["Today, week, month", "Expenses", "Net profit"], "Money screen with earnings, expenses and profit"),
    ("09_ride_filters", "Your rules, four fields",
     "Minimum fare, pickup and drop distance, and earnings per km. Everything else is optional.",
     ["Minimum fare", "Distance limits", "₹ per km"], "Ride filters with four fields"),
    ("08_settings_menu", "Simple settings",
     "A short list of ten entries. The optional ones live under Advanced, and help is built in.",
     ["10 entries", "Advanced is optional", "Help and guide"], "Settings menu with ten short entries"),
    ("10_chip_style", "Make the chip yours",
     "Choose its size, style, transparency and position, and see the result live before you save.",
     ["4 sizes", "4 styles", "Live preview"], "Chip style with a live preview, size and style choices"),
    ("11_accessibility", "Built for every driver",
     "Four text sizes, high contrast, colour-blind symbols, bigger buttons and a voice-first mode.",
     ["Text sizes", "Colour-blind symbols", "Voice-first"], "Accessibility settings"),
    ("12_advanced", "Advanced, only if you want it",
     "Fare and trip limits, profit and daily limits, costs and mileage, time profiles and backup.",
     ["Limits", "Time profiles", "Backup"], "Advanced settings list"),
]

os.makedirs(DST, exist_ok=True)
for f in os.listdir(DST):
    os.remove(os.path.join(DST, f))

n = len(SCREENS)
slides, dots = [], []
for i, (name, title, desc, chips, alt) in enumerate(SCREENS):
    im = Image.open(os.path.join(SRC, name + ".png")).convert("RGB")
    w = 540
    im = im.resize((w, round(im.height * w / im.width)), Image.LANCZOS)
    out = "%02d.webp" % (i + 1)
    im.save(os.path.join(DST, out), "WEBP", quality=82, method=6)
    h = round(250 * im.height / im.width)
    lis = "".join("<li>%s</li>" % html.escape(c) for c in chips)
    slides.append(
        '      <article class="slide" role="group" aria-roledescription="slide" aria-label="%d of %d">\n'
        '        <div class="copy"><span class="kick">%02d / %02d</span><h3>%s</h3><p>%s</p><ul class="chips">%s</ul></div>\n'
        '        <div class="phone"><img src="/shots/%s" alt="%s" width="250" height="%d"></div>\n'
        '      </article>' % (i + 1, n, i + 1, n, html.escape(title), html.escape(desc), lis, out, html.escape(alt, quote=True), h))
    dots.append('<button type="button" aria-label="Go to screen %d: %s"></button>' % (i + 1, html.escape(title, quote=True)))

s = io.open(PAGE, encoding="utf-8").read()
for tag, body in (("SLIDES", "\n".join(slides)), ("DOTS", "".join(dots))):
    s, c = re.subn(r"<!--%s-->.*?<!--/%s-->" % (tag, tag), lambda m: "<!--%s-->\n%s\n<!--/%s-->" % (tag, body, tag) if tag == "SLIDES" else "<!--%s-->%s<!--/%s-->" % (tag, body, tag), s, flags=re.S)
    assert c == 1, tag
io.open(PAGE, "w", encoding="utf-8", newline="\n").write(s)
total = sum(os.path.getsize(os.path.join(DST, f)) for f in os.listdir(DST))
print("%d slides, %d KB of images" % (n, total // 1024))
