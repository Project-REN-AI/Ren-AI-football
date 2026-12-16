# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Callable
from datetime import UTC, datetime
from uuid import UUID

import pytest

from ingestion.domain.ingestion_batch import IngestionBatch, IngestionBatchNotFoundError, IngestionBatchState
from ingestion.domain.ingestion_batch_queue import IngestionBatchFilter, IngestionBatchQueue
from support.ingestion_batches import EURO_2024, NEXT_COMMIT, WORLD_CUP_2022, ingestion_batch

QueueHolding = Callable[[list[IngestionBatch]], IngestionBatchQueue]
EVERY_BATCH = IngestionBatchFilter()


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
