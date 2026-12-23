-- SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
CREATE TABLE IF NOT EXISTS live.replays (
    id uuid PRIMARY KEY,
    match uuid,
    state text,
    total_events int,
    events_raw_record uuid,
    events_version bigint,
    freeze_frames_raw_record uuid,
    freeze_frames_version bigint,
    home_team text,
    away_team text,
    players map<text, uuid>,
    created_at timestamp,
    expires_at timestamp
)
