# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Callable
from datetime import UTC, datetime
from uuid import UUID

import pytest
from support.ingestion_batches import COMMIT, RAW_RECORDS, WORLD_CUP_2022, ingestion_batch

from ingestion.domain.ingestion_batch import (
    BATCH_NOT_REOPENABLE,
    IngestionBatch,
    IngestionBatchIngested,
    IngestionBatchNotReopenableError,
    IngestionBatchState,
    IngestionBatchTransitionError,
)
from ingestion.domain.open_data_schema import PASSED
from ingestion.domain.open_data_source import OpenDataFileKind
from ingestion.domain.raw_record import RawObject, RawRecordVersion

RETRY_AT = datetime(2026, 12, 17, 18, 30, tzinfo=UTC)
PENDING = ingestion_batch(1, attempts=1, reason="events answered 503", next_attempt_at=RETRY_AT)


def test_a_planned_batch_is_pending_without_attempts() -> None:
    batch = IngestionBatch.planned(UUID(int=1), 3857256, WORLD_CUP_2022, COMMIT)

    assert batch == IngestionBatch(UUID(int=1), 3857256, WORLD_CUP_2022, COMMIT, IngestionBatchState.PENDING, 0)


def test_ingesting_clears_the_reason_and_the_next_attempt_and_keeps_the_attempts() -> None:
    batch = PENDING.ingest(RAW_RECORDS).batch

    assert (batch.state, batch.attempts, batch.reason, batch.next_attempt_at) == (
        IngestionBatchState.INGESTED,
        1,
        None,
        None,
    )


def test_rejecting_keeps_the_reason_without_a_next_attempt() -> None:
    batch = PENDING.reject("events: 'type' is a required property")

    assert (batch.state, batch.attempts, batch.reason, batch.next_attempt_at) == (
        IngestionBatchState.REJECTED,
        1,
        "events: 'type' is a required property",
        None,
    )


def test_retrying_stays_pending_with_one_attempt_more_until_the_next_attempt() -> None:
    later = datetime(2026, 12, 17, 19, 30, tzinfo=UTC)

    batch = PENDING.retry("lineups answered 502", later)

    assert (batch.state, batch.attempts, batch.reason, batch.next_attempt_at) == (
        IngestionBatchState.PENDING,
        2,
        "lineups answered 502",
        later,
    )


def test_failing_counts_the_last_attempt_and_keeps_the_reason_without_a_next_attempt() -> None:
    batch = PENDING.fail("events answered 503")

    assert (batch.state, batch.attempts, batch.reason, batch.next_attempt_at) == (
        IngestionBatchState.FAILED,
        2,
        "events answered 503",
        None,
    )


def test_ingesting_yields_the_event_with_the_version_of_each_file_kind() -> None:
    three_sixty = RawRecordVersion(1, COMMIT, RawObject.of(b'[{"freeze_frame": []}]'), PASSED)
    raw_records = {**RAW_RECORDS, OpenDataFileKind.THREE_SIXTY: three_sixty}

    event = PENDING.ingest(raw_records)

    assert (event.batch.state, dict(event.raw_records)) == (IngestionBatchState.INGESTED, raw_records)


@pytest.mark.parametrize(
    "kinds",
    [
        [OpenDataFileKind.EVENTS],
        [OpenDataFileKind.LINEUPS, OpenDataFileKind.THREE_SIXTY],
        [OpenDataFileKind.EVENTS, OpenDataFileKind.LINEUPS, OpenDataFileKind.MATCHES],
    ],
    ids=["without the lineups", "without the events", "with a file that is not of the Match"],
)
def test_an_ingested_event_holds_the_events_the_lineups_and_at_most_the_360(kinds: list[OpenDataFileKind]) -> None:
    version = RAW_RECORDS[OpenDataFileKind.EVENTS]

    with pytest.raises(ValueError, match="ingested with the events, the lineups and at most the 360"):
        IngestionBatchIngested(PENDING, dict.fromkeys(kinds, version))


def test_an_ingested_event_keeps_its_versions_whatever_happens_to_the_mapping_it_was_given() -> None:
    raw_records = dict(RAW_RECORDS)
    event = PENDING.ingest(raw_records)

    raw_records.clear()

    assert event == PENDING.ingest(RAW_RECORDS)


def test_a_transition_keeps_the_identity_of_the_batch() -> None:
    batch = PENDING.ingest(RAW_RECORDS).batch

    assert (batch.id, batch.match, batch.edition, batch.commit) == (
        PENDING.id,
        PENDING.match,
        PENDING.edition,
        PENDING.commit,
    )


TRANSITIONS: dict[str, Callable[[IngestionBatch], object]] = {
    "ingest": lambda batch: batch.ingest(RAW_RECORDS),
    "reject": lambda batch: batch.reject("invalid"),
    "retry": lambda batch: batch.retry("answered 503", RETRY_AT),
    "fail": lambda batch: batch.fail("answered 503"),
}


@pytest.mark.parametrize("transition", TRANSITIONS.values(), ids=TRANSITIONS.keys())
@pytest.mark.parametrize(
    "state",
    [IngestionBatchState.INGESTED, IngestionBatchState.REJECTED, IngestionBatchState.FAILED],
    ids=lambda state: state.value,
)
def test_only_a_pending_batch_moves_on(
    state: IngestionBatchState, transition: Callable[[IngestionBatch], object]
) -> None:
    with pytest.raises(IngestionBatchTransitionError, match=f"An Ingestion Batch {state.value} cannot"):
        transition(ingestion_batch(1, state=state, attempts=3))


@pytest.mark.parametrize("state", [IngestionBatchState.FAILED, IngestionBatchState.REJECTED])
def test_reopening_a_failed_or_rejected_batch_makes_it_pending_afresh(state: IngestionBatchState) -> None:
    closed = ingestion_batch(1, state=state, attempts=3, reason="events answered 503")

    assert closed.reopen() == ingestion_batch(1)


@pytest.mark.parametrize("batch", [PENDING, PENDING.ingest(RAW_RECORDS).batch], ids=["pending", "ingested"])
def test_only_a_failed_or_rejected_batch_reopens(batch: IngestionBatch) -> None:
    with pytest.raises(IngestionBatchNotReopenableError, match=str(batch.id)) as refused:
        batch.reopen()

    assert (refused.value.code, refused.value.state) == (BATCH_NOT_REOPENABLE, batch.state)


def test_a_state_neither_failed_nor_rejected_names_no_batch_when_refused() -> None:
    refused = IngestionBatchNotReopenableError(IngestionBatchState.INGESTED)

    assert (refused.code, refused.state) == (BATCH_NOT_REOPENABLE, IngestionBatchState.INGESTED)
    assert "INGESTED" in refused.detail
