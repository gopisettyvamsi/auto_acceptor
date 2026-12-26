package com.edvenswa.autoaccept;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.spec.KeySpec;
import java.util.regex.Pattern;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * App PIN and backup-restore safety, with no Android classes so it can be tested on a plain JVM.
 *
 * PIN: stored as "v2$salt$hash" (PBKDF2, random salt). Older builds stored an unsalted SHA-256 or, before that, the PIN itself;
 * those are still accepted once and replaced by the new format. A short PIN can never be strong, so the real protection is that
 * it is no longer exported in backups (see restoreKey) and that the app does not allow Android backups.
 */
final class Safety {
    private Safety() { }

    static final int ITERATIONS = 10000;   // ponytail: PBKDF2WithHmacSHA1 because SHA-256 variants need Android 8 and minSdk is 24
    static final int MAX_TRIES = 5;
    static final long LOCK_MS = 30_000;

    // ---------- PIN ----------
    static String make(String pin) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        return "v2$" + hex(salt) + "$" + hex(pbkdf2(pin, salt));
    }

    static boolean check(String pin, String stored) {
        if (stored == null || stored.isEmpty()) return true;
        if (stored.startsWith("v2$")) {
            String[] p = stored.split("\\$");
            if (p.length != 3) return false;
            return constantTime(hex(pbkdf2(pin, unhex(p[1]))), p[2]);
        }
        if (stored.matches("[0-9a-f]{64}")) return constantTime(sha256(pin), stored);   // legacy: unsalted SHA-256
        return constantTime(pin, stored);                                                // legacy: the PIN itself
    }

    static boolean needsUpgrade(String stored) { return stored != null && !stored.isEmpty() && !stored.startsWith("v2$"); }

    /** Counts wrong tries; after MAX_TRIES the PIN is refused for LOCK_MS. */
    static final class Lock {
        int fails; long until;
        boolean locked(long now) { return now < until; }
        long secondsLeft(long now) { return Math.max(0, (until - now + 999) / 1000); }
        void failed(long now) { if (++fails >= MAX_TRIES) { fails = 0; until = now + LOCK_MS; } }
        void ok() { fails = 0; until = 0; }
    }

    // ---------- restore ----------
    private static final Pattern KEY = Pattern.compile("[a-z0-9_]{1,48}");
    /** Settings that must never come from pasted text. */
    static boolean secretKey(String k) { return k.equals("pin") || k.equals("dump"); }
    static final int MAX_VALUE = 400_000;   // characters; the ride history is the largest value

    /** Whether a backup entry may be restored: a plain setting name, not a secret, with a value of a plain type and sane size. */
    static boolean restoreKey(String k, Object v) {
        if (k == null || !KEY.matcher(k).matches() || secretKey(k)) return false;
        if (v instanceof Boolean || v instanceof Integer || v instanceof Long || v instanceof Double) return true;
        return v instanceof String && ((String) v).length() <= MAX_VALUE;
    }

    /**
     * The type a restored value gets: the app reads some settings as numbers or switches and the rest as text, and a mismatch
     * crashed it once. Settings in those lists keep their type, everything else becomes text. Null means "skip, it does not fit".
     */
    static Object coerce(String k, Object v) {
        if (PrefsGuard.BOOLEANS.contains(k)) return v instanceof Boolean ? v : v instanceof String && (v.equals("true") || v.equals("false")) ? (Object) Boolean.valueOf((String) v) : null;
        if (PrefsGuard.INTS.contains(k)) {
            if (v instanceof Integer) return v;
            try { return v instanceof Number ? (Object) ((Number) v).intValue() : (Object) Integer.valueOf(String.valueOf(v).trim()); } catch (Exception e) { return null; }
        }
        if (v instanceof Boolean) return v;   // a switch this version does not list: keep it as the switch it was
        if (v instanceof Double && (Double) v == Math.rint((Double) v) && Math.abs((Double) v) < 1e15) return String.valueOf((long) (double) (Double) v);
        return String.valueOf(v);
    }

    // ---------- helpers ----------
    static String sha256(String v) {
        try { return hex(MessageDigest.getInstance("SHA-256").digest(v.getBytes("UTF-8"))); } catch (Exception e) { throw new IllegalStateException(e); }
    }

    private static byte[] pbkdf2(String pin, byte[] salt) {
        try {
            KeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).getEncoded();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    private static boolean constantTime(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(), b.getBytes());
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    static byte[] unhex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }
}
