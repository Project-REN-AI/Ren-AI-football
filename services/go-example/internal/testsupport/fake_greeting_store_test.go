// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport_test

import (
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/testsupport"
)

func TestFakeGreetingStoreKeepsTheGreetingStoreContract(t *testing.T) {
	t.Parallel()

	testsupport.GreetingStoreContract(t, func(*testing.T) domain.GreetingStore {
		return testsupport.NewFakeGreetingStore()
	})
}
