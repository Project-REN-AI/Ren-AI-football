-- SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
create table squad_membership_matches (
    team_id uuid not null,
    season_id uuid not null,
    player_id uuid not null,
    data_provider text not null,
    match_external_id text not null,
    primary key (team_id, season_id, player_id, data_provider, match_external_id),
    foreign key (team_id, season_id, player_id)
        references squad_memberships (team_id, season_id, player_id)
);

create index squad_membership_matches_by_match
    on squad_membership_matches (data_provider, match_external_id);

insert into squad_membership_matches
    (team_id, season_id, player_id, data_provider, match_external_id)
select distinct sm.team_id, sm.season_id, sm.player_id, l.data_provider, l.match_external_id
from (
    select distinct on (data_provider, match_external_id) id, data_provider, match_external_id, state
    from match_links
    order by data_provider, match_external_id, linked_at desc, id desc
) l
join match_link_entities linked_player
    on linked_player.match_link_id = l.id and linked_player.entity_type = 'PLAYER'
join match_link_entities linked_match
    on linked_match.match_link_id = l.id and linked_match.entity_type = 'MATCH'
join matches m on m.id = linked_match.entity_id
join squad_memberships sm
    on sm.player_id = linked_player.entity_id
    and sm.season_id = m.season_id
    and sm.team_id in (m.home_team_id, m.away_team_id)
where l.state in ('LINKED', 'CREATED');

delete from squad_memberships sm
where not exists (
    select 1 from squad_membership_matches b
    where b.team_id = sm.team_id and b.season_id = sm.season_id and b.player_id = sm.player_id
);
