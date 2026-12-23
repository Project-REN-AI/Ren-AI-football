// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package identity_test

import (
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/identity"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

func TestRandom(t *testing.T) {
	t.Parallel()

	testsupport.ReplayIDGeneratorContract(t, identity.Random{})
}
