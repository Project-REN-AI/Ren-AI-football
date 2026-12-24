// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi

import (
	"context"
	"log/slog"
	"net/http"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/httpapi/problem"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	livenessPath  = "/livez"
	readinessPath = "/readyz"

	readinessTimeout = 2 * time.Second
)

// HealthPaths returns the paths of the liveness and readiness probes that
// NewHandler serves.
func HealthPaths() []string {
	return []string{livenessPath, readinessPath}
}

// Stream sends, over the WebSocket it upgrades r to, the events of the Replay with
// id after the index after. It answers every r with a valid handshake.
type Stream func(w http.ResponseWriter, r *http.Request, id domain.ReplayID, after int)

// NewHandler serves replays and the stream of each, as contracts/live/openapi.yaml
// describes, to who has access, and the health probes to anyone. It answers every error, unknown
// routes and wrong methods included, with a Problem, logging the causes it
// hides to logger. The liveness probe always answers 200; the readiness one
// answers 200 while readiness passes and 503 otherwise.
func NewHandler(readiness domain.ReadinessCheck, replays *domain.Replays, stream Stream, access Access, logger *slog.Logger) http.Handler {
	problems := problem.NewWriter(logger)
	routes := replayRoutes{replays: replays, stream: stream, problems: problems}

	mux := http.NewServeMux()
	mux.HandleFunc("POST /replays", routes.create)
	mux.HandleFunc("GET /replays/{"+idParameter+"}", routes.get)
	mux.HandleFunc("GET /replays/{"+idParameter+"}/events", routes.events)
	mux.HandleFunc("GET /replays/{"+idParameter+"}/scoreboard", routes.scoreboard)
	mux.HandleFunc("GET /replays/{"+idParameter+"}/stream", routes.watch)
	mux.HandleFunc("POST /replays/{"+idParameter+"}/pause", routes.command(domain.PauseCommand))
	mux.HandleFunc("POST /replays/{"+idParameter+"}/resume", routes.command(domain.ResumeCommand))
	mux.HandleFunc("POST /replays/{"+idParameter+"}/end", routes.command(domain.EndCommand))
	mux.HandleFunc("POST /replays/{"+idParameter+"}/speed", routes.changeSpeed)
	mux.HandleFunc("GET /matches/{"+idParameter+"}/replayability", routes.replayability)
	mux.HandleFunc("GET "+livenessPath, func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusOK)
	})
	mux.HandleFunc("GET "+readinessPath, func(w http.ResponseWriter, r *http.Request) {
		ctx, cancel := context.WithTimeout(r.Context(), readinessTimeout)
		defer cancel()

		if err := readiness.Check(ctx); err != nil {
			logger.WarnContext(ctx, "readiness check failed", slog.Any("error", err))
			problems.WriteError(w, r, domain.NewDomainError(domain.DependencyUnavailableCode,
				"A dependency of the service does not answer."))

			return
		}

		w.WriteHeader(http.StatusOK)
	})

	return access.guard(problems, problems.Unrouted(mux))
}
