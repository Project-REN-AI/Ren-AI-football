-- SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
create table seasons (
    id uuid primary key,
    competition_id uuid not null references competitions (id),
    start_date date not null,
    end_date date not null,
    check (end_date >= start_date)
);

create index seasons_by_competition on seasons (competition_id, start_date desc, id);

create table matches (
    id uuid primary key,
    season_id uuid not null references seasons (id),
    home_team_data_provider text not null,
    home_team_external_id text not null,
    away_team_data_provider text not null,
    away_team_external_id text not null,
    starts_at timestamptz not null,
    status text not null
        check (status in ('SCHEDULED', 'IN_PLAY', 'FINISHED', 'POSTPONED', 'CANCELLED')),
    regular_time_home integer check (regular_time_home >= 0),
    regular_time_away integer check (regular_time_away >= 0),
    extra_time_home integer check (extra_time_home >= 0),
    extra_time_away integer check (extra_time_away >= 0),
    penalties_home integer check (penalties_home >= 0),
    penalties_away integer check (penalties_away >= 0),
    check ((regular_time_home is null) = (regular_time_away is null)),
    check ((extra_time_home is null) = (extra_time_away is null)),
    check ((penalties_home is null) = (penalties_away is null)),
    check (regular_time_home is not null or (extra_time_home is null and penalties_home is null)),
    check (status = 'FINISHED' or regular_time_home is null)
);

create index matches_by_season on matches (season_id, starts_at, id);

alter table catalog_sync_competitions add column competition_id uuid;

alter table catalog_sync_competitions
    add check (competition_id is null or status = 'SYNCED');

create index catalog_sync_competitions_by_competition
    on catalog_sync_competitions (competition_id) where status = 'SYNCED';
