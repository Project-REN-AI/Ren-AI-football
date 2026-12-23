// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package statsbomb_test

import (
	"encoding/json/v2"
	"errors"
	"fmt"
	"maps"
	"os"
	"reflect"
	"slices"
	"strings"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/contract"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/statsbomb"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const (
	replayID     domain.ReplayID = "7b1c2d3e-4f50-4617-8293-a4b5c6d7e8f9"
	knownPlayer  domain.PlayerID = "5e6f7081-92a3-44b5-86c7-e8f90a1b2c3d"
	eventUUID                    = "11111111-2222-4333-8444-555555555555"
	eventSchema                  = "../../../../../contracts/live/match-event.schema.json"
	eventsSchema                 = "../../../../../contracts/statsbomb-open-data/events.schema.json"
	framesSchema                 = "../../../../../contracts/statsbomb-open-data/three-sixty.schema.json"
)

func references(match testsupport.SyntheticMatch) domain.MatchReferences {
	return domain.MatchReferences{
		HomeTeam: match.HomeTeam,
		AwayTeam: match.AwayTeam,
		Players:  map[string]domain.PlayerID{"920000010": knownPlayer},
	}
}

func TestSyntheticMatchesFollowTheOpenDataSchemas(t *testing.T) {
	t.Parallel()

	var document any

	for name, match := range syntheticMatches() {
		if err := schema(t, eventsSchema).Decode(match.Events, &document); err != nil {
			t.Errorf("events of the %s match: %v", name, err)
		}

		if match.ThreeSixty == nil {
			continue
		}

		if err := schema(t, framesSchema).Decode(match.ThreeSixty, &document); err != nil {
			t.Errorf("freeze frames of the %s match: %v", name, err)
		}
	}
}

func TestEveryEventOfASyntheticMatchFollowsTheMatchEventSchema(t *testing.T) {
	t.Parallel()

	eventSchema := schema(t, eventSchema)

	for name, match := range syntheticMatches() {
		var raw []map[string]any
		if err := json.Unmarshal(match.Events, &raw); err != nil {
			t.Fatal(err)
		}

		events := translate(t, match)
		if len(events) != len(raw) {
			t.Errorf("the %s match has %d events, want %d", name, len(events), len(raw))
		}

		for position, event := range events {
			if event.Index != position+1 || event.TotalEvents != len(raw) || event.Replay != replayID {
				t.Errorf("event %d of the %s match = %+v, want index %d of %d of %s", position, name, event, position+1, len(raw), replayID)
			}

			var document any
			if err := eventSchema.Decode(encode(t, event), &document); err != nil {
				t.Errorf("event %d of the %s match: %v", event.Index, name, err)
			}
		}
	}
}

func TestTranslationTwiceGivesTheSameBytes(t *testing.T) {
	t.Parallel()

	for name, match := range syntheticMatches() {
		if first, second := encode(t, translate(t, match)), encode(t, translate(t, match)); string(first) != string(second) {
			t.Errorf("two translations of the %s match differ:\n%s\n%s", name, first, second)
		}
	}
}

func TestEventsComeByIndexWhateverTheirPlaceInTheFileAndTheirTime(t *testing.T) {
	t.Parallel()

	match := testsupport.ShootoutMatch()
	want := encode(t, translate(t, match))

	var raw []any
	if err := json.Unmarshal(match.Events, &raw); err != nil {
		t.Fatal(err)
	}

	slices.Reverse(raw)
	match.Events = encode(t, raw)

	got := translate(t, match)
	if string(encode(t, got)) != string(want) {
		t.Error("the order of the file changed the events")
	}

	if !slices.ContainsFunc(got[1:], func(event domain.MatchEvent) bool {
		before := got[event.Index-2]

		return event.Period == before.Period && event.PeriodTime < before.PeriodTime
	}) {
		t.Error("no event has an earlier time than the one before it, so the order proves nothing")
	}
}

func TestNoStatsBombIDNorXGComesOut(t *testing.T) {
	t.Parallel()

	match := testsupport.ShootoutMatch()

	var raw []struct {
		ID     string `json:"id"`
		Player struct {
			ID int64 `json:"id"`
		} `json:"player"`
	}
	if err := json.Unmarshal(match.Events, &raw); err != nil {
		t.Fatal(err)
	}

	hidden := []string{match.HomeTeam, match.AwayTeam, "76543219"}
	for _, event := range raw {
		hidden = append(hidden, event.ID)
		if event.Player.ID != 0 {
			hidden = append(hidden, fmt.Sprint(event.Player.ID))
		}
	}

	out := string(encode(t, translate(t, match)))
	for _, value := range hidden {
		if !strings.Contains(string(match.Events), value) {
			t.Fatalf("%s is not in the file, so its absence proves nothing", value)
		}

		if strings.Contains(out, value) {
			t.Errorf("the events carry %s of StatsBomb", value)
		}
	}
}

func TestAPlayerHasTheIDOfTheCatalogOnlyWhenItKnowsThem(t *testing.T) {
	t.Parallel()

	players := map[string]domain.PlayerID{}
	for _, event := range translate(t, testsupport.ShootoutMatch()) {
		if event.Player != nil {
			players[event.Player.Name] = event.Player.ID
		}
	}

	if got := players["Jana Jardim"]; got != knownPlayer {
		t.Errorf("Jana Jardim has the id %q, want %q", got, knownPlayer)
	}

	if got, played := players["Gabi Gomes"]; !played || got != "" {
		t.Errorf("Gabi Gomes has the id %q, want none", got)
	}
}

func TestAnEventHasTheFreezeFrameOfItsUUID(t *testing.T) {
	t.Parallel()

	events := `[{"id": "` + eventUUID + `", "index": 1, ` + commonFields + `, "type": {"id": 5, "name": "Camera On"}},
		{"id": "99999999-2222-4333-8444-555555555555", "index": 2, ` + commonFields + `, "type": {"id": 5, "name": "Camera On"}}]`
	frames := `[{"event_uuid": "` + eventUUID + `", "visible_area": [1.5, 2, 3, 4], "freeze_frame": [
		{"teammate": true, "actor": false, "keeper": true, "location": [5, 6.25]}]}]`

	got, err := statsbomb.Translate(replayID, testReferences, []byte(events), []byte(frames))
	if err != nil {
		t.Fatal(err)
	}

	want := &domain.FreezeFrame{
		VisibleArea: []domain.Location{{X: 1.5, Y: 2}, {X: 3, Y: 4}},
		Players:     []domain.FramedPlayer{{Teammate: true, Keeper: true, Location: domain.Location{X: 5, Y: 6.25}}},
	}
	if !reflect.DeepEqual(got[0].FreezeFrame, want) || got[1].FreezeFrame != nil {
		t.Errorf("freeze frames = %+v and %+v, want %+v and none", got[0].FreezeFrame, got[1].FreezeFrame, want)
	}
}

func TestAMatchThatDoesNotTranslateIsRefused(t *testing.T) {
	t.Parallel()

	cameraOn := `"type": {"id": 5, "name": "Camera On"}`
	event := func(fields ...string) string {
		return `{"id": "` + eventUUID + `", ` + strings.Join(fields, ", ") + `}`
	}
	goodFrame := `{"teammate": true, "actor": true, "keeper": false, "location": [5, 6]}`

	cases := map[string]struct{ events, frames string }{
		"no events":             {events: `[]`},
		"not JSON":              {events: `[{`},
		"not a list":            {events: `{}`},
		"a repeated member":     {events: "[" + event(`"index": 1, "index": 1`, commonFields, cameraOn) + "]"},
		"an unknown type":       {events: "[" + event(`"index": 1`, commonFields, `"type": {"id": 99, "name": "Drone On"}`) + "]"},
		"no type":               {events: "[" + event(`"index": 1`, commonFields) + "]"},
		"a first event missing": {events: "[" + event(`"index": 2`, commonFields, cameraOn) + "]"},
		"a repeated index":      {events: "[" + event(`"index": 1`, commonFields, cameraOn) + "," + event(`"index": 1`, commonFields, cameraOn) + "]"},
		"a broken index":        {events: "[" + event(`"index": 1.5`, commonFields, cameraOn) + "]"},
		"a Team of neither side": {
			events: "[" + event(`"index": 1`, strings.Replace(commonFields, "910000001", "910000003", 1), cameraOn) + "]",
		},
		"a Team without id": {
			events: "[" + event(`"index": 1`, strings.Replace(commonFields, `"id": 910000001, `, "", 1), cameraOn) + "]",
		},
		"a period 6":    {events: "[" + event(`"index": 1`, strings.Replace(commonFields, `"period": 1`, `"period": 6`, 1), cameraOn) + "]"},
		"a second 60":   {events: "[" + event(`"index": 1`, strings.Replace(commonFields, `"second": 31`, `"second": 60`, 1), cameraOn) + "]"},
		"a huge minute": {events: "[" + event(`"index": 1`, strings.Replace(commonFields, `"minute": 12`, `"minute": 4294967296`, 1), cameraOn) + "]"},
		"no minute":     {events: "[" + event(`"index": 1`, strings.Replace(commonFields, `"minute": 12, `, "", 1), cameraOn) + "]"},
		"a loose time":  {events: "[" + event(`"index": 1`, strings.Replace(commonFields, "00:12:31.250", "0:12:31.25", 1), cameraOn) + "]"},
		"a time that is not one": {
			events: "[" + event(`"index": 1`, strings.Replace(commonFields, "00:12:31.250", "00:61:31.250", 1), cameraOn) + "]",
		},
		"a nameless player": {
			events: "[" + event(`"index": 1`, commonFields, `"type": {"id": 26, "name": "Player On"}, "player": {"id": 1, "name": ""}`) + "]",
		},
		"a point of one coordinate": {
			events: "[" + event(`"index": 1`, commonFields, cameraOn, `"location": [1]`) + "]",
		},
		"frames not JSON": {events: "[" + event(`"index": 1`, commonFields, cameraOn) + "]", frames: `[`},
		"a half corner": {
			events: "[" + event(`"index": 1`, commonFields, cameraOn) + "]",
			frames: `[{"event_uuid": "` + eventUUID + `", "visible_area": [1, 2, 3], "freeze_frame": [` + goodFrame + `]}]`,
		},
		"no visible area": {
			events: "[" + event(`"index": 1`, commonFields, cameraOn) + "]",
			frames: `[{"event_uuid": "` + eventUUID + `", "freeze_frame": [` + goodFrame + `]}]`,
		},
		"no framed players": {
			events: "[" + event(`"index": 1`, commonFields, cameraOn) + "]",
			frames: `[{"event_uuid": "` + eventUUID + `", "visible_area": []}]`,
		},
		"a framed player without teammate": {
			events: "[" + event(`"index": 1`, commonFields, cameraOn) + "]",
			frames: `[{"event_uuid": "` + eventUUID + `", "visible_area": [], "freeze_frame": [` + strings.Replace(goodFrame, `"teammate": true, `, "", 1) + `]}]`,
		},
		"a framed player without actor": {
			events: "[" + event(`"index": 1`, commonFields, cameraOn) + "]",
			frames: `[{"event_uuid": "` + eventUUID + `", "visible_area": [], "freeze_frame": [` + strings.Replace(goodFrame, `"actor": true, `, "", 1) + `]}]`,
		},
		"a framed player without keeper": {
			events: "[" + event(`"index": 1`, commonFields, cameraOn) + "]",
			frames: `[{"event_uuid": "` + eventUUID + `", "visible_area": [], "freeze_frame": [` + strings.Replace(goodFrame, `"keeper": false, `, "", 1) + `]}]`,
		},
		"a framed player nowhere": {
			events: "[" + event(`"index": 1`, commonFields, cameraOn) + "]",
			frames: `[{"event_uuid": "` + eventUUID + `", "visible_area": [], "freeze_frame": [{"teammate": true, "actor": true, "keeper": false, "location": []}]}]`,
		},
	}
	for name, tt := range cases {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			var frames []byte
			if tt.frames != "" {
				frames = []byte(tt.frames)
			}

			got, err := statsbomb.Translate(replayID, testReferences, []byte(tt.events), frames)
			expectRefusal(t, got, err)
		})
	}
}

func syntheticMatches() map[string]testsupport.SyntheticMatch {
	return map[string]testsupport.SyntheticMatch{
		"shootout": testsupport.ShootoutMatch(),
		"goalless": testsupport.GoallessMatch(),
	}
}

func translate(t *testing.T, match testsupport.SyntheticMatch) []domain.MatchEvent {
	t.Helper()

	events, err := statsbomb.Translate(replayID, references(match), match.Events, match.ThreeSixty)
	if err != nil {
		t.Fatalf("Translate() = %v", err)
	}

	return events
}

func expectRefusal(t *testing.T, got []domain.MatchEvent, err error) {
	t.Helper()

	var refused *domain.DomainError
	if got != nil || !errors.As(err, &refused) || refused.Code() != domain.MatchNotReplayableCode {
		t.Errorf("Translate() = %+v, %v, want no event and %s", got, err, domain.MatchNotReplayableCode)
	}
}

func encode(t *testing.T, value any) []byte {
	t.Helper()

	encoded, err := json.Marshal(value, json.Deterministic(true))
	if err != nil {
		t.Fatal(err)
	}

	return encoded
}

func schema(t *testing.T, path string) *contract.Schema {
	t.Helper()

	loaded, err := contract.LoadFile(path)
	if err != nil {
		t.Fatal(err)
	}

	return loaded
}

func sortedKeys[V any](values map[string]V) []string {
	return slices.Sorted(maps.Keys(values))
}

func read(t *testing.T, path string) []byte {
	t.Helper()

	content, err := os.ReadFile(path)
	if err != nil {
		t.Fatal(err)
	}

	return content
}
