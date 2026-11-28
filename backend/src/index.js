// Vamsify backup service for Cloudflare Workers (free plan) + D1.
// It stores one encrypted blob per backup code. It cannot read it: the key comes from the driver's passphrase and never leaves the phone.
// There are no accounts and no API keys. A phone proves it knows the passphrase by sending a token derived from (code + passphrase);
// the server keeps only a hash of that token. A second phone that knows the code and passphrase derives the same token.

const MAX_BODY = 262144;      // 256 KB of base64 text per backup
const POW_BITS = 18;          // cost of creating a backup code: a little work for the phone, a lot for someone flooding the free quota

const enc = new TextEncoder();
const json = (o, status = 200, extra = {}) => new Response(JSON.stringify(o), { status, headers: { "content-type": "application/json", ...extra } });
const hex = (buf) => [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, "0")).join("");
const sha256 = (s) => crypto.subtle.digest("SHA-256", enc.encode(s));

async function leadingZeroBits(s) {
  let bits = 0;
  for (const b of new Uint8Array(await sha256(s))) { if (b === 0) { bits += 8; continue; } bits += Math.clz32(b) - 24; break; }
  return bits;
}

function sameText(a, b) {   // no early exit, so timing says nothing about how much matched
  if (a.length !== b.length) return false;
  let d = 0;
  for (let i = 0; i < a.length; i++) d |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return d === 0;
}

async function authenticate(req, env) {
  const id = req.headers.get("x-device") || "", auth = req.headers.get("authorization") || "";
  const m = /^Bearer ([0-9a-f]{64})$/.exec(auth);
  if (!/^[0-9a-f]{32}$/.test(id) || !m) return { error: json({ error: "unauthorized" }, 401) };
  const row = await env.DB.prepare("SELECT token_hash FROM devices WHERE id = ?").bind(id).first();
  const given = hex(await sha256(m[1]));
  // an unknown code takes the same path as a wrong token
  if (!row || !sameText(row.token_hash, given)) return { error: json({ error: "unauthorized" }, 401) };
  return { device: id };
}

async function route(req, env) {
  const url = new URL(req.url), path = url.pathname, method = req.method;
  if (path === "/v1/ping") return json({ ok: true });
  if (!path.startsWith("/v1/")) return json({ error: "not found" }, 404);

  const declared = Number(req.headers.get("content-length") || 0);
  if (declared > MAX_BODY) return json({ error: "too large" }, 413);
  const bodyText = method === "GET" || method === "DELETE" ? "" : await req.text();
  if (bodyText.length > MAX_BODY) return json({ error: "too large" }, 413);

  if (path === "/v1/register" && method === "POST") {
    let b; try { b = JSON.parse(bodyText); } catch (e) { return json({ error: "bad json" }, 400); }
    if (!b || !/^[0-9a-f]{32}$/.test(b.id || "") || !/^[0-9a-f]{64}$/.test(b.token || "") || typeof b.pow !== "string" || b.pow.length > 40)
      return json({ error: "bad request" }, 400);
    if ((await leadingZeroBits(b.id + ":" + b.pow)) < POW_BITS) return json({ error: "work not done" }, 400);
    const th = hex(await sha256(b.token));
    await env.DB.prepare("INSERT OR IGNORE INTO devices (id, token_hash, created) VALUES (?, ?, ?)").bind(b.id, th, Math.floor(Date.now() / 1000)).run();
    const row = await env.DB.prepare("SELECT token_hash FROM devices WHERE id = ?").bind(b.id).first();
    return row && sameText(row.token_hash, th) ? json({ device: b.id }) : json({ error: "code taken" }, 409);
  }

  if (path !== "/v1/backup" && path !== "/v1/device") return json({ error: "not found" }, 404);
  const a = await authenticate(req, env);
  if (a.error) return a.error;
  const id = a.device, now = Math.floor(Date.now() / 1000);

  if (path === "/v1/backup" && method === "GET") {
    const r = await env.DB.prepare("SELECT version, body FROM backups WHERE device = ?").bind(id).first();
    return r ? new Response(r.body, { headers: { "content-type": "text/plain", "x-version": String(r.version) } }) : json({ error: "no backup" }, 404);
  }

  if (path === "/v1/backup" && method === "PUT") {
    const m = req.headers.get("if-match") || "";
    if (!/^\d{1,9}$/.test(m)) return json({ error: "if-match needed" }, 428);
    if (!/^[A-Za-z0-9+/=]{16,}$/.test(bodyText)) return json({ error: "bad body" }, 400);
    const have = Number(m);
    const res = have === 0
      ? await env.DB.prepare("INSERT INTO backups (device, version, body, size, updated) VALUES (?, 1, ?, ?, ?) ON CONFLICT(device) DO NOTHING").bind(id, bodyText, bodyText.length, now).run()
      : await env.DB.prepare("UPDATE backups SET version = version + 1, body = ?, size = ?, updated = ? WHERE device = ? AND version = ?").bind(bodyText, bodyText.length, now, id, have).run();
    if (!res.meta.changes) {
      const cur = await env.DB.prepare("SELECT version FROM backups WHERE device = ?").bind(id).first();
      return json({ error: "conflict", version: cur ? cur.version : 0 }, 409);
    }
    return json({ version: have + 1 });
  }

  if (path === "/v1/device" && method === "DELETE") {
    await env.DB.prepare("DELETE FROM backups WHERE device = ?").bind(id).run();
    await env.DB.prepare("DELETE FROM devices WHERE id = ?").bind(id).run();
    return json({ deleted: true });
  }
  return json({ error: "method not allowed" }, 405);
}

export default {
  async fetch(req, env) {
    try { return await route(req, env); } catch (e) { return json({ error: "server" }, 500); }
  },
};
