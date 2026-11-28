# Vamsify backup service (optional)

A tiny Cloudflare Worker plus a D1 database that stores **one locked backup per backup code**. The app works fully without it.

- The phone locks the backup with the driver's passphrase before sending it. The service stores text it cannot read.
- There are no accounts, API keys or secrets. A phone proves it knows the passphrase with a token derived from (backup code + passphrase); the service keeps only a hash of that token.
- A second phone that has the backup code and the passphrase reaches the same backup.

## Free-plan limits (checked 28 Nov 2026 from third-party summaries, so confirm on Cloudflare's own pages before relying on them)

| | Free plan |
|---|---|
| Worker requests | about 100,000 per day (all users together) |
| D1 reads / writes | about 5 million / 100,000 rows per day |
| D1 storage | about 5 GB in total, 500 MB per database |

Going over a limit makes requests fail until the next day; the free plans do not bill. The app shows "busy or its free daily limit is used up" and keeps working.
Rough capacity if each user backs up once a day with a 40 KB backup: the 500 MB database fills at about 12,000 users. Requests are not the limit.

## Put it online (about 10 minutes, no card needed)

Needs Node 18 or newer.

```
cd backend
npx wrangler login
npx wrangler d1 create vamsify-sync          # prints a database_id: paste it into wrangler.toml
npx wrangler d1 execute vamsify-sync --remote --file=schema.sql
npx wrangler deploy                          # prints https://vamsify-sync.<you>.workers.dev
```

Then in the app: Settings, Advanced, "Save, restore, share", "Cloud backup", paste that address.

## Check it

```
npm test            # 30 checks against a real SQLite database
```

## Limits to know about

- **Forgotten passphrase = lost backup.** Nobody can recover it, including you.
- Anyone can create backup codes on a public Worker, which uses up the free daily quota. Creating a code costs the phone a short calculation (about a quarter of a million hashes), which slows down flooding but does not stop a determined attacker. If you see the quota running out, put the Worker behind Cloudflare's rate-limiting rules (check the free-plan allowance first).
- The backup holds settings, ride history, skipped rides, expenses and pickup places. It does **not** hold the PIN or the offer log used for forecasts (that rebuilds as the app is used).
- To delete everything for a code, use "Delete my cloud copy" in the app.
