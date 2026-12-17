# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from collections.abc import Iterable, Sequence
from uuid import NAMESPACE_URL, UUID, uuid5

from ingestion.domain.edition import Edition
from ingestion.domain.ingestion_batch import IngestionBatch, IngestionBatchNotFoundError
from ingestion.domain.ingestion_batch_queue import IngestionBatchFilter, IngestionBatchPage


class FakeIngestionBatchQueue:
    """In-memory IngestionBatchQueue holding ``batches``; ``reachable`` says what ``ready`` answers."""

    def __init__(self, batches: Iterable[IngestionBatch] = (), *, reachable: bool = True) -> None:
        self._batches = {batch.id: batch for batch in batches}
        self.reachable = reachable

    def get(self, batch_id: UUID) -> IngestionBatch:
        if batch_id not in self._batches:
            raise IngestionBatchNotFoundError(batch_id)
        return self._batches[batch_id]

    def list(self, batch_filter: IngestionBatchFilter, offset: int, limit: int) -> IngestionBatchPage:
        kept = sorted(
            (batch for batch in self._batches.values() if _keeps(batch_filter, batch)),
            key=lambda batch: (batch.match, str(batch.id)),
        )
        return IngestionBatchPage(kept[offset : offset + limit], len(kept))

    def plan(self, edition: Edition, commit: str, matches: Sequence[int]) -> int:
        planned = {(batch.match, batch.commit) for batch in self._batches.values()}
        new = [match for match in dict.fromkeys(matches) if (match, commit) not in planned]
        for match in new:
            batch = IngestionBatch.planned(uuid5(NAMESPACE_URL, f"{match}@{commit}"), match, edition, commit)
            self._batches[batch.id] = batch
        return len(new)

    def ready(self) -> bool:
        return self.reachable


def _keeps(batch_filter: IngestionBatchFilter, batch: IngestionBatch) -> bool:
    return (
        batch_filter.competition in (None, batch.edition.competition)
        and batch_filter.season in (None, batch.edition.season)
        and batch_filter.state in (None, batch.state)
    )
