// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi

import (
	"context"
	"errors"
	"log/slog"
	"net/http"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/httpapi/problem"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	replayParameter = "replay"

	localManagement    = "localhost:8081"
	loopbackManagement = "127.0.0.1:8081"
)

type reprocessingBody struct {
	Republished   int `json:"republished"`
	AlreadyStored int `json:"alreadyStored"`
	Expired       int `json:"expired"`
	Unreadable    int `json:"unreadable"`
}

type managementRoutes struct {
	deadLetters *domain.DeadLetters
	problems    problem.Writer
	logger      *slog.Logger
}

// NewManagementHandler serves the reprocessing of deadLetters, as
// contracts/live/openapi.yaml describes, only at the local address of the
// management port and to no browser. It answers every error, unknown routes and
// wrong methods included, with a Problem, and logs to logger what each reprocessing did.
func NewManagementHandler(deadLetters *domain.DeadLetters, logger *slog.Logger) http.Handler {
	problems := problem.NewWriter(logger)
	routes := managementRoutes{deadLetters: deadLetters, problems: problems, logger: logger}

	mux := http.NewServeMux()
	mux.HandleFunc("POST /dead-letters/reprocessing", routes.reprocess)

	return Access{Hosts: []string{localManagement, loopbackManagement}}.guard(problems, problems.Unrouted(mux))
}

func (h managementRoutes) reprocess(w http.ResponseWriter, r *http.Request) {
	command := h.deadLetters.Reprocess
	sent := queryOf(r)
	sent.refuseAllBut(replayParameter)

	if wanted, scoped := sent.values[replayParameter]; scoped {
		replay, valid := domain.ParseReplayID(wanted[0])
		if !valid || len(wanted) > 1 {
			sent.refuse(replayParameter, "must be one lowercase UUID")
		}

		command = func(ctx context.Context) (domain.Reprocessing, error) {
			return h.deadLetters.ReprocessReplay(ctx, replay)
		}
	}

	if len(sent.fieldErrors) > 0 {
		h.problems.WriteInvalidRequest(w, r, sent.fieldErrors...)

		return
	}

	done, err := command(r.Context())
	h.log(r.Context(), done, err)

	if err != nil {
		h.problems.WriteError(w, r, err)

		return
	}

	w.Header().Set("Content-Type", jsonMediaType)
	writeJSON(w, reprocessingBody(done))
}

func (h managementRoutes) log(ctx context.Context, done domain.Reprocessing, err error) {
	var refused *domain.DomainError
	if errors.As(err, &refused) && refused.Code() == domain.ReprocessingInProgressCode {
		return
	}

	attrs := []slog.Attr{
		slog.Int("republished", done.Republished), slog.Int("already_stored", done.AlreadyStored),
		slog.Int("expired", done.Expired), slog.Int("unreadable", done.Unreadable),
	}
	if err == nil {
		h.logger.LogAttrs(ctx, slog.LevelInfo, "dead letters reprocessed", attrs...)

		return
	}

	cause := errors.Unwrap(err)
	if cause == nil {
		cause = err
	}

	h.logger.LogAttrs(ctx, slog.LevelWarn, "reprocessing of the dead letters stopped midway", append(attrs, slog.Any("error", cause))...)
}
