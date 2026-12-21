-- SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
alter table squad_membership_matches
    add column match_date date,
    add column shirt_number integer check (shirt_number >= 0),
    add column position text check (btrim(position) <> ''),
    add column player_name text check (btrim(player_name) <> ''),
    add column player_date_of_birth date,
    add column player_nationality text check (btrim(player_nationality) <> '');

update squad_membership_matches b
set match_date = coalesce(
        (select (m.starts_at at time zone 'UTC')::date
         from external_references r
         join matches m on m.id = r.entity_id
         where r.entity_type = 'match'
             and r.data_provider = b.data_provider
             and r.external_id = b.match_external_id),
        '-infinity'::date),
    shirt_number = sm.shirt_number,
    position = sm.position,
    player_name = p.name,
    player_date_of_birth = p.date_of_birth,
    player_nationality = p.nationality
from squad_memberships sm
join players p on p.id = sm.player_id
where sm.team_id = b.team_id and sm.season_id = b.season_id and sm.player_id = b.player_id;

alter table squad_membership_matches alter column match_date set not null;

create index squad_membership_matches_by_player on squad_membership_matches (player_id);
