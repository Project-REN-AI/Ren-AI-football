# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from python_example.domain.greeting_store import GreetingStore


class GreetingStoreContract:
    """Behaviour every GreetingStore keeps; a subclass named ``Test*`` provides the ``greeting_store`` fixture."""

    def test_a_new_store_has_no_messages(self, greeting_store: GreetingStore) -> None:
        assert greeting_store.messages() == []

    def test_returns_the_messages_in_the_order_they_were_saved(self, greeting_store: GreetingStore) -> None:
        greeting_store.save("Hello, Ren Football!")
        greeting_store.save("Hello, Ren!")

        assert greeting_store.messages() == ["Hello, Ren Football!", "Hello, Ren!"]

    def test_keeps_a_message_saved_twice(self, greeting_store: GreetingStore) -> None:
        greeting_store.save("Hello, Ren Football!")
        greeting_store.save("Hello, Ren Football!")

        assert greeting_store.messages() == ["Hello, Ren Football!", "Hello, Ren Football!"]
