# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import pytest
from support.event_publisher_contract import EventPublisherContract, PublisherUnderTest
from support.fake_event_publisher import FakeEventPublisher


class TestFakeEventPublisher(EventPublisherContract):
    @pytest.fixture
    def publishing(self) -> PublisherUnderTest:
        publisher = FakeEventPublisher()
        return PublisherUnderTest(publisher, lambda count: publisher.messages[:count])

    @pytest.fixture
    def unreachable_publisher(self) -> FakeEventPublisher:
        return FakeEventPublisher(reachable=False)
