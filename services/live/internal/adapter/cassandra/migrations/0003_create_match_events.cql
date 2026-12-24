-- SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
CREATE TABLE IF NOT EXISTS live.match_events (
    replay uuid,
    event_index int,
    changes_scoreboard boolean,
    event text,
    PRIMARY KEY ((replay), event_index)
) WITH CLUSTERING ORDER BY (event_index ASC)
