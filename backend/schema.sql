-- Cloudflare D1. Apply with: npx wrangler d1 execute vamsify-sync --remote --file=schema.sql
-- The server only ever holds a hash of an access token and an encrypted blob it cannot read.
-- No rides, places or earnings in plain text, and no names, phone numbers or emails.
CREATE TABLE IF NOT EXISTS devices (
  id         TEXT PRIMARY KEY,   -- the backup code: 32 random hex characters made on the phone
  token_hash TEXT NOT NULL,      -- SHA-256 of the access token the phone derives from code + passphrase
  created    INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS backups (
  device  TEXT PRIMARY KEY REFERENCES devices(id) ON DELETE CASCADE,
  version INTEGER NOT NULL,      -- bumped on every save; a save must name the version it replaces
  body    TEXT NOT NULL,         -- base64 of the encrypted backup (AES-GCM, key from the driver's passphrase)
  size    INTEGER NOT NULL,
  updated INTEGER NOT NULL
);
