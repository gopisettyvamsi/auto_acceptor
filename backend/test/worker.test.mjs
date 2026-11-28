// Runs the Worker against a real SQLite database (node:sqlite, the same SQL as D1) and a client that behaves like the phone.
// Run: node --no-warnings test/worker.test.mjs
import { DatabaseSync } from "node:sqlite";
import { readFileSync } from "node:fs";
import assert from "node:assert/strict";
import { createHash, randomBytes, pbkdf2Sync } from "node:crypto";
import worker from "../src/index.js";

const sqlite = new DatabaseSync(":memory:");
sqlite.exec(readFileSync(new URL("../schema.sql", import.meta.url), "utf8"));
const env = { DB: { prepare(sql) { let args = []; const st = sqlite.prepare(sql);
  const o = { bind(...a) { args = a; return o; }, async first() { return st.get(...args) ?? null; }, async run() { const r = st.run(...args); return { meta: { changes: Number(r.changes) } }; } }; return o; } } };

const call = (method, path, { headers = {}, body } = {}) => worker.fetch(new Request("https://x.test" + path, { method, headers, body }), env);
const sha = (s) => createHash("sha256").update(s).digest("hex");
const zeroBits = (h) => { let bits = 0; for (const c of h) { const n = parseInt(c, 16); if (n === 0) { bits += 4; continue; } bits += Math.clz32(n) - 28; break; } return bits; };
// the phone's side: same derivation as Vault.authToken in the app (PBKDF2-HMAC-SHA1, 100000 rounds, salt "auth:" + code)
const tokenFor = (code, pass) => pbkdf2Sync(pass, "auth:" + code, 100000, 32, "sha1").toString("hex");

async function newPhone(pass, code = randomBytes(16).toString("hex")) {
  let pow = 0; do { pow++; } while (zeroBits(sha(code + ":" + pow)) < 18);
  const token = tokenFor(code, pass);
  const reg = await call("POST", "/v1/register", { body: JSON.stringify({ id: code, token, pow: String(pow) }) });
  const h = { "x-device": code, authorization: "Bearer " + token };
  return { code, token, pow, reg, h, hIf: (v) => ({ ...h, "if-match": String(v) }) };
}

let n = 0; const ok = () => { n++; };
const blob = (s) => Buffer.from(s.padEnd(40, "x")).toString("base64");

assert.equal((await call("GET", "/v1/ping")).status, 200); ok();
assert.equal((await call("GET", "/nope")).status, 404); ok();

// registering needs the work done and well-formed values
const A = await newPhone("correct horse"); assert.equal(A.reg.status, 200); ok();
assert.equal((await call("POST", "/v1/register", { body: JSON.stringify({ id: A.code, token: A.token, pow: "0" }) })).status, 400); ok();   // no work
assert.equal((await call("POST", "/v1/register", { body: "{" })).status, 400); ok();
assert.equal((await call("POST", "/v1/register", { body: JSON.stringify({ id: "short", token: A.token, pow: "1" }) })).status, 400); ok();
assert.equal((await call("POST", "/v1/register", { body: JSON.stringify({ id: A.code, token: A.token, pow: String(A.pow) }) })).status, 200); ok();   // same phone again is fine
const thief = await call("POST", "/v1/register", { body: JSON.stringify({ id: A.code, token: tokenFor(A.code, "guess"), pow: String(A.pow) }) });
assert.equal(thief.status, 409); ok();   // someone else cannot take over an existing code
assert.equal(sqlite.prepare("SELECT COUNT(*) c FROM devices").get().c, 1); ok();

// no or wrong credentials
assert.equal((await call("GET", "/v1/backup")).status, 401); ok();
assert.equal((await call("GET", "/v1/backup", { headers: { ...A.h, authorization: "Bearer " + tokenFor(A.code, "wrong") } })).status, 401); ok();
assert.equal((await call("GET", "/v1/backup", { headers: { ...A.h, "x-device": "f".repeat(32) } })).status, 401); ok();
assert.equal((await call("GET", "/v1/backup", { headers: { ...A.h, authorization: "Bearer nothex" } })).status, 401); ok();

// first save, read back, then a normal update
assert.equal((await call("GET", "/v1/backup", { headers: A.h })).status, 404); ok();
const b1 = blob("first");
let r = await call("PUT", "/v1/backup", { headers: A.hIf(0), body: b1 });
assert.equal(r.status, 200); assert.equal((await r.json()).version, 1); ok();
r = await call("GET", "/v1/backup", { headers: A.h });
assert.equal(await r.text(), b1); assert.equal(r.headers.get("x-version"), "1"); ok();
const b2 = blob("second");
r = await call("PUT", "/v1/backup", { headers: A.hIf(1), body: b2 });
assert.equal((await r.json()).version, 2); ok();

// a stale save is refused (not overwritten) and says which version is current
r = await call("PUT", "/v1/backup", { headers: A.hIf(1), body: b1 });
assert.equal(r.status, 409); assert.equal((await r.json()).version, 2); ok();
assert.equal((await call("PUT", "/v1/backup", { headers: A.hIf(0), body: b1 })).status, 409); ok();   // "first save" when one exists
assert.equal(sqlite.prepare("SELECT body FROM backups").get().body, b2); ok();

// bad bodies
assert.equal((await call("PUT", "/v1/backup", { headers: A.hIf(2), body: "not base64!!" })).status, 400); ok();
assert.equal((await call("PUT", "/v1/backup", { headers: A.h, body: b1 })).status, 428); ok();
assert.equal((await call("PUT", "/v1/backup", { headers: A.hIf(2), body: "A".repeat(262145) })).status, 413); ok();

// the same code and passphrase on a second phone reaches the same backup; another passphrase does not
const second = { "x-device": A.code, authorization: "Bearer " + tokenFor(A.code, "correct horse") };
assert.equal(await (await call("GET", "/v1/backup", { headers: second })).text(), b2); ok();
const B = await newPhone("another passphrase");
assert.equal((await call("GET", "/v1/backup", { headers: B.h })).status, 404); ok();
assert.equal((await call("GET", "/v1/backup", { headers: { ...B.h, "x-device": A.code } })).status, 401); ok();

// the server holds only a hash of the token, never the token or the passphrase
const dev = sqlite.prepare("SELECT * FROM devices WHERE id = ?").get(A.code);
assert.equal(dev.token_hash, sha(A.token)); assert.notEqual(dev.token_hash, A.token); ok();

// deleting removes the backup and the code
assert.equal((await call("DELETE", "/v1/device", { headers: A.h })).status, 200); ok();
assert.equal(sqlite.prepare("SELECT COUNT(*) c FROM backups").get().c, 0); ok();
assert.equal((await call("GET", "/v1/backup", { headers: A.h })).status, 401); ok();

console.log(`Worker OK (${n} checks)`);
