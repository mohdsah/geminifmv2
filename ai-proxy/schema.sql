-- Skema D1 untuk request lagu pendengar -> AutoDJ.
-- Worker mencipta jadual ini sendiri (CREATE IF NOT EXISTS) pada permintaan pertama,
-- jadi fail ini hanya rujukan / untuk dijalankan manual di Console D1 jika mahu.

CREATE TABLE IF NOT EXISTS songs (
  id       TEXT PRIMARY KEY,
  title    TEXT NOT NULL,
  artist   TEXT NOT NULL DEFAULT '',
  category TEXT NOT NULL DEFAULT '',
  search   TEXT NOT NULL DEFAULT '',
  gen      INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS requests (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  song_id    TEXT NOT NULL,
  title      TEXT NOT NULL,
  artist     TEXT NOT NULL DEFAULT '',
  mode       TEXT NOT NULL DEFAULT 'next',   -- next | now
  device     TEXT NOT NULL,
  ip         TEXT NOT NULL DEFAULT '',
  created_at INTEGER NOT NULL,               -- ms epoch
  status     TEXT NOT NULL DEFAULT 'pending',-- pending | done | rejected | expired
  reason     TEXT NOT NULL DEFAULT ''
);
CREATE INDEX IF NOT EXISTS idx_requests_status ON requests(status, id);
CREATE INDEX IF NOT EXISTS idx_requests_device ON requests(device, created_at);
CREATE INDEX IF NOT EXISTS idx_requests_ip     ON requests(ip, created_at);

CREATE TABLE IF NOT EXISTS meta (
  k TEXT PRIMARY KEY,
  v TEXT NOT NULL DEFAULT ''
);
