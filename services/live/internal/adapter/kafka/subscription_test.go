// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package kafka_test

import (
	"context"
	"errors"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/kafka"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const matchEventSchema = "../../../../../contracts/live/match-event.schema.json"

func TestNewSubscriptionRefusesWhatItCannotReceiveFrom(t *testing.T) {
	t.Parallel()

	for name, tt := range map[string]struct {
		schema  string
		servers []string
	}{
		"no server":                {matchEventSchema, nil},
		"a server with no address": {matchEventSchema, []string{"localhost:port"}},
		"no schema":                {"missing.json", []string{"localhost:9092"}},
	} {
		if subscription, err := kafka.NewSubscription(tt.schema, tt.servers...); err == nil {
			t.Errorf("NewSubscription() with %s = %v, want an error", name, subscription)
		}
	}
}

func TestReceiveReturnsWhenItsContextIsDoneWhileNothingListensAtTheServer(t *testing.T) {
	t.Parallel()

	subscription, err := kafka.NewSubscription(matchEventSchema, unusedAddress(t))
	if err != nil {
		t.Fatal(err)
	}

	ctx, cancel := context.WithCancel(t.Context())
	cancel()

	for _, stage := range domain.DeliveryStages() {
		if err := subscription.Receive(ctx, stage, func(context.Context, domain.Delivery) error { return nil }); !errors.Is(err, context.Canceled) {
			t.Errorf("Receive() at %v = %v, want %v", stage, err, context.Canceled)
		}
	}
}
