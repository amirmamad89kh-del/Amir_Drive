CREATE TABLE IF NOT EXISTS devices (
  device_id TEXT PRIMARY KEY,
  trial_started_at INTEGER NOT NULL,
  license_expires_at INTEGER,
  revoked INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS activation_codes (
  code_hash TEXT PRIMARY KEY,
  duration_days INTEGER NOT NULL,
  created_at INTEGER NOT NULL,
  valid_until INTEGER,
  redeemed_device TEXT,
  redeemed_at INTEGER,
  revoked INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_activation_created ON activation_codes(created_at);
