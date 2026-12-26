package com.edvenswa.autoaccept;

import android.app.Activity;
import android.content.SharedPreferences;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.Locale;

/**
 * Pick the areas to avoid on a Leaflet map (bundled in assets, tiles from OpenStreetMap over https).
 * The page can only call the four methods of {@link Bridge}; it cannot read anything else from the app.
 */
public class AvoidMapActivity extends Activity {
    WebView web;
    SharedPreferences sp;
    String mode = "avoid"; // "avoid" draws circles; "goto_areas" / "stay_areas" add a place name to that text setting

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE);
        String m = getIntent().getStringExtra("mode");
        if ("goto_areas".equals(m) || "stay_areas".equals(m)) mode = m;
        web = new WebView(this);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setAllowFileAccessFromFileURLs(false);
        ws.setAllowUniversalAccessFromFileURLs(false);
        ws.setAllowContentAccess(false);
        ws.setGeolocationEnabled(false);
        ws.setUserAgentString("Vamsify/1.0 (Android; area picker)"); // OpenStreetMap asks apps to identify themselves
        ws.setCacheMode(WebSettings.LOAD_CACHE_ELSE_NETWORK); // tiles seen before show again offline and cost no data
        web.setWebViewClient(new android.webkit.WebViewClient() { // the page is ours: never let it, or a link in it, open anything else with the bridge attached
            @Override public boolean shouldOverrideUrlLoading(WebView v, android.webkit.WebResourceRequest r) { return !r.getUrl().toString().startsWith("file:///android_asset/"); }
        });
        web.setWebChromeClient(new android.webkit.WebChromeClient() { @Override public boolean onConsoleMessage(android.webkit.ConsoleMessage m) { android.util.Log.e("AvoidMap", m.message() + " @" + m.lineNumber()); return true; } });
        web.addJavascriptInterface(new Bridge(), "App");
        setContentView(web);
        web.loadUrl("file:///android_asset/map.html");
    }

    @Override protected void onPause() { if (web != null) web.onPause(); super.onPause(); }
    @Override protected void onResume() { super.onResume(); if (web != null) web.onResume(); }

    /** Back first closes the open panel (a pending area, or a zone's Remove panel); only then leaves the screen. */
    @Override public void onBackPressed() {
        if (web == null) { super.onBackPressed(); return; }
        web.evaluateJavascript("(window.backStep ? backStep() : false)", v -> { if (!"true".equals(v)) finish(); });
    }

    @Override protected void onDestroy() {
        if (web != null) { if (web.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) web.getParent()).removeView(web); web.destroy(); web = null; }
        super.onDestroy();
    }

    /** Bridge threads edit the same setting; one at a time so no edit is lost. */
    static final Object LOCK = new Object();

    class Bridge {
        @JavascriptInterface public String init() {
            try {
                JSONObject o = new JSONObject();
                List<Avoid.Zone> zs = Avoid.parse(sp.getString("avoid", ""));
                JSONArray arr = new JSONArray();
                for (Avoid.Zone z : zs) arr.put(new JSONObject().put("lat", z.lat).put("lon", z.lon).put("r", Math.round(z.radius)).put("name", z.name));
                Location here = AcceptService.lastLocation(AvoidMapActivity.this);
                double lat = 20.5937, lon = 78.9629; int zoom = 5; // all of India until we know better
                if (here != null) { lat = here.getLatitude(); lon = here.getLongitude(); zoom = 13; }
                else if (!zs.isEmpty()) { lat = zs.get(0).lat; lon = zs.get(0).lon; zoom = 13; }
                o.put("lat", lat).put("lon", lon).put("zoom", zoom).put("zones", mode.equals("avoid") ? arr : new JSONArray());
                o.put("max", Avoid.MAX).put("count", zs.size()).put("mode", mode).put("names", mode.equals("avoid") ? "" : sp.getString(mode, ""));
                o.put("t", new JSONObject()
                    .put("title", I18n.t(sp, mode.equals("avoid") ? "Areas to avoid" : "Pick on the map")).put("done", I18n.t(sp, "Done"))
                    .put("hint", I18n.t(sp, mode.equals("avoid") ? "Tap the map to choose an area. Rides picked up in it, or dropping in it, are not auto-accepted." : "Tap the map to add the place name to your list."))
                    .put("note", I18n.t(sp, "Needs internet to show the map. Your areas stay on this phone."))
                    .put("offline", I18n.t(sp, "The map cannot load (no internet?). You can still tap to place an area; it is saved on this phone."))
                    .put("full", I18n.t(sp, "Limit reached: the oldest area was replaced"))
                    .put("radius", I18n.t(sp, "Radius")).put("name", I18n.t(sp, "Area name (optional)"))
                    .put("add", I18n.t(sp, "Add area")).put("cancel", I18n.t(sp, "Cancel")).put("remove", I18n.t(sp, "Remove")));
                return o.toString();
            } catch (Exception e) { android.util.Log.e("AvoidMap", "init failed", e); return "{}"; }
        }

        @JavascriptInterface public void add(double lat, double lon, double radius, String name) {
            if (Double.isNaN(lat) || Double.isNaN(lon) || Math.abs(lat) > 90 || Math.abs(lon) > 180) return;
            if (Double.isNaN(radius) || radius < 50) radius = 500;
            radius = Math.min(radius, 50_000);
            final String n = name == null ? "" : name.trim();
            save(lat, lon, radius, n.isEmpty() ? "Area" : n);   // saved at once; a blank name is filled in below without freezing the page
            if (n.isEmpty()) {
                final double fl = lat, fo = lon, fr = radius;
                new Thread(() -> { // the Geocoder can take many seconds, so it must not run while the page waits for this call
                    String pn = placeName(fl, fo);
                    if (!pn.isEmpty()) synchronized (LOCK) { rename(fl, fo, fr, pn); }
                }).start();
            }
        }

        void save(double lat, double lon, double radius, String n) {
            synchronized (LOCK) {
                if (!mode.equals("avoid")) { // a plain place name, matched against addresses like the typed ones
                    if (n.equals("Area")) return;
                    String old = sp.getString(mode, "").trim(), one = n.replace(",", " ").trim();
                    for (String x : old.split(",")) if (x.trim().equalsIgnoreCase(one)) return; // already in the list
                    sp.edit().putString(mode, old.isEmpty() ? one : old + ", " + one).apply();
                    return;
                }
                String s = sp.getString("avoid", "");
                List<Avoid.Zone> zs = Avoid.parse(s);
                for (int i = 0; i < zs.size(); i++) if (Avoid.meters(zs.get(i).lat, zs.get(i).lon, lat, lon) < 25) { s = Avoid.remove(s, i); break; } // same spot again: replace
                sp.edit().putString("avoid", Avoid.add(s, lat, lon, radius, n)).apply();
            }
        }

        /** A zone saved without a name gets the place name once the Geocoder answers (caller holds LOCK). */
        void rename(double lat, double lon, double radius, String name) {
            if (mode.equals("avoid")) {
                String pre = String.format(Locale.ROOT, "%.6f,%.6f,%d,", lat, lon, Math.round(radius));
                String[] ls = sp.getString("avoid", "").split("\n");
                boolean hit = false;
                for (int i = 0; i < ls.length; i++) if (ls[i].equals(pre + "Area")) { ls[i] = pre + name.replace(',', ' ').replace('\n', ' ').trim(); hit = true; break; }
                if (hit) sp.edit().putString("avoid", android.text.TextUtils.join("\n", ls)).apply();
            } else save(lat, lon, radius, name);
        }

        @JavascriptInterface public void remove(int index) {
            synchronized (LOCK) { sp.edit().putString("avoid", Avoid.remove(sp.getString("avoid", ""), index)).apply(); }
        }

        @JavascriptInterface public void close() { runOnUiThread(AvoidMapActivity.this::finish); }
    }

    /** The neighbourhood name for a point, from the phone's own Geocoder; blank if there is no network or result. */
    String placeName(double lat, double lon) {
        try {
            if (!Geocoder.isPresent()) return "";
            List<Address> r = new Geocoder(this, Locale.getDefault()).getFromLocation(lat, lon, 1);
            if (r == null || r.isEmpty()) return "";
            Address a = r.get(0);
            String n = a.getSubLocality() != null ? a.getSubLocality() : a.getLocality() != null ? a.getLocality() : a.getFeatureName();
            return n == null ? "" : n;
        } catch (Exception e) { return ""; }
    }
}
