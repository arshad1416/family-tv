-- Family TV+ (RD+): an admin switch per profile. The TVs carry the RD+ code in every build and keep it dormant
-- until their profile's switch is on (config and heartbeat report it as `plus`). Real-Debrid keys stay in
-- profile_rd_api_keys; this only says whether a profile's TVs may use RD+ at all.
ALTER TABLE profiles ADD COLUMN plus INTEGER NOT NULL DEFAULT 0;
