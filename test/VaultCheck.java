package com.edvenswa.autoaccept;

import java.util.Arrays;

/** Locking a backup, the access token the service checks, and the proof of work. */
public class VaultCheck {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }

    public static void main(String[] a) throws Exception {
        // lock / open
        String text = "{\"fare\":\"60\",\"hist\":\"" + new String(new char[5000]).replace('\0', 'x') + "\"}";
        byte[] b = Vault.seal("correct horse", text);
        ok(b[0] == 'V' && b[1] == '1', "format marker");
        ok(b.length < text.length(), "compressed: " + b.length + " < " + text.length());
        ok(Vault.open("correct horse", b).equals(text), "round trip");
        ok(!Arrays.equals(Vault.seal("correct horse", text), b), "fresh salt and iv every time");
        try { Vault.open("wrong", b); ok(false, "wrong passphrase must fail"); } catch (IllegalArgumentException e) { /* good */ }
        byte[] t = b.clone(); t[t.length - 1] ^= 1;
        try { Vault.open("correct horse", t); ok(false, "tampering must fail"); } catch (IllegalArgumentException e) { /* good */ }
        try { Vault.open("x", new byte[10]); ok(false, "junk must fail"); } catch (IllegalArgumentException e) { /* good */ }
        ok(Vault.open("ç€ ünïcode", Vault.seal("ç€ ünïcode", "₹ रुपये")).equals("₹ रुपये"), "unicode passphrase and text");
        ok(new String(b, "ISO-8859-1").indexOf("fare") < 0, "the text is not readable in the locked backup");

        // access token: the same for the same code and passphrase (so a second phone gets in), different otherwise, and not the backup key
        String code = Vault.newCode();
        ok(code.matches("[0-9a-f]{32}") && !code.equals(Vault.newCode()), "backup code");
        String t1 = Vault.authToken(code, "correct horse");
        ok(t1.matches("[0-9a-f]{64}") && t1.equals(Vault.authToken(code, "correct horse")), "same inputs, same token");
        ok(!t1.equals(Vault.authToken(code, "other")) && !t1.equals(Vault.authToken(Vault.newCode(), "correct horse")), "different inputs, different token");
        // known answer shared with the Worker test (Node: pbkdf2Sync(pass, "auth:" + code, 100000, 32, "sha1")), so both sides agree
        ok(Vault.authToken("00000000000000000000000000000000", "pass").equals("0973c7511abea27fda9167e156357ed2ab99b7beee4d91fa3311eda2b34924a4"), "matches the Node derivation");

        // request text and proof of work
        ok(Vault.sha256Hex("abc".getBytes()).equals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"), "sha256");
        ok(Vault.leadingZeroBits(new byte[]{0, 0x10, 5}) == 11 && Vault.leadingZeroBits(new byte[]{(byte) 0x80}) == 0, "leading zero bits");
        String pub = code;
        String pow = Vault.proofOfWork(pub);
        ok(Vault.leadingZeroBits(java.security.MessageDigest.getInstance("SHA-256").digest((pub + ":" + pow).getBytes())) >= Vault.POW_BITS, "proof of work is valid");

        System.out.println("Vault OK");
    }
}
