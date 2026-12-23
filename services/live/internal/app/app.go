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

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/httpapi"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/telemetry"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/producer"
)

// ServiceName names the service in its log lines and telemetry.
const ServiceName = "live"

// Service is the service as it runs, before it listens on any address.
type Service struct {
	// Handler serves every route of the service, health probes included.
	Handler http.Handler
	// Logger writes the service's JSON log lines.
	Logger *slog.Logger
	// Shutdown stops the Replays where they are, for the next run to resume, and then flushes and stops the telemetry; call it once, when done.
	Shutdown func(context.Context) error
}

// Ports are the adapters the service runs on.
type Ports struct {
	Readiness domain.ReadinessCheck
	Matches   domain.MatchSource
	Replays   domain.ReplayStore
	Publisher domain.MatchEventPublisher
	Clock     domain.Clock
	IDs       domain.ReplayIDGenerator
}

// Access says who may call the API of the service.
type Access = httpapi.Access

// New builds the service on ports, for who has access, and goes on publishing the
// Replays a former run left active. It writes its log lines to
// stdout and configures its telemetry only from the standard OTEL_* variables.
func New(ctx context.Context, stdout io.Writer, ports Ports, access Access) (*Service, error) {
	signals, err := telemetry.Setup(ctx, ServiceName, stdout)
	if err != nil {
		return nil, err
	}

	publishing := producer.New(ports.Matches, ports.Replays, ports.Publisher, ports.Clock, signals.Logger())
	publishing.Resume()

	replays := domain.NewReplays(ports.Matches, ports.Replays, ports.Clock, ports.IDs,
		domain.ReplayPlayer{Start: publishing.Start, Discard: publishing.Discard})
	handler := httpapi.NewHandler(ports.Readiness, replays, access, signals.Logger())

	return &Service{
		Handler: signals.Instrument(handler, httpapi.HealthPaths()...),
		Logger:  signals.Logger(),
		Shutdown: func(ctx context.Context) error {
			return errors.Join(publishing.Shutdown(ctx), signals.Shutdown(ctx))
		},
	}, nil
}
