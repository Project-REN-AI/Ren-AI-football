// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package kafka_test

import (
	"math"
	"reflect"
	"strconv"
	"testing"

	"github.com/twmb/franz-go/pkg/kgo"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/contract"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/kafka"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/statsbomb"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const replayID domain.ReplayID = "7b1c2d3e-4f50-4617-8293-a4b5c6d7e8f9"

func TestRecordOfEveryEventOfAMatchFollowsTheMatchEventContract(t *testing.T) {
	t.Parallel()

	schema, err := contract.LoadFile("../../../../../contracts/live/match-event.schema.json")
	if err != nil {
		t.Fatal(err)
	}

	for _, event := range shootoutEvents(t) {
		record, err := kafka.Record(event)
		if err != nil {
			t.Fatalf("Record(event %d) = %v", event.Index, err)
		}

		var decoded domain.MatchEvent
		if err := schema.Decode(record.Value, &decoded); err != nil {
			t.Errorf("value of event %d: %v", event.Index, err)
		}

		if !reflect.DeepEqual(decoded, event) {
			t.Errorf("value of event %d = %+v, want %+v", event.Index, decoded, event)
		}

		if record.Topic != "live.match.events" || string(record.Key) != string(replayID) {
			t.Errorf("event %d goes to topic %q with key %q, want live.match.events and %s", event.Index, record.Topic, record.Key, replayID)
		}

		if want := []kgo.RecordHeader{{Key: "index", Value: []byte(strconv.Itoa(event.Index))}}; !reflect.DeepEqual(record.Headers, want) {
			t.Errorf("headers of event %d = %v, want %v", event.Index, record.Headers, want)
		}
	}
}

func TestRecordFailsForAnEventThatDoesNotEncode(t *testing.T) {
	t.Parallel()

	record, err := kafka.Record(unencodableEvent())
	if err == nil {
		t.Errorf("Record() = %+v, want an error", record)
	}
}

func shootoutEvents(t *testing.T) []domain.MatchEvent {
	t.Helper()

	match := testsupport.ShootoutMatch()

	events, err := statsbomb.Translate(replayID, domain.MatchReferences{HomeTeam: match.HomeTeam, AwayTeam: match.AwayTeam}, match.Events, match.ThreeSixty)
	if err != nil {
		t.Fatal(err)
	}

	return events
}

func unencodableEvent() domain.MatchEvent {
	return domain.MatchEvent{Replay: replayID, Index: 1, Location: &domain.Location{X: math.NaN()}}
}
