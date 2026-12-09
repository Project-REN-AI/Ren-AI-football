-- SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
create table catalog_syncs (
    id uuid primary key,
    trigger text not null check (trigger in ('SCHEDULED', 'MANUAL')),
    started_at timestamptz not null,
    finished_at timestamptz
);

create index catalog_syncs_by_start on catalog_syncs (started_at desc, id desc);

create table catalog_sync_competitions (
    sync_id uuid not null references catalog_syncs (id),
    position integer not null,
    competition text not null,
    status text check (status in ('SYNCED', 'FAILED')),
    failure text,
    primary key (sync_id, position),
    check ((status = 'FAILED') = (failure is not null))
);
