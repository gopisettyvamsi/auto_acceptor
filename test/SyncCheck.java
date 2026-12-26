package com.edvenswa.autoaccept;

/** The input rules and small helpers of the cloud backup client. (The network calls themselves need a device or a real service.) */
public class SyncCheck {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }

    public static void main(String[] a) {
        String code = "0123456789abcdef0123456789abcdef";
        ok(Sync.check("https://vamsify-sync.example.workers.dev", code, "longenough") == null, "good inputs");
        ok(Sync.check("http://vamsify-sync.example.workers.dev", code, "longenough") != null, "plain http is refused: a backup never travels in the clear");
        ok(Sync.check("HTTP://x.example.com", code, "longenough") != null, "plain http in capitals is refused too");
        ok(Sync.check("", code, "longenough") != null && Sync.check(null, code, "longenough") != null, "missing address");
        ok(Sync.check("https://x", code, "longenough") != null, "too short to be an address");
        ok(Sync.check("https://vamsify-sync.example.workers.dev", "ABC", "longenough") != null, "bad code");
        ok(Sync.check("https://vamsify-sync.example.workers.dev", code.toUpperCase(), "longenough") != null, "codes are lower-case hex");
        ok(Sync.check("https://vamsify-sync.example.workers.dev", code, "short") != null, "short passphrase");

        ok(Sync.extract("{\"version\":7}", "version").equals("7") && Sync.extract("{\"version\": 12 }", "version").equals("12"), "version from the reply");
        ok(Sync.extract("{}", "version").equals("0") && Sync.extract(null, "version").equals("0"), "no version");
        ok(Sync.parseInt("3") == 3 && Sync.parseInt(" 4 ") == 4 && Sync.parseInt("x") == 0 && Sync.parseInt(null) == 0, "parseInt never throws");

        ok(Sync.serverProblem(413).contains("too large") && Sync.serverProblem(500).contains("busy") && Sync.serverProblem(429).contains("busy"), "plain-language server problems");
        ok(Sync.serverProblem(400).contains("did not accept"), "other problems");
        ok(Sync.headers(code, "longenough").get("Authorization").startsWith("Bearer ") && Sync.headers(code, "longenough").get("X-Device").equals(code), "headers");
        System.out.println("Sync OK");
    }
}
