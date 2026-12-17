# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Callable
from datetime import UTC, datetime
from uuid import UUID

import pytest
from support.ingestion_batches import COMMIT, WORLD_CUP_2022, ingestion_batch

from ingestion.domain.ingestion_batch import IngestionBatch, IngestionBatchState, IngestionBatchTransitionError

RETRY_AT = datetime(2026, 12, 17, 18, 30, tzinfo=UTC)
PENDING = ingestion_batch(1, attempts=1, reason="events answered 503", next_attempt_at=RETRY_AT)


def test_a_planned_batch_is_pending_without_attempts() -> None:
    batch = IngestionBatch.planned(UUID(int=1), 3857256, WORLD_CUP_2022, COMMIT)

    assert batch == IngestionBatch(UUID(int=1), 3857256, WORLD_CUP_2022, COMMIT, IngestionBatchState.PENDING, 0)


def test_ingesting_clears_the_reason_and_the_next_attempt_and_keeps_the_attempts() -> None:
    batch = PENDING.ingest()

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


def test_a_transition_keeps_the_identity_of_the_batch() -> None:
    batch = PENDING.ingest()

    assert (batch.id, batch.match, batch.edition, batch.commit) == (
        PENDING.id,
        PENDING.match,
        PENDING.edition,
        PENDING.commit,
    )


TRANSITIONS: dict[str, Callable[[IngestionBatch], IngestionBatch]] = {
    "ingest": IngestionBatch.ingest,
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
    state: IngestionBatchState, transition: Callable[[IngestionBatch], IngestionBatch]
) -> None:
    with pytest.raises(IngestionBatchTransitionError, match=f"An Ingestion Batch {state.value} cannot"):
        transition(ingestion_batch(1, state=state, attempts=3))
