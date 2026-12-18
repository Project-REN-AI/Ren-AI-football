# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Callable, Sequence
from datetime import UTC, datetime, timedelta
from uuid import UUID

import pytest
from opentelemetry import trace
from opentelemetry.sdk.trace import TracerProvider

from ingestion.domain.ingestion_batch import (
    IngestionBatch,
    IngestionBatchIngested,
    IngestionBatchNotFoundError,
    IngestionBatchNotReopenableError,
    IngestionBatchState,
)
from ingestion.domain.ingestion_batch_queue import IngestionBatchFilter, IngestionBatchQueue, OutboxEvent
from support.ingestion_batches import (
    COMMIT,
    EURO_2024,
    NEXT_COMMIT,
    RAW_RECORDS,
    WORLD_CUP_2022,
    ingested,
    ingestion_batch,
)

QueueHolding = Callable[[list[IngestionBatch]], IngestionBatchQueue]
EVERY_BATCH = IngestionBatchFilter()
NOW = datetime(2026, 12, 14, 18, 0, tzinfo=UTC)


class WorkFailedError(Exception):
    """The work on a held Ingestion Batch failed."""


class PublishFailedError(Exception):
    """The publication of the events of the outbox failed."""


class Publications:
    """A ``publish`` callable that keeps each call's events."""

    def __init__(self) -> None:
        self.calls: list[list[OutboxEvent]] = []

    def __call__(self, events: Sequence[OutboxEvent]) -> None:
        self.calls.append(list(events))

    def batches(self) -> list[list[UUID]]:
        return [[outbox_event.event.batch.id for outbox_event in call] for call in self.calls]


def ingest(batch: IngestionBatch) -> IngestionBatchIngested:
    return batch.ingest(RAW_RECORDS)


class IngestionBatchQueueContract:
    """Behaviour every IngestionBatchQueue keeps; a subclass named ``Test*`` provides the ``queue_holding`` fixture,
    which returns a queue holding exactly the given Ingestion Batches."""

    def test_an_empty_queue_lists_no_batch(self, queue_holding: QueueHolding) -> None:
        page = queue_holding([]).list(EVERY_BATCH, offset=0, limit=50)

        assert (page.items, page.total) == ([], 0)

    def test_returns_the_batch_with_the_id_and_every_field(self, queue_holding: QueueHolding) -> None:
        failed = ingestion_batch(
            7,
            edition=EURO_2024,
            state=IngestionBatchState.FAILED,
            attempts=3,
            reason="events answered 500",
            next_attempt_at=datetime(2026, 12, 14, 18, 30, tzinfo=UTC),
        )
        queue = queue_holding([ingestion_batch(1), failed])

        assert queue.get(failed.id) == failed

    def test_refuses_an_id_no_batch_has(self, queue_holding: QueueHolding) -> None:
        queue = queue_holding([ingestion_batch(1)])

        with pytest.raises(IngestionBatchNotFoundError, match=str(UUID(int=2))):
            queue.get(UUID(int=2))

    def test_lists_by_match_and_then_by_id(self, queue_holding: QueueHolding) -> None:
        batches = [
            ingestion_batch(3, match=20),
            ingestion_batch(2, match=10),
            ingestion_batch(1, match=20, commit=NEXT_COMMIT),
        ]

        page = queue_holding(batches).list(EVERY_BATCH, offset=0, limit=50)

        assert [batch.id for batch in page.items] == [UUID(int=2), UUID(int=1), UUID(int=3)]

    def test_pages_with_offset_and_limit_and_counts_the_whole_listing(self, queue_holding: QueueHolding) -> None:
        queue = queue_holding([ingestion_batch(number) for number in range(1, 6)])

        page = queue.list(EVERY_BATCH, offset=1, limit=2)

        assert ([batch.match for batch in page.items], page.total) == ([2, 3], 5)

    def test_an_offset_past_the_end_lists_nothing_but_still_counts(self, queue_holding: QueueHolding) -> None:
        page = queue_holding([ingestion_batch(1), ingestion_batch(2)]).list(EVERY_BATCH, offset=5, limit=2)

        assert (page.items, page.total) == ([], 2)

    @pytest.mark.parametrize(
        ("batch_filter", "matches"),
        [
            (IngestionBatchFilter(competition=WORLD_CUP_2022.competition), [1, 2]),
            (IngestionBatchFilter(season=EURO_2024.season), [3, 4]),
            (IngestionBatchFilter(state=IngestionBatchState.INGESTED), [2, 4]),
            (IngestionBatchFilter(EURO_2024.competition, EURO_2024.season, IngestionBatchState.INGESTED), [4]),
            (IngestionBatchFilter(competition=EURO_2024.competition, season=WORLD_CUP_2022.season), []),
        ],
        ids=["competition", "season", "state", "edition and state", "no batch matches"],
    )
    def test_lists_only_the_batches_the_filter_keeps(
        self, queue_holding: QueueHolding, batch_filter: IngestionBatchFilter, matches: list[int]
    ) -> None:
        queue = queue_holding(
            [
                ingestion_batch(1),
                ingestion_batch(2, state=IngestionBatchState.INGESTED),
                ingestion_batch(3, edition=EURO_2024),
                ingestion_batch(4, edition=EURO_2024, state=IngestionBatchState.INGESTED),
            ]
        )

        page = queue.list(batch_filter, offset=0, limit=50)

        assert ([batch.match for batch in page.items], page.total) == (matches, len(matches))

    def test_planning_keeps_a_pending_batch_without_attempts_per_match(self, queue_holding: QueueHolding) -> None:
        queue = queue_holding([])

        created = queue.plan(WORLD_CUP_2022, COMMIT, [20, 10])

        page = queue.list(EVERY_BATCH, offset=0, limit=50)
        assert created == 2
        assert [
            (b.match, b.edition, b.commit, b.state, b.attempts, b.reason, b.next_attempt_at) for b in page.items
        ] == [
            (10, WORLD_CUP_2022, COMMIT, IngestionBatchState.PENDING, 0, None, None),
            (20, WORLD_CUP_2022, COMMIT, IngestionBatchState.PENDING, 0, None, None),
        ]
        assert queue.get(page.items[0].id) == page.items[0]

    def test_planning_keeps_no_second_batch_of_a_match_at_the_same_commit(self, queue_holding: QueueHolding) -> None:
        ingested = ingestion_batch(1, match=10, state=IngestionBatchState.INGESTED, attempts=1)
        queue = queue_holding([ingested])

        created = queue.plan(WORLD_CUP_2022, COMMIT, [10, 20, 20])

        page = queue.list(EVERY_BATCH, offset=0, limit=50)
        assert created == 1
        assert [(batch.match, batch.state) for batch in page.items] == [
            (10, IngestionBatchState.INGESTED),
            (20, IngestionBatchState.PENDING),
        ]
        assert queue.get(ingested.id) == ingested

    def test_planning_at_a_new_commit_keeps_a_batch_per_match_and_commit(self, queue_holding: QueueHolding) -> None:
        queue = queue_holding([ingestion_batch(1, match=10)])

        created = queue.plan(WORLD_CUP_2022, NEXT_COMMIT, [10])

        page = queue.list(EVERY_BATCH, offset=0, limit=50)
        assert created == 1
        assert sorted((batch.match, batch.commit) for batch in page.items) == [(10, COMMIT), (10, NEXT_COMMIT)]

    def test_planning_no_match_keeps_nothing(self, queue_holding: QueueHolding) -> None:
        queue = queue_holding([])

        assert (queue.plan(EURO_2024, COMMIT, []), queue.list(EVERY_BATCH, offset=0, limit=50).total) == (0, 0)

    def test_working_with_no_batch_due_returns_none_without_working(self, queue_holding: QueueHolding) -> None:
        queue = queue_holding([ingestion_batch(1, state=IngestionBatchState.INGESTED, attempts=1)])
        worked: list[IngestionBatch] = []

        def work(batch: IngestionBatch) -> IngestionBatchIngested:
            worked.append(batch)
            return ingest(batch)

        assert (queue.work_next(NOW, work), worked) == (None, [])

    def test_works_the_next_due_batch_by_match_and_then_by_id(self, queue_holding: QueueHolding) -> None:
        queue = queue_holding(
            [
                ingestion_batch(3, match=20),
                ingestion_batch(2, match=10, commit=NEXT_COMMIT),
                ingestion_batch(1, match=10),
            ]
        )
        worked: list[IngestionBatch] = []

        def work(batch: IngestionBatch) -> IngestionBatchIngested:
            worked.append(batch)
            return ingest(batch)

        queue.work_next(NOW, work)

        assert worked == [ingestion_batch(1, match=10)]

    def test_keeps_the_batch_the_work_returns(self, queue_holding: QueueHolding) -> None:
        queue = queue_holding([ingestion_batch(1, attempts=2)])
        retried = ingestion_batch(1, attempts=3, reason="events answered 500", next_attempt_at=NOW + timedelta(hours=1))

        kept = queue.work_next(NOW, lambda batch: batch.retry("events answered 500", NOW + timedelta(hours=1)))

        assert (kept, queue.get(UUID(int=1))) == (retried, retried)

    def test_keeps_an_ingested_batch_out_of_the_next_work(self, queue_holding: QueueHolding) -> None:
        queue = queue_holding([ingestion_batch(1), ingestion_batch(2)])

        first = queue.work_next(NOW, ingest)
        second = queue.work_next(NOW, ingest)

        assert (first, second, queue.work_next(NOW, ingest)) == (
            ingestion_batch(1, state=IngestionBatchState.INGESTED),
            ingestion_batch(2, state=IngestionBatchState.INGESTED),
            None,
        )

    def test_a_failed_work_leaves_the_batch_as_it_was_and_frees_it(self, queue_holding: QueueHolding) -> None:
        pending = ingestion_batch(1, attempts=1, reason="events answered 500")
        queue = queue_holding([pending])

        def fail(batch: IngestionBatch) -> IngestionBatch:
            raise WorkFailedError(str(batch.id))

        with pytest.raises(WorkFailedError, match=str(pending.id)):
            queue.work_next(NOW, fail)

        assert queue.get(pending.id) == pending
        assert queue.work_next(NOW, ingest) == ingested(pending)

    @pytest.mark.parametrize(
        "state", [IngestionBatchState.INGESTED, IngestionBatchState.REJECTED, IngestionBatchState.FAILED]
    )
    def test_never_works_a_batch_that_is_not_pending(
        self, queue_holding: QueueHolding, state: IngestionBatchState
    ) -> None:
        queue = queue_holding([ingestion_batch(1, state=state, attempts=1, reason="done")])

        assert queue.work_next(NOW, ingest) is None

    def test_works_a_batch_only_once_its_next_attempt_is_due(self, queue_holding: QueueHolding) -> None:
        later = ingestion_batch(1, match=1, attempts=1, next_attempt_at=NOW + timedelta(seconds=1))
        due = ingestion_batch(2, match=2, attempts=1, next_attempt_at=NOW)
        queue = queue_holding([later, due])

        first = queue.work_next(NOW, ingest)
        second = queue.work_next(NOW, ingest)

        assert (first, second) == (ingested(due), None)
        assert queue.work_next(NOW + timedelta(seconds=1), ingest) == ingested(later)

    def test_a_held_batch_is_skipped_by_another_caller(self, queue_holding: QueueHolding) -> None:
        queue = queue_holding([ingestion_batch(1), ingestion_batch(2)])
        nested: list[IngestionBatch | None] = []

        def work(batch: IngestionBatch) -> IngestionBatchIngested:
            nested.append(queue.work_next(NOW, ingest))
            nested.append(queue.work_next(NOW, ingest))
            return ingest(batch)

        first = queue.work_next(NOW, work)

        assert (first, nested) == (
            ingestion_batch(1, state=IngestionBatchState.INGESTED),
            [ingestion_batch(2, state=IngestionBatchState.INGESTED), None],
        )

    def test_ingesting_keeps_the_event_in_the_outbox_with_the_batch(self, queue_holding: QueueHolding) -> None:
        pending = ingestion_batch(1, attempts=2, reason="events answered 500")
        queue = queue_holding([pending])
        published = Publications()

        kept = queue.work_next(NOW, ingest)

        assert (kept, queue.pending_events()) == (ingested(pending), 1)
        assert queue.publish_pending(10, published) == 1
        assert [outbox_event.event for outbox_event in published.calls[0]] == [pending.ingest(RAW_RECORDS)]

    def test_keeps_the_event_in_the_trace_current_at_the_work(self, queue_holding: QueueHolding) -> None:
        queue = queue_holding([ingestion_batch(1)])
        published = Publications()

        with TracerProvider().get_tracer("contract").start_as_current_span("work") as span:
            queue.work_next(NOW, ingest)
        queue.publish_pending(10, published)

        [[outbox_event]] = published.calls
        trace_id = trace.format_trace_id(span.get_span_context().trace_id)
        assert outbox_event.trace_context["traceparent"].split("-")[1] == trace_id

    @pytest.mark.parametrize(
        "work",
        [
            lambda batch: batch.retry("events answered 500", NOW + timedelta(hours=1)),
            lambda batch: batch.reject("events: 'type' is a required property"),
            lambda batch: batch.fail("events answered 500"),
        ],
        ids=["retry", "reject", "fail"],
    )
    def test_a_work_that_does_not_ingest_keeps_no_event(
        self, queue_holding: QueueHolding, work: Callable[[IngestionBatch], IngestionBatch]
    ) -> None:
        queue = queue_holding([ingestion_batch(1)])
        published = Publications()

        queue.work_next(NOW, work)

        assert (queue.pending_events(), queue.publish_pending(10, published), published.calls) == (0, 0, [])

    def test_a_failed_work_keeps_no_event(self, queue_holding: QueueHolding) -> None:
        queue = queue_holding([ingestion_batch(1)])

        def fail(batch: IngestionBatch) -> IngestionBatchIngested:
            raise WorkFailedError(str(batch.id))

        with pytest.raises(WorkFailedError):
            queue.work_next(NOW, fail)

        assert queue.pending_events() == 0

    def test_publishes_at_most_the_limit_of_the_oldest_events_in_the_order_kept(
        self, queue_holding: QueueHolding
    ) -> None:
        queue = queue_holding([ingestion_batch(3, match=1), ingestion_batch(1, match=2), ingestion_batch(2, match=3)])
        for _ in range(3):
            queue.work_next(NOW, ingest)
        published = Publications()

        first = queue.publish_pending(2, published)
        pending_after_first = queue.pending_events()
        second = queue.publish_pending(2, published)

        assert (first, pending_after_first, second, queue.pending_events()) == (2, 1, 1, 0)
        assert published.batches() == [[UUID(int=3), UUID(int=1)], [UUID(int=2)]]
        assert [outbox_event.position for call in published.calls for outbox_event in call] == sorted(
            outbox_event.position for call in published.calls for outbox_event in call
        )

    def test_publishing_with_no_event_pending_does_not_call_publish(self, queue_holding: QueueHolding) -> None:
        queue = queue_holding([ingestion_batch(1)])
        queue.work_next(NOW, ingest)
        published = Publications()
        queue.publish_pending(10, published)

        assert (queue.publish_pending(10, published), len(published.calls)) == (0, 1)

    def test_a_failed_publication_leaves_every_event_pending(self, queue_holding: QueueHolding) -> None:
        queue = queue_holding([ingestion_batch(1), ingestion_batch(2)])
        queue.work_next(NOW, ingest)
        queue.work_next(NOW, ingest)

        def fail(events: Sequence[OutboxEvent]) -> None:
            raise PublishFailedError(str(len(events)))

        with pytest.raises(PublishFailedError, match="2"):
            queue.publish_pending(10, fail)

        published = Publications()
        assert (queue.pending_events(), queue.publish_pending(10, published)) == (2, 2)
        assert published.batches() == [[UUID(int=1), UUID(int=2)]]

    def test_a_held_outbox_is_skipped_by_another_caller(self, queue_holding: QueueHolding) -> None:
        queue = queue_holding([ingestion_batch(1)])
        queue.work_next(NOW, ingest)
        nested = Publications()
        nested_published: list[int] = []

        def publish(events: Sequence[OutboxEvent]) -> None:
            nested_published.append(queue.publish_pending(10, nested))

        assert (queue.publish_pending(10, publish), nested_published, nested.calls) == (1, [0], [])
        assert queue.pending_events() == 0

    @pytest.mark.parametrize("state", [IngestionBatchState.FAILED, IngestionBatchState.REJECTED])
    def test_reopening_keeps_the_batch_pending_without_attempts_reason_nor_next_attempt(
        self, queue_holding: QueueHolding, state: IngestionBatchState
    ) -> None:
        closed = ingestion_batch(1, state=state, attempts=3, reason="events answered 500")
        queue = queue_holding([closed, ingestion_batch(2, state=state, attempts=1, reason="events answered 500")])
        reopened = ingestion_batch(1)

        assert (queue.reopen(closed.id), queue.get(closed.id)) == (reopened, reopened)
        assert queue.get(UUID(int=2)).state is state
        assert queue.work_next(NOW, ingest) == ingested(reopened)

    @pytest.mark.parametrize("state", [IngestionBatchState.PENDING, IngestionBatchState.INGESTED])
    def test_refuses_to_reopen_a_batch_neither_failed_nor_rejected_and_keeps_it(
        self, queue_holding: QueueHolding, state: IngestionBatchState
    ) -> None:
        batch = ingestion_batch(1, state=state, attempts=1, reason="events answered 500", next_attempt_at=NOW)
        queue = queue_holding([batch])

        with pytest.raises(IngestionBatchNotReopenableError, match=str(batch.id)) as refused:
            queue.reopen(batch.id)

        assert refused.value.state is state
        assert queue.get(batch.id) == batch

    def test_refuses_to_reopen_an_id_no_batch_has(self, queue_holding: QueueHolding) -> None:
        queue = queue_holding([ingestion_batch(1, state=IngestionBatchState.FAILED, attempts=3)])

        with pytest.raises(IngestionBatchNotFoundError, match=str(UUID(int=2))):
            queue.reopen(UUID(int=2))

    def test_reopening_a_batch_held_by_another_caller_is_refused_without_waiting(
        self, queue_holding: QueueHolding
    ) -> None:
        queue = queue_holding([ingestion_batch(1)])
        refusals: list[IngestionBatchState] = []

        def work(batch: IngestionBatch) -> IngestionBatch:
            with pytest.raises(IngestionBatchNotReopenableError) as refused:
                queue.reopen(batch.id)
            refusals.append(refused.value.state)
            return batch.fail("events answered 500")

        queue.work_next(NOW, work)

        assert refusals == [IngestionBatchState.PENDING]
        assert queue.get(UUID(int=1)).state is IngestionBatchState.FAILED

    @pytest.mark.parametrize("state", [IngestionBatchState.FAILED, IngestionBatchState.REJECTED])
    def test_reopening_a_state_keeps_every_batch_in_it_pending_and_only_them(
        self, queue_holding: QueueHolding, state: IngestionBatchState
    ) -> None:
        other = IngestionBatchState.REJECTED if state is IngestionBatchState.FAILED else IngestionBatchState.FAILED
        untouched = [
            ingestion_batch(3, state=other, attempts=1, reason="lineups answered 500"),
            ingestion_batch(4, state=IngestionBatchState.INGESTED, attempts=1),
            ingestion_batch(5, attempts=1, reason="events answered 500", next_attempt_at=NOW),
        ]
        queue = queue_holding(
            [
                ingestion_batch(1, state=state, attempts=3, reason="events answered 500"),
                ingestion_batch(2, edition=EURO_2024, state=state, attempts=1, reason="events answered 500"),
                *untouched,
            ]
        )

        reopened = queue.reopen_all(state)

        assert reopened == 2
        assert [queue.get(UUID(int=number)) for number in (1, 2)] == [
            ingestion_batch(1),
            ingestion_batch(2, edition=EURO_2024),
        ]
        assert [queue.get(batch.id) for batch in untouched] == untouched

    def test_reopening_a_state_no_batch_is_in_reopens_none(self, queue_holding: QueueHolding) -> None:
        queue = queue_holding([ingestion_batch(1, state=IngestionBatchState.INGESTED, attempts=1)])

        assert queue.reopen_all(IngestionBatchState.FAILED) == 0

    @pytest.mark.parametrize("state", [IngestionBatchState.PENDING, IngestionBatchState.INGESTED])
    def test_refuses_to_reopen_a_state_neither_failed_nor_rejected_and_keeps_every_batch(
        self, queue_holding: QueueHolding, state: IngestionBatchState
    ) -> None:
        batches = [
            ingestion_batch(1, attempts=1, reason="events answered 500", next_attempt_at=NOW),
            ingestion_batch(2, state=IngestionBatchState.INGESTED, attempts=1),
        ]
        queue = queue_holding(batches)

        with pytest.raises(IngestionBatchNotReopenableError) as refused:
            queue.reopen_all(state)

        assert refused.value.state is state
        assert [queue.get(batch.id) for batch in batches] == batches
