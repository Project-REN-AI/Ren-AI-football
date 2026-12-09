-- SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
create table teams (
    id uuid primary key
);

create table team_names (
    team_id uuid not null references teams (id),
    name text not null check (btrim(name) <> ''),
    since timestamptz not null,
    until timestamptz,
    primary key (team_id, since),
    check (until is null or until > since)
);

create unique index team_names_current on team_names (team_id) where until is null;

create table season_teams (
    season_id uuid not null references seasons (id),
    team_id uuid not null references teams (id),
    primary key (season_id, team_id)
);

create index season_teams_by_team on season_teams (team_id);

delete from external_references where entity_type = 'match';

delete from matches;

alter table matches
    drop column home_team_data_provider,
    drop column home_team_external_id,
    drop column away_team_data_provider,
    drop column away_team_external_id,
    add column home_team_id uuid not null references teams (id),
    add column away_team_id uuid not null references teams (id);
