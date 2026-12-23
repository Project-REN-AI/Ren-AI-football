// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package kafka

import (
	"encoding/json/v2"
	"fmt"
	"strconv"

	"github.com/twmb/franz-go/pkg/kgo"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

// IndexHeader is the header of a message that holds the index of its MatchEvent, in decimal.
const IndexHeader = "index"

// Record returns the message of event: contracts/live/match-event.schema.json.
// Its key is the id of the Replay, which keeps the events of one Replay in order.
func Record(event domain.MatchEvent) (*kgo.Record, error) {
	value, err := json.Marshal(event)
	if err != nil {
		return nil, fmt.Errorf("encode event %d: %w", event.Index, err)
	}

	return &kgo.Record{
		Topic:   MatchEventsTopic,
		Key:     []byte(event.Replay),
		Value:   value,
		Headers: []kgo.RecordHeader{{Key: IndexHeader, Value: []byte(strconv.Itoa(event.Index))}},
	}, nil
}
