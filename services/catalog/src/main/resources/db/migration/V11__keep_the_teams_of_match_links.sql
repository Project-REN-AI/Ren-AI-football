-- SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
alter table match_links
    add column home_team_id uuid,
    add column home_team_external_id text check (btrim(home_team_external_id) <> ''),
    add column away_team_id uuid,
    add column away_team_external_id text check (btrim(away_team_external_id) <> '');

update match_links l
set home_team_id = m.home_team_id,
    home_team_external_id = home.external_id,
    away_team_id = m.away_team_id,
    away_team_external_id = away.external_id
from match_link_entities linked_match
join matches m on m.id = linked_match.entity_id
join external_references home on home.entity_type = 'team' and home.entity_id = m.home_team_id
join external_references away
    on away.entity_type = 'team'
    and away.entity_id = m.away_team_id
    and away.data_provider = home.data_provider
where linked_match.match_link_id = l.id
    and linked_match.entity_type = 'MATCH'
    and home.data_provider = l.data_provider
    and l.state in ('LINKED', 'CREATED');

create index match_link_entities_of_matches
    on match_link_entities (entity_id) where entity_type = 'MATCH';

create temporary table links_without_teams on commit drop as
select l.id, l.data_provider, l.match_external_id,
    not exists (
        select 1 from match_links later
        where later.data_provider = l.data_provider
            and later.match_external_id = l.match_external_id
            and (later.linked_at, later.id) > (l.linked_at, l.id)
    ) as in_force
from match_links l
where l.state in ('LINKED', 'CREATED') and l.home_team_id is null;

create temporary table memberships_taken_out on commit drop as
select b.team_id, b.season_id, b.player_id
from squad_membership_matches b
join links_without_teams l
    on l.in_force
    and l.data_provider = b.data_provider
    and l.match_external_id = b.match_external_id;

delete from squad_membership_matches b
using links_without_teams l
where l.in_force
    and l.data_provider = b.data_provider
    and l.match_external_id = b.match_external_id;

delete from squad_memberships sm
where (sm.team_id, sm.season_id, sm.player_id) in (select * from memberships_taken_out)
    and not exists (
        select 1 from squad_membership_matches b
        where b.team_id = sm.team_id and b.season_id = sm.season_id and b.player_id = sm.player_id
    );

update squad_memberships sm
set shirt_number = coalesce(
        (select b.shirt_number from squad_membership_matches b
         where b.team_id = sm.team_id
            and b.season_id = sm.season_id
            and b.player_id = sm.player_id
            and b.shirt_number is not null
         order by b.match_date desc, length(b.match_external_id) desc,
            b.match_external_id collate "C" desc
         limit 1),
        sm.shirt_number),
    position = coalesce(
        (select b.position from squad_membership_matches b
         where b.team_id = sm.team_id
            and b.season_id = sm.season_id
            and b.player_id = sm.player_id
            and b.position is not null
         order by b.match_date desc, length(b.match_external_id) desc,
            b.match_external_id collate "C" desc
         limit 1),
        sm.position)
where (sm.team_id, sm.season_id, sm.player_id) in (select * from memberships_taken_out);

update players p
set name = coalesce(
        (select b.player_name from squad_membership_matches b
         where b.player_id = p.id
            and b.player_name is not null
         order by b.match_date desc, length(b.match_external_id) desc,
            b.match_external_id collate "C" desc
         limit 1),
        p.name),
    date_of_birth = coalesce(
        (select b.player_date_of_birth from squad_membership_matches b
         where b.player_id = p.id
            and b.player_date_of_birth is not null
         order by b.match_date desc, length(b.match_external_id) desc,
            b.match_external_id collate "C" desc
         limit 1),
        p.date_of_birth),
    nationality = coalesce(
        (select b.player_nationality from squad_membership_matches b
         where b.player_id = p.id
            and b.player_nationality is not null
         order by b.match_date desc, length(b.match_external_id) desc,
            b.match_external_id collate "C" desc
         limit 1),
        p.nationality)
where p.id in (select player_id from memberships_taken_out);

delete from match_link_entities e using links_without_teams l where e.match_link_id = l.id;

update match_links l
set state = 'FAILED',
    reason = 'teams-not-kept: the match was linked before the catalog kept the id its data provider'
        || ' gives each team; link the match again'
from links_without_teams w
where w.id = l.id;

alter table match_links
    add constraint match_links_teams_check check (
        case when state in ('LINKED', 'CREATED')
            then num_nulls(
                home_team_id, home_team_external_id, away_team_id, away_team_external_id) = 0
            else num_nonnulls(
                home_team_id, home_team_external_id, away_team_id, away_team_external_id) = 0
        end);
