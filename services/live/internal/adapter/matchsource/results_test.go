// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package matchsource_test

import (
	"context"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"reflect"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/matchsource"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

func matchBody(id domain.MatchID, status, result string) string {
	return fmt.Sprintf(`{"id": %q, "season": "7d4e5f60-7182-4a93-b4c5-d6e7f8091a2b",
		"homeTeam": {"id": "3c4d5e6f-7081-4293-a4b5-c6d7e8f90a1b", "name": "Aurora FC"},
		"awayTeam": {"id": "4d5e6f70-8192-43a4-b5c6-d7e8f90a1b2c", "name": "Boreal FC"},
		"startsAt": "2025-08-15T19:00:00Z", "status": %q%s}`, id, status, result)
}

func TestTheResultOfAMatchIsTheOneOfTheCatalog(t *testing.T) {
	t.Parallel()

	finished := func(result string) reply { return ok(matchBody(match, "FINISHED", `, "result": `+result)) }

	for name, tt := range map[string]struct {
		reply reply
		want  *domain.MatchResult
		code  domain.ProblemCode
	}{
		"regular time": {reply: finished(`{"regularTime": {"home": 4, "away": 2.0}}`), want: &domain.MatchResult{RegularTime: domain.Goals{Home: 4, Away: 2}}},
		"penalties": {
			reply: finished(`{"regularTime": {"home": 1, "away": 1}, "extraTime": {"home": 0, "away": 0}, "penalties": {"home": 4, "away": 3}}`),
			want:  &domain.MatchResult{RegularTime: domain.Goals{Home: 1, Away: 1}, ExtraTime: &domain.Goals{}, Penalties: &domain.Goals{Home: 4, Away: 3}},
		},
		"not finished":                {reply: ok(matchBody(match, "SCHEDULED", ""))},
		"finished without a result":   {reply: ok(matchBody(match, "FINISHED", ""))},
		"unknown":                     {reply: notFound("catalog.match-not-found")},
		"no such route":               {reply: notFound("common.not-found"), code: domain.DependencyUnavailableCode},
		"a 404 that is not a Problem": {reply: reply{status: http.StatusNotFound, body: "<html>"}, code: domain.DependencyUnavailableCode},
		"a catalog that fails":        {reply: reply{status: http.StatusInternalServerError}, code: domain.DependencyUnavailableCode},
		"a result before the end":     {reply: ok(matchBody(match, "SCHEDULED", `, "result": {"regularTime": {"home": 1, "away": 0}}`)), code: domain.DependencyUnavailableCode},
		"goals that are no number":    {reply: finished(`{"regularTime": {"home": "1", "away": 0}}`), code: domain.DependencyUnavailableCode},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			got, known, err := resultsOver(t, tt.reply).Result(t.Context(), match)

			var refused *domain.DomainError

			switch {
			case tt.code != "":
				if !errors.As(err, &refused) || refused.Code() != tt.code || errors.Unwrap(refused) == nil {
					t.Errorf("Result() = %v, want code %s with a cause", err, tt.code)
				}
			case tt.want == nil:
				if known || err != nil {
					t.Errorf("Result() = %+v, %v, %v, want none", got, known, testsupport.WithCause(err))
				}
			case err != nil || !known || !reflect.DeepEqual(got, *tt.want):
				t.Errorf("Result() = %+v, %v, %v, want %+v", got, known, testsupport.WithCause(err), *tt.want)
			}
		})
	}
}

func TestReadingAResultFailsOnceTheContextIsDone(t *testing.T) {
	t.Parallel()

	ctx, cancel := context.WithCancel(t.Context())
	cancel()

	if _, _, err := resultsOver(t, ok("")).Result(ctx, match); !errors.Is(err, context.Canceled) {
		t.Errorf("Result(canceled) = %v, want it caused by %v", err, context.Canceled)
	}
}

func TestNewResultsRefusesABaseURLOrContractsItCannotUse(t *testing.T) {
	t.Parallel()

	for name, arguments := range map[string][2]string{
		"a relative URL": {"catalog:8080", contractsDir},
		"another scheme": {"ftp://catalog", contractsDir},
		"no contracts":   {"http://catalog:8080", t.TempDir()},
	} {
		if results, err := matchsource.NewResults(arguments[0], arguments[1]); err == nil {
			t.Errorf("%s gave %v, want an error", name, results)
		}
	}
}

func resultsOver(t *testing.T, answer reply) *matchsource.Results {
	t.Helper()

	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.RequestURI() != "/catalog/matches/"+string(match) {
			w.WriteHeader(http.StatusTeapot)

			return
		}

		w.WriteHeader(answer.status)
		_, _ = io.WriteString(w, answer.body)
	}))
	t.Cleanup(server.Close)

	results, err := matchsource.NewResults(server.URL+"/catalog", contractsDir)
	if err != nil {
		t.Fatal(err)
	}

	return results
}
