// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport_test

import (
	"errors"
	"strings"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

func TestWithCauseTellsTheCauseADomainErrorHides(t *testing.T) {
	t.Parallel()

	cause := errors.New("no hosts available in the pool")

	refused := domain.DependencyUnavailable(cause)
	if got := testsupport.WithCause(refused); !errors.Is(got, refused) || !strings.Contains(got.Error(), cause.Error()) {
		t.Errorf("WithCause() = %v, want %v with its cause %v", got, refused, cause)
	}

	for _, err := range []error{nil, cause} {
		if got := testsupport.WithCause(err); !errors.Is(got, err) {
			t.Errorf("WithCause(%v) = %v, want it unchanged", err, got)
		}
	}
}
