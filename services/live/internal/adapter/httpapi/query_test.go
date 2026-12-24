// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi_test

import (
	"fmt"
	"net/http"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

func TestAQueryThatDoesNotDecodeIsAnInvalidRequestOnEveryRouteThatReadsOne(t *testing.T) {
	t.Parallel()

	read := func(t *testing.T, target string) exchange {
		t.Helper()

		return get(t, worldWithStoredEvents(t), target)
	}

	for path, route := range map[string]struct {
		name, value string
		send        func(t *testing.T, target string) exchange
	}{
		eventsPath:     {"from", "3", read},
		scoreboardPath: {"index", "3", read},
		streamPath: {"after", "3", func(t *testing.T, target string) exchange {
			t.Helper()

			return send(t, testsupport.NewFakeReadinessCheck(), worldWithStoredEvents(t), handshake(t, target))
		}},
		reprocessingPath: {"replay", string(keptReplay), func(t *testing.T, target string) exchange {
			t.Helper()

			world := newManagement(t)
			got := world.send(t, command(t, target))

			if republished := world.publisher.Messages(); len(republished) > 0 {
				t.Errorf("POST %s republished %d messages, want none", target, len(republished))
			}

			return got
		}},
	} {
		valid := route.name + "=" + route.value
		encoded := fmt.Sprintf("%%%x%s=%s", route.name[0], route.name[1:], route.value)

		for query, refused := range map[string]string{
			valid + "%":                       route.name,
			valid + ";":                       route.name,
			route.name + "=%zz":               route.name,
			encoded + "%":                     route.name,
			encoded + ";":                     route.name,
			valid + "&" + route.name + "=%zz": route.name,
			valid + "&" + route.name + "%":    route.name + "%",
			valid + "&;" + valid:              ";" + route.name,
			valid + "&=%zz":                   "=",
			valid + "&other=%&other=;":        "other",
		} {
			t.Run(path+"?"+query, func(t *testing.T) {
				t.Parallel()

				assertInvalidRequest(t, route.send(t, path+"?"+query), path, "parameter "+refused)
			})
		}
	}
}

func TestAParameterMayComeWithItsNameEncoded(t *testing.T) {
	t.Parallel()

	world := worldWithStoredEvents(t, periodStarts(1, 2)...)
	if got, want := get(t, world, eventsPath+"?%66rom=2"), get(t, world, eventsPath+"?from=2"); got.status != http.StatusOK || string(got.body) != string(want.body) {
		t.Errorf("GET ?%%66rom=2 = %d %s, want %s", got.status, got.body, want.body)
	}
}
