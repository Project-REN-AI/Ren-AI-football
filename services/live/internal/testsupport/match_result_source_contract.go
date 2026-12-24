// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"reflect"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

// MatchResultFixture is what a test changes in the catalog behind a
// domain.MatchResultSource, as FakeMatchResultSource documents each method.
type MatchResultFixture interface {
	Finish(t *testing.T, match domain.MatchID, result domain.MatchResult)
	Schedule(t *testing.T, match domain.MatchID)
	Stop(t *testing.T)
	Start(t *testing.T)
}

// MatchResultSourceContract runs the behaviour every domain.MatchResultSource keeps as
// subtests of t, one after the other, against the same source, whose catalog fixture
// changes.
func MatchResultSourceContract(t *testing.T, source domain.MatchResultSource, fixture MatchResultFixture) {
	t.Helper()

	expectNone := func(t *testing.T, match domain.MatchID) {
		t.Helper()

		if got, known, err := source.Result(t.Context(), match); err != nil || known {
			t.Errorf("Result() = %+v, %v, %v, want none", got, known, WithCause(err))
		}
	}

	for name, tt := range map[string]struct {
		match  domain.MatchID
		result domain.MatchResult
	}{
		"in regular time": {
			"20000000-0000-4000-8000-000000000001",
			domain.MatchResult{RegularTime: domain.Goals{Home: 4, Away: 2}},
		},
		"in extra time": {
			"20000000-0000-4000-8000-000000000002",
			domain.MatchResult{RegularTime: domain.Goals{Home: 1, Away: 1}, ExtraTime: &domain.Goals{Away: 1}},
		},
		"on penalties": {
			"20000000-0000-4000-8000-000000000003",
			domain.MatchResult{RegularTime: domain.Goals{Home: 1, Away: 1}, ExtraTime: &domain.Goals{}, Penalties: &domain.Goals{Home: 4, Away: 3}},
		},
	} {
		t.Run("gives the result of a Match decided "+name, func(t *testing.T) {
			fixture.Finish(t, tt.match, tt.result)

			if got, known, err := source.Result(t.Context(), tt.match); err != nil || !known || !reflect.DeepEqual(got, tt.result) {
				t.Errorf("Result() = %+v, %v, %v, want %+v", got, known, WithCause(err), tt.result)
			}
		})
	}

	t.Run("gives none for a Match that did not finish", func(t *testing.T) {
		const match domain.MatchID = "20000000-0000-4000-8000-000000000004"

		fixture.Schedule(t, match)
		expectNone(t, match)
	})

	t.Run("gives none for a Match the catalog does not know", func(t *testing.T) {
		expectNone(t, "20000000-0000-4000-8000-000000000099")
	})

	t.Run("is unavailable while the catalog is out, and answers once it is back", func(t *testing.T) {
		const match domain.MatchID = "20000000-0000-4000-8000-000000000005"

		fixture.Finish(t, match, domain.MatchResult{RegularTime: domain.Goals{Home: 1}})
		fixture.Stop(t)

		_, _, err := source.Result(t.Context(), match)
		expectCode(t, err, domain.DependencyUnavailableCode)

		fixture.Start(t)

		if _, known, err := source.Result(t.Context(), match); err != nil || !known {
			t.Errorf("Result() once the catalog is back = %v, %v, want the result", known, WithCause(err))
		}
	})
}
