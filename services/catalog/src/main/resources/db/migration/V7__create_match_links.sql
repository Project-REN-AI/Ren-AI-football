-- SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
create table match_links (
    id uuid primary key,
    batch_id uuid not null,
    data_provider text not null,
    match_external_id text not null,
    state text not null check (state in ('LINKED', 'CREATED', 'UNLINKED', 'FAILED')),
    reason text check (btrim(reason) <> ''),
    linked_at timestamptz not null,
    check ((state in ('UNLINKED', 'FAILED')) = (reason is not null))
);

create index match_links_by_match
    on match_links (data_provider, match_external_id, linked_at desc, id desc);

create table match_link_entities (
    match_link_id uuid not null references match_links (id) on delete cascade,
    position integer not null,
    outcome text not null check (outcome in ('LINKED', 'CREATED')),
    entity_type text not null
        check (entity_type in ('COMPETITION', 'SEASON', 'MATCH', 'TEAM', 'PLAYER')),
    entity_id uuid not null,
    primary key (match_link_id, position)
);
