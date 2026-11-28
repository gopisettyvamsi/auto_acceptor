package com.edvenswa.autoaccept;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Everything the cloud backup needs that does not touch Android: locking a backup with a passphrase before it leaves the phone,
 * and the small pieces of the request format shared with the Worker (backend/src/index.js).
 * Plain Java, so it is tested on a normal JVM.
 *
 * Locked backup layout: 'V' '1' | salt (16) | iv (12) | AES-256-GCM(gzip(text)).
 * The passphrase is never stored or sent. Forget it and the backup cannot be opened by anyone.
 */
final class Vault {
    private Vault() { }

    static final int ITERATIONS = 100000;   // ponytail: PBKDF2WithHmacSHA1 because the SHA-256 variants need Android 8 and minSdk is 24
    static final int POW_BITS = 18;         // must match the Worker

    static byte[] seal(String passphrase, String text) {
        try {
            byte[] salt = new byte[16], iv = new byte[12];
            SecureRandom r = new SecureRandom();
            r.nextBytes(salt); r.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key(passphrase, salt), new GCMParameterSpec(128, iv));
            byte[] ct = c.doFinal(gzip(text.getBytes("UTF-8")));
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            o.write('V'); o.write('1'); o.write(salt); o.write(iv); o.write(ct);
            return o.toByteArray();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    /** The original text, or an IllegalArgumentException when the passphrase is wrong or the data was changed. */
    static String open(String passphrase, byte[] blob) {
        if (blob == null || blob.length < 2 + 16 + 12 + 16 || blob[0] != 'V' || blob[1] != '1') throw new IllegalArgumentException("not a backup");
        try {
            byte[] salt = java.util.Arrays.copyOfRange(blob, 2, 18), iv = java.util.Arrays.copyOfRange(blob, 18, 30);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(passphrase, salt), new GCMParameterSpec(128, iv));
            return new String(gunzip(c.doFinal(blob, 30, blob.length - 30)), "UTF-8");
        } catch (Exception e) { throw new IllegalArgumentException("wrong passphrase or damaged backup"); }
    }

    private static SecretKeySpec key(String passphrase, byte[] salt) throws Exception {
        byte[] k = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(new PBEKeySpec(passphrase.toCharArray(), salt, ITERATIONS, 256)).getEncoded();
        return new SecretKeySpec(k, "AES");
    }

    static byte[] gzip(byte[] b) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        try (GZIPOutputStream z = new GZIPOutputStream(o)) { z.write(b); }
        return o.toByteArray();
    }

    static byte[] gunzip(byte[] b) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        try (GZIPInputStream z = new GZIPInputStream(new ByteArrayInputStream(b))) {
            byte[] buf = new byte[8192]; int n; long total = 0;
            while ((n = z.read(buf)) > 0) { total += n; if (total > 20_000_000) throw new IllegalStateException("too big"); o.write(buf, 0, n); }
        }
        return o.toByteArray();
    }

    // ---------- talking to the backup service ----------
    /**
     * The access token for a backup code: 64 hex characters derived from the code and the passphrase. The service keeps only its hash,
     * so it cannot open the backup, and a second phone that knows the code and passphrase derives the same token.
     * (The backup itself is locked with a different, random salt, so the token does not reveal that key.)
     */
    static String authToken(String code, String passphrase) {
        try {
            byte[] k = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(new PBEKeySpec(passphrase.toCharArray(), ("auth:" + code).getBytes("UTF-8"), ITERATIONS, 256)).getEncoded();
            return Safety.hex(k);
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    /** A new random backup code: 32 hex characters. */
    static String newCode() {
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        return Safety.hex(b);
    }

    static String sha256Hex(byte[] b) {
        try { return Safety.hex(MessageDigest.getInstance("SHA-256").digest(b)); } catch (Exception e) { throw new IllegalStateException(e); }
    }

    static int leadingZeroBits(byte[] h) {
        int bits = 0;
        for (byte b : h) { if (b == 0) { bits += 8; continue; } bits += Integer.numberOfLeadingZeros(b & 0xff) - 24; break; }
        return bits;
    }

    /** The small piece of work the Worker asks for when a phone is first registered (about a quarter of a million hashes). */
    static String proofOfWork(String code) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (long n = 1; ; n++) {
                if (leadingZeroBits(md.digest((code + ":" + n).getBytes("UTF-8"))) >= POW_BITS) return String.valueOf(n);
            }
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
}
