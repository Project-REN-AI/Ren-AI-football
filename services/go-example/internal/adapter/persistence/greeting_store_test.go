// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package persistence_test

import (
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/adapter/persistence"
)

func TestOpenPostgresGreetingStoreRejectsAMalformedConnectionString(t *testing.T) {
	t.Parallel()

	store, err := persistence.OpenPostgresGreetingStore(t.Context(), "postgres://%zz")
	if err == nil {
		store.Close()
		t.Fatal("OpenPostgresGreetingStore(malformed) returned no error")
	}
}
