// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"slices"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/domain"
)

// GreetingStoreContract runs the behaviour every domain.GreetingStore keeps
// as subtests of t, each against a new, empty store made by newStore.
func GreetingStoreContract(t *testing.T, newStore func(t *testing.T) domain.GreetingStore) {
	t.Helper()

	t.Run("a new store has no messages", func(t *testing.T) {
		t.Parallel()

		assertMessages(t, newStore(t), nil)
	})

	t.Run("returns the messages in the order they were saved", func(t *testing.T) {
		t.Parallel()

		store := newStore(t)
		save(t, store, "Hello, Ren Football!")
		save(t, store, "Hello, Ren!")

		assertMessages(t, store, []string{"Hello, Ren Football!", "Hello, Ren!"})
	})

	t.Run("keeps a message saved twice", func(t *testing.T) {
		t.Parallel()

		store := newStore(t)
		save(t, store, "Hello, Ren Football!")
		save(t, store, "Hello, Ren Football!")

		assertMessages(t, store, []string{"Hello, Ren Football!", "Hello, Ren Football!"})
	})
}

func save(t *testing.T, store domain.GreetingStore, message string) {
	t.Helper()

	if err := store.Save(t.Context(), message); err != nil {
		t.Fatalf("Save(%q) returned error %v", message, err)
	}
}

func assertMessages(t *testing.T, store domain.GreetingStore, want []string) {
	t.Helper()

	got, err := store.Messages(t.Context())
	if err != nil {
		t.Fatalf("Messages() returned error %v", err)
	}

	if !slices.Equal(got, want) {
		t.Errorf("Messages() = %q, want %q", got, want)
	}
}
