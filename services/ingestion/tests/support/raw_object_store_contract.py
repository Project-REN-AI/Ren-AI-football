# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import hashlib

import pytest

from ingestion.domain.raw_object_store import RawObjectNotFoundError, RawObjectStore
from support.raw_records import FIRST_CONTENT, SECOND_CONTENT


class RawObjectStoreContract:
    """Behaviour every RawObjectStore keeps; a subclass named ``Test*`` provides the ``store`` fixture, an empty
    store."""

    def test_keeps_the_bytes_under_their_sha256(self, store: RawObjectStore) -> None:
        kept = store.put(FIRST_CONTENT)

        sha256 = hashlib.sha256(FIRST_CONTENT).hexdigest()
        assert (kept.key, kept.sha256, kept.size) == (sha256, sha256, len(FIRST_CONTENT))
        assert store.get(kept.key) == FIRST_CONTENT

    def test_keeping_the_same_bytes_twice_keeps_one_object(self, store: RawObjectStore) -> None:
        first = store.put(FIRST_CONTENT)

        again = store.put(FIRST_CONTENT)

        assert (again, store.get(again.key)) == (first, FIRST_CONTENT)

    def test_keeps_different_bytes_apart(self, store: RawObjectStore) -> None:
        first, second = store.put(FIRST_CONTENT), store.put(SECOND_CONTENT)

        assert (store.get(first.key), store.get(second.key)) == (FIRST_CONTENT, SECOND_CONTENT)

    def test_keeps_empty_bytes(self, store: RawObjectStore) -> None:
        kept = store.put(b"")

        assert (kept.size, store.get(kept.key)) == (0, b"")

    def test_refuses_a_key_it_does_not_keep(self, store: RawObjectStore) -> None:
        store.put(FIRST_CONTENT)

        with pytest.raises(RawObjectNotFoundError):
            store.get(hashlib.sha256(SECOND_CONTENT).hexdigest())
