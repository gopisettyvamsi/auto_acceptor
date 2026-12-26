package com.edvenswa.autoaccept;

import android.content.SharedPreferences;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;

/**
 * Optional cloud backup. The phone locks its backup with the driver's passphrase (Vault) and sends only that locked text to the
 * backup service (backend/). Nothing is sent unless the driver taps a button on the backup screen, and nothing readable ever leaves
 * the phone. Call these from a background thread. They never throw: failures come back as a plain message.
 */
final class Sync {
    private Sync() { }

    static final class Out {
        boolean ok, conflict; String message, text; int version;
        static Out fail(String m) { Out o = new Out(); o.message = m; return o; }
        static Out good(String m) { Out o = new Out(); o.ok = true; o.message = m; return o; }
    }

    static final int MAX_BYTES = 262144;

    /** Locks `text` and saves it under the code. replace = true overwrites a newer backup made elsewhere. */
    static Out backup(SharedPreferences sp, String baseUrl, String code, String passphrase, String text, boolean replace) {
        String bad = check(baseUrl, code, passphrase);
        if (bad != null) return Out.fail(bad);
        try {
            String base = baseUrl.trim().replaceAll("/+$", "");
            Out reg = register(base, code, passphrase);
            if (!reg.ok) return reg;
            String body = Base64.encodeToString(Vault.seal(passphrase, text), Base64.NO_WRAP);
            if (body.length() > MAX_BYTES) return Out.fail("Your data is too large for the free backup service.");
            int have = replace ? -1 : (int) Engine.pref(sp, "sync_ver", 0);
            Map<String, String> h = headers(code, passphrase);
            Resp r = replace ? null : http("PUT", base + "/v1/backup", with(h, "If-Match", String.valueOf(have)), body);
            if (replace) {   // find out which version is there, then replace it
                Resp cur = http("GET", base + "/v1/backup", h, null);
                int v = cur.status == 200 ? parseInt(cur.header("x-version")) : 0;
                r = http("PUT", base + "/v1/backup", with(h, "If-Match", String.valueOf(v)), body);
            }
            if (r.status == 200) { Out o = Out.good("Backed up."); o.version = parseInt(extract(r.body, "version")); return o; }
            if (r.status == 409) { Out o = Out.fail("A newer backup exists, maybe from another phone."); o.conflict = true; return o; }
            return Out.fail(r.status == 401 ? "The backup code or passphrase does not match this backup." : serverProblem(r.status));
        } catch (java.io.IOException e) {
            return Out.fail("No internet right now. Your data is safe on this phone. Try again later.");
        } catch (Exception e) {
            return Out.fail("Something went wrong. Nothing was changed.");
        }
    }

    /** Fetches and unlocks the backup for this code. On success out.text is the backup text and out.version its version. */
    static Out restore(String baseUrl, String code, String passphrase) {
        String bad = check(baseUrl, code, passphrase);
        if (bad != null) return Out.fail(bad);
        try {
            String base = baseUrl.trim().replaceAll("/+$", "");
            Resp r = http("GET", base + "/v1/backup", headers(code, passphrase), null);
            if (r.status == 404) return Out.fail("No backup found for this code.");
            if (r.status == 401) return Out.fail("The backup code or passphrase does not match.");
            if (r.status != 200) return Out.fail(serverProblem(r.status));
            Out o = new Out();
            try { o.text = Vault.open(passphrase, Base64.decode(r.body, Base64.DEFAULT)); }
            catch (IllegalArgumentException e) { return Out.fail("The passphrase is wrong, or the backup is damaged."); }
            o.ok = true; o.version = parseInt(r.header("x-version")); o.message = "Restored.";
            return o;
        } catch (java.io.IOException e) {
            return Out.fail("No internet right now. Try again later.");
        } catch (Exception e) {
            return Out.fail("Something went wrong. Nothing was changed.");
        }
    }

    /** Removes the cloud copy and the code from the service. */
    static Out delete(String baseUrl, String code, String passphrase) {
        String bad = check(baseUrl, code, passphrase);
        if (bad != null) return Out.fail(bad);
        try {
            Resp r = http("DELETE", baseUrl.trim().replaceAll("/+$", "") + "/v1/device", headers(code, passphrase), null);
            if (r.status == 200) return Out.good("Cloud copy deleted.");
            return Out.fail(r.status == 401 ? "The backup code or passphrase does not match." : serverProblem(r.status));
        } catch (java.io.IOException e) {
            return Out.fail("No internet right now. Try again later.");
        } catch (Exception e) {
            return Out.fail("Something went wrong.");
        }
    }

    // ---------- helpers (package-visible for the tests) ----------
    /** Why the inputs cannot be used, or null. Only secure addresses are accepted: a backup never travels in the clear. */
    static String check(String baseUrl, String code, String passphrase) {
        if (baseUrl == null || !baseUrl.trim().toLowerCase(java.util.Locale.ROOT).startsWith("https://") || baseUrl.trim().length() < 12) return "Enter the backup service address. It must start with https://";
        if (code == null || !code.matches("[0-9a-f]{32}")) return "The backup code is not valid.";
        if (passphrase == null || passphrase.length() < 8) return "Use a passphrase of at least 8 characters.";
        return null;
    }

    static Map<String, String> headers(String code, String passphrase) {
        Map<String, String> h = new HashMap<>();
        h.put("X-Device", code);
        h.put("Authorization", "Bearer " + Vault.authToken(code, passphrase));
        return h;
    }

    private static Map<String, String> with(Map<String, String> h, String k, String v) { Map<String, String> m = new HashMap<>(h); m.put(k, v); return m; }

    private static Out register(String base, String code, String passphrase) throws Exception {
        String json = "{\"id\":\"" + code + "\",\"token\":\"" + Vault.authToken(code, passphrase) + "\",\"pow\":\"" + Vault.proofOfWork(code) + "\"}";
        Resp r = http("POST", base + "/v1/register", new HashMap<String, String>(), json);
        if (r.status == 200) return Out.good("ok");
        if (r.status == 409) return Out.fail("That backup code belongs to a different passphrase.");
        return Out.fail(serverProblem(r.status));
    }

    static String serverProblem(int status) {
        return status == 413 ? "Your data is too large for the free backup service."
            : status == 429 || status >= 500 ? "The backup service is busy or its free daily limit is used up. Try again later."
            : "The backup service did not accept the request.";
    }

    static int parseInt(String s) { try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; } }

    /** Reads "version":N from a small JSON reply without a parser. */
    static String extract(String json, String key) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"" + key + "\"\\s*:\\s*(\\d+)").matcher(json == null ? "" : json);
        return m.find() ? m.group(1) : "0";
    }

    static final class Resp {
        int status; String body = ""; Map<String, String> hdr = new HashMap<>();
        String header(String k) { String v = hdr.get(k.toLowerCase(java.util.Locale.ROOT)); return v == null ? "" : v; }
    }

    private static Resp http(String method, String url, Map<String, String> headers, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod(method);
            c.setConnectTimeout(15000); c.setReadTimeout(20000);
            c.setInstanceFollowRedirects(false);   // an address that redirects somewhere else is not followed
            for (Map.Entry<String, String> e : headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
            if (body != null) {
                byte[] b = body.getBytes("UTF-8");
                c.setDoOutput(true); c.setFixedLengthStreamingMode(b.length);
                c.setRequestProperty("Content-Type", "text/plain");
                try (OutputStream o = c.getOutputStream()) { o.write(b); }
            }
            Resp r = new Resp();
            r.status = c.getResponseCode();
            for (Map.Entry<String, java.util.List<String>> e : c.getHeaderFields().entrySet())
                if (e.getKey() != null && !e.getValue().isEmpty()) r.hdr.put(e.getKey().toLowerCase(java.util.Locale.ROOT), e.getValue().get(0));
            InputStream in = r.status >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in != null) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[8192]; int n;
                while ((n = in.read(buf)) > 0) { o.write(buf, 0, n); if (o.size() > 2 * MAX_BYTES) throw new java.io.IOException("reply too large"); }
                r.body = o.toString("UTF-8");
            }
            return r;
        } finally { c.disconnect(); }
    }
}
