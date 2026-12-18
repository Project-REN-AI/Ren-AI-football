-- SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
delete from match_links;

alter table match_links
    add column competition_external_id text not null,
    add column season_external_id text not null,
    add column lineups_raw_record_id uuid not null,
    add column lineups_version numeric not null check (lineups_version >= 1);
