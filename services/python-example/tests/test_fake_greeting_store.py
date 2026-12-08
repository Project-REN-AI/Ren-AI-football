# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import pytest
from support.fake_greeting_store import FakeGreetingStore
from support.greeting_store_contract import GreetingStoreContract

from python_example.domain.greeting_store import GreetingStore


class TestFakeGreetingStore(GreetingStoreContract):
    @pytest.fixture
    def greeting_store(self) -> GreetingStore:
        return FakeGreetingStore()
