-- SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
alter table catalog_sync_competitions
    drop constraint catalog_sync_competitions_status_check,
    add constraint catalog_sync_competitions_status_check
        check (status in ('SYNCED', 'FAILED', 'CIRCUIT_OPEN'));
