# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Callable
from datetime import UTC, datetime, timedelta
from uuid import UUID

import pytest

from ingestion.domain.ingestion_batch import IngestionBatch, IngestionBatchNotFoundError, IngestionBatchState
from ingestion.domain.ingestion_batch_queue import IngestionBatchFilter, IngestionBatchQueue
from support.ingestion_batches import COMMIT, EURO_2024, NEXT_COMMIT, WORLD_CUP_2022, ingestion_batch

QueueHolding = Callable[[list[IngestionBatch]], IngestionBatchQueue]
EVERY_BATCH = IngestionBatchFilter()
NOW = datetime(2026, 12, 14, 18, 0, tzinfo=UTC)


class WorkFailedError(Exception):
    """The work on a held Ingestion Batch failed."""


def ingest(batch: IngestionBatch) -> IngestionBatch:
    return batch.ingest()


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

        def work(batch: IngestionBatch) -> IngestionBatch:
            worked.append(batch)
            return batch.ingest()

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

        def work(batch: IngestionBatch) -> IngestionBatch:
            worked.append(batch)
            return batch.ingest()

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
        assert queue.work_next(NOW, ingest) == pending.ingest()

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

        assert (first, second) == (due.ingest(), None)
        assert queue.work_next(NOW + timedelta(seconds=1), ingest) == later.ingest()

    def test_a_held_batch_is_skipped_by_another_caller(self, queue_holding: QueueHolding) -> None:
        queue = queue_holding([ingestion_batch(1), ingestion_batch(2)])
        nested: list[IngestionBatch | None] = []

        def work(batch: IngestionBatch) -> IngestionBatch:
            nested.append(queue.work_next(NOW, ingest))
            nested.append(queue.work_next(NOW, ingest))
            return batch.ingest()

        first = queue.work_next(NOW, work)

        assert (first, nested) == (
            ingestion_batch(1, state=IngestionBatchState.INGESTED),
            [ingestion_batch(2, state=IngestionBatchState.INGESTED), None],
        )
