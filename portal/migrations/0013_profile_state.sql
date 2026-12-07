-- Small per-profile documents every TV in the profile shares: viewers, each viewer's favourites,
-- hidden channels and groups, what they have seen, and reminders. Like profile_progress, a TV
-- pushes the keys it changed and pulls those changed since its last seq; the later updated_at wins.
-- A deleted key stays as a tombstone (deleted = 1) so the deletion reaches TVs that were off.
CREATE TABLE profile_state (
  profile_id TEXT NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
  key TEXT NOT NULL,               -- viewers | reminders | v/<viewerId>/favourites | v/<viewerId>/channels | v/<viewerId>/seen
  value TEXT NOT NULL DEFAULT 'null', -- JSON, at most 64 KB
  deleted INTEGER NOT NULL DEFAULT 0,
  updated_at INTEGER NOT NULL,     -- when the TV changed it (its clock, capped near ours)
  seq INTEGER NOT NULL,            -- per-profile change counter TVs pull from
  PRIMARY KEY (profile_id, key)
);
CREATE INDEX profile_state_seq ON profile_state (profile_id, seq);
