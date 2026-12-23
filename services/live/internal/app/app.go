// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

// Package app is the startup point of the service, the only package of the
// service its acceptance tests may start it through.
package app

import (
	"context"
	"io"
	"log/slog"
	"net/http"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/httpapi"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/telemetry"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

// ServiceName names the service in its log lines and telemetry.
const ServiceName = "live"

// Service is the service as it runs, before it listens on any address.
type Service struct {
	// Handler serves every route of the service, health probes included.
	Handler http.Handler
	// Logger writes the service's JSON log lines.
	Logger *slog.Logger
	// Shutdown flushes and stops the telemetry; call it once, when done.
	Shutdown func(context.Context) error
}

// Ports are the adapters the service runs on.
type Ports struct {
	Readiness domain.ReadinessCheck
	Matches   domain.MatchSource
	Replays   domain.ReplayStore
	Clock     domain.Clock
	IDs       domain.ReplayIDGenerator
}

// Access says who may call the API of the service.
type Access = httpapi.Access

// New builds the service on ports, for who has access, writing its log lines to
// stdout and configuring its telemetry only from the standard OTEL_* variables.
func New(ctx context.Context, stdout io.Writer, ports Ports, access Access) (*Service, error) {
	signals, err := telemetry.Setup(ctx, ServiceName, stdout)
	if err != nil {
		return nil, err
	}

	replays := domain.NewReplays(ports.Matches, ports.Replays, ports.Clock, ports.IDs)
	handler := httpapi.NewHandler(ports.Readiness, replays, access, signals.Logger())

	return &Service{
		Handler:  signals.Instrument(handler, httpapi.HealthPaths()...),
		Logger:   signals.Logger(),
		Shutdown: signals.Shutdown,
	}, nil
}
