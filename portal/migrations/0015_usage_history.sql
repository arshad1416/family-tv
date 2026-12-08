-- Long-term usage history and per-TV crash history. usage_events is raw and only kept 30 days; usage_daily
-- rolls it up per Toronto day (no timestamps, no free text) so the admin "Usage & errors" tab can show months.
-- Rows older than 400 days are deleted as new ones arrive.
CREATE TABLE usage_daily (
  day TEXT NOT NULL,               -- YYYY-MM-DD, America/Toronto
  device_id TEXT NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
  profile_id TEXT NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
  app TEXT NOT NULL,
  screen TEXT NOT NULL,
  action TEXT NOT NULL,
  value TEXT NOT NULL DEFAULT '',  -- '' for none
  n INTEGER NOT NULL,
  PRIMARY KEY (day, device_id, profile_id, app, screen, action, value)
);
CREATE INDEX usage_daily_day ON usage_daily (day);

-- Everything already in usage_events was recorded in EST (UTC-5), so that's the day it belongs to.
INSERT INTO usage_daily (day, device_id, profile_id, app, screen, action, value, n)
  SELECT date(at / 1000, 'unixepoch', '-5 hours'), device_id, profile_id, app, screen, action, COALESCE(value, ''), COUNT(*)
    FROM usage_events
   GROUP BY 1, device_id, profile_id, app, screen, action, COALESCE(value, '');

-- Each crash a TV reports in its heartbeat (status.lastCrash), kept 50 per TV; the device row only holds the latest.
CREATE TABLE crashes (
  id INTEGER PRIMARY KEY,
  device_id TEXT NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
  at INTEGER NOT NULL,             -- ms, when the TV says it crashed
  app_version TEXT,
  trace TEXT NOT NULL,
  seen_at INTEGER NOT NULL,        -- ms, when we stored it
  UNIQUE (device_id, at)           -- every heartbeat repeats the last crash; this makes that a no-op
);

INSERT OR IGNORE INTO crashes (device_id, at, app_version, trace, seen_at)
  SELECT id, json_extract(status_json, '$.lastCrash.at'), app_version, json_extract(status_json, '$.lastCrash.trace'), COALESCE(last_seen, 0)
    FROM devices
   WHERE json_valid(status_json)
     AND json_type(status_json, '$.lastCrash.at') IN ('integer', 'real')
     AND json_type(status_json, '$.lastCrash.trace') = 'text';
