"""
DEV-TIME EXPERIMENT, NOT PART OF THE APP. NOT RUN YET (needs your own free Gemini API key).

Asks a Gemini model for made-up ride-offer screen texts in the styles of driver apps, to feed to FareParser and CardLayout as extra
test cases. Only invented text is sent: never ride history, places, earnings or anything from a real phone, because the free Gemini tier
may use prompts to improve Google's products. The key is read from the environment and is never written to a file or into the app.

Run:  set GEMINI_API_KEY=...   and   set GEMINI_MODEL=<a model name from https://ai.google.dev/gemini-api/docs/models>
      python tools/gemini_fixtures.py 20
Output: test/fixtures/generated_offers.txt, one card per block, separated by a line with ---

The request shape follows Google's public REST documentation; check it against the current docs before the first run, and check the
free-tier limits in AI Studio (they change). The generated text still needs a human to read it before it becomes a test.
"""
import json, os, sys, urllib.request

key, model = os.environ.get("GEMINI_API_KEY"), os.environ.get("GEMINI_MODEL")
if not key or not model:
    sys.exit("Set GEMINI_API_KEY and GEMINI_MODEL first (see the top of this file).")
count = int(sys.argv[1]) if len(sys.argv) > 1 else 10
if not 1 <= count <= 50:
    sys.exit("Ask for 1 to 50 cards.")

prompt = (
    "Write %d different invented ride offer cards as they would appear as text on an Indian bike-taxi driver app screen. "
    "Each card has a fare in rupees (sometimes written like '80 + 5' when the customer adds a tip), a pickup distance, a drop distance, "
    "a pickup address, a drop address, optionally an estimated minutes value, and an Accept button label. Vary the layout and wording. "
    "Use only invented place names. Output the cards separated by a line containing only ---, with no other text." % count)

req = urllib.request.Request(
    "https://generativelanguage.googleapis.com/v1beta/models/%s:generateContent" % model,
    data=json.dumps({"contents": [{"parts": [{"text": prompt}]}]}).encode("utf-8"),
    headers={"Content-Type": "application/json", "x-goog-api-key": key})
try:
    with urllib.request.urlopen(req, timeout=60) as r:
        reply = json.load(r)
    text = reply["candidates"][0]["content"]["parts"][0]["text"]
except Exception as e:   # a quota error is expected sometimes on the free tier
    sys.exit("The request failed (%s). Nothing was written." % type(e).__name__)

out = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "test", "fixtures")
os.makedirs(out, exist_ok=True)
with open(os.path.join(out, "generated_offers.txt"), "w", encoding="utf-8") as f:
    f.write(text.strip() + "\n")
print("wrote %d characters to test/fixtures/generated_offers.txt: read it before using it." % len(text))
