-- SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
create table players (
    id uuid primary key,
    name text not null check (btrim(name) <> ''),
    date_of_birth date,
    nationality text check (btrim(nationality) <> '')
);

create table squad_memberships (
    player_id uuid not null references players (id),
    team_id uuid not null references teams (id),
    season_id uuid not null references seasons (id),
    shirt_number integer check (shirt_number >= 0),
    position text check (btrim(position) <> ''),
    primary key (team_id, season_id, player_id)
);

create index squad_memberships_by_player on squad_memberships (player_id);
