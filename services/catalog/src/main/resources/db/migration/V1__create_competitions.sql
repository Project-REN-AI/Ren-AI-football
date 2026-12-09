-- SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
create table competitions (
    id uuid primary key,
    name text not null,
    area text not null
);

create index competitions_by_name on competitions (name collate "C", id);

create table external_references (
    entity_type text not null,
    data_provider text not null,
    external_id text not null,
    entity_id uuid not null,
    primary key (entity_type, data_provider, external_id),
    unique (entity_type, data_provider, entity_id)
);
