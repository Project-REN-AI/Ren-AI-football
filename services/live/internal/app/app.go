// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

// Package app is the startup point of the service, the only package of the
// service its acceptance tests may start it through.
package app

import (
	"context"
	"errors"
	"io"
	"log/slog"
	"net/http"
	"sync"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/httpapi"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/telemetry"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/consumer"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/producer"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/reconciler"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/websocket"
)

// DefaultAbandonedAfter is the AbandonedAfter of who does not choose one.
const DefaultAbandonedAfter = domain.AbandonedAfter

// DefaultMaxActiveReplays is the MaxActiveReplays of who does not choose one.
const DefaultMaxActiveReplays = domain.MaxActiveReplays

const DefaultGapAfter = domain.GapAfter

const DefaultCheckAfter = domain.CheckAfter

// ServiceName names the service in its log lines and telemetry.
const ServiceName = "live"

const retryTopicPrefix = "live.match.events."

// Service is the service as it runs, before it listens on any address.
type Service struct {
	// Handler serves every route of the service, health probes included.
	Handler http.Handler
	// Management serves the commands of the maintainer.
	Management http.Handler
	// Logger writes the service's JSON log lines.
	Logger *slog.Logger
	// Shutdown ends the streams and stops the Replays, the storing of their events and their check where they are, for the next run to resume, and then flushes and stops the telemetry; call it once, when done.
	Shutdown func(context.Context) error
}

// Ports are the adapters the service runs on.
type Ports struct {
	Readiness domain.ReadinessCheck
	Matches   domain.MatchSource
	// Results is nil when no Scoreboard is to be checked against the result.
	Results      domain.MatchResultSource
	Replays      domain.ReplayStore
	Events       domain.MatchEventStore
	Publisher    domain.MatchEventRepublisher
	Subscription domain.MatchEventSubscription
	Retries      domain.RetryQueue
	DeadLetters  domain.DeadLetterQueue
	Clock        domain.Clock
	IDs          domain.ReplayIDGenerator
}

// Access says who may call the API of the service.
type Access = httpapi.Access

// Settings are what the service lets who runs it choose.
type Settings struct {
	Access Access
	// AbandonedAfter is how long a Replay that nobody watches waits before it ends.
	AbandonedAfter time.Duration
	// MaxActiveReplays is how many Replays may be active before the service refuses
	// to create another.
	MaxActiveReplays int
	// GapAfter is how long after its publication an event that is not stored counts
	// as missing.
	GapAfter time.Duration
	// CheckAfter is how long after a Replay completed its Scoreboard is checked even
	// if events are still missing.
	CheckAfter time.Duration
}

// New builds the service on ports with settings, starts to store the events
// it receives, and goes on with the Replays a former run left active. It writes its log lines to
// stdout and configures its telemetry only from the standard OTEL_* variables.
func New(ctx context.Context, stdout io.Writer, ports Ports, settings Settings) (*Service, error) {
	signals, err := telemetry.Setup(ctx, ServiceName, stdout)
	if err != nil {
		return nil, err
	}

	counters, err := signals.MatchEvents()
	if err != nil {
		return nil, errors.Join(err, signals.Shutdown(ctx))
	}

	delivered, err := signals.DeliveredEvents()
	if err != nil {
		return nil, errors.Join(err, signals.Shutdown(ctx))
	}

	roster := domain.NewRoster(ports.Replays, ports.Clock, settings.MaxActiveReplays)
	if err := signals.ObserveReplays(roster.CountByState); err != nil {
		return nil, errors.Join(err, signals.Shutdown(ctx))
	}

	reconciling := reconciler.New(
		reconciler.Ports{Replays: ports.Replays, Events: ports.Events, Results: ports.Results, Clock: ports.Clock},
		reconciler.Settings{GapAfter: settings.GapAfter, CheckAfter: settings.CheckAfter}, signals.Logger())
	if err := signals.ObserveReconciliation(reconciling.MissingEvents, reconciling.Diverging); err != nil {
		return nil, errors.Join(err, signals.Shutdown(ctx))
	}

	audience := domain.NewAudience(ports.Clock)
	streams := websocket.New(audience, ports.Replays, ports.Events, ports.Clock, signals.Logger(), reconciling.Missing, delivered)

	reconciling.Start(reconciler.Observer{
		GapChanged: streams.GapChanged,
		Found: func(ctx context.Context, event domain.MatchEvent) {
			streams.Notify(ctx, domain.Publication{Event: event})
		},
	})

	storing := consumer.Start(consumer.Ports{
		Subscription: ports.Subscription,
		Replays:      ports.Replays,
		Events:       ports.Events,
		Retries:      ports.Retries,
		DeadLetters:  ports.DeadLetters,
		Clock:        ports.Clock,
	}, signals.Logger(), consumer.Observer{
		Notified: func(ctx context.Context, published domain.Publication) {
			streams.Notify(ctx, published)
			reconciling.Stored(published.Event.Replay, published.Event.Index)
		},
		Settled: func(ctx context.Context, outcome consumer.Outcome) { counters.Consumed(ctx, string(outcome)) },
		Retried: func(ctx context.Context, stage domain.DeliveryStage) {
			counters.Retried(ctx, retryTopicPrefix+stage.String())
		},
		DeadLettered: func(ctx context.Context, cause domain.FailureCause) { counters.DeadLettered(ctx, string(cause)) },
	})

	publishing := producer.New(ports.Matches, ports.Replays, ports.Publisher, audience, roster, ports.Clock, signals.Logger(),
		settings.AbandonedAfter, reconciling.Published, func(id domain.ReplayID, state domain.ReplayState) {
			streams.StateChanged(id, state)
			reconciling.StateChanged(id, state)
		})
	publishing.Resume()

	replays := domain.NewReplays(ports.Matches, ports.Replays, ports.Events, ports.Clock, ports.IDs, roster,
		domain.ReplayPlayer{Start: publishing.Start, Discard: publishing.Discard, Command: publishing.Command})
	handler := httpapi.NewHandler(ports.Readiness, replays, streams.Serve, settings.Access, signals.Logger())

	deadLetters := domain.NewDeadLetters(ports.DeadLetters, ports.Publisher, ports.Replays, ports.Events, ports.Clock)

	return &Service{
		Handler:    signals.Instrument(handler, httpapi.HealthPaths()...),
		Management: signals.Instrument(httpapi.NewManagementHandler(deadLetters, signals.Logger())),
		Logger:     signals.Logger(),
		Shutdown: func(ctx context.Context) error {
			return errors.Join(together(ctx, streams.Shutdown, publishing.Shutdown, storing.Shutdown, reconciling.Shutdown), signals.Shutdown(ctx))
		},
	}, nil
}

func together(ctx context.Context, stops ...func(context.Context) error) error {
	var (
		stopping sync.WaitGroup
		failures = make([]error, len(stops))
	)

	for position, stop := range stops {
		stopping.Go(func() { failures[position] = stop(ctx) })
	}

	stopping.Wait()

	return errors.Join(failures...)
}
