CREATE TABLE IF NOT EXISTS dm_user_notifications (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id TEXT NOT NULL REFERENCES dm_users(id) ON DELETE CASCADE,
  batch_id TEXT,
  title TEXT NOT NULL,
  message TEXT NOT NULL,
  action_required INTEGER NOT NULL DEFAULT 0 CHECK(action_required IN (0,1)),
  created_at TEXT NOT NULL,
  read_at TEXT
);
CREATE INDEX IF NOT EXISTS idx_user_notifications
  ON dm_user_notifications(user_id,created_at DESC);
