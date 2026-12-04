// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi

import (
	"log/slog"
	"net/http"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/adapter/httpapi/problem"
)

const (
	livenessPath  = "/livez"
	readinessPath = "/readyz"

	nameParameter = "name"
)

// HealthPaths returns the paths of the liveness and readiness probes that
// NewHandler serves.
func HealthPaths() []string {
	return []string{livenessPath, readinessPath}
}

// Greeter greets name or returns why it cannot, as domain.Greet does.
type Greeter func(name string) (string, error)

// NewHandler routes GET /greetings to greet, serves the health probes and
// answers every error, unknown routes and wrong methods included, with a
// Problem, logging the causes it hides to logger.
func NewHandler(greet Greeter, logger *slog.Logger) http.Handler {
	problems := problem.NewWriter(logger)

	mux := http.NewServeMux()
	mux.HandleFunc("GET /greetings", func(w http.ResponseWriter, r *http.Request) {
		query := r.URL.Query()
		if !query.Has(nameParameter) {
			problems.WriteInvalidRequest(w, r, problem.MissingParameter(nameParameter))

			return
		}

		greeting, err := greet(query.Get(nameParameter))
		if err != nil {
			problems.WriteError(w, r, err)

			return
		}

		w.Header().Set("Content-Type", "text/plain; charset=utf-8")
		_, _ = w.Write([]byte(greeting))
	})
	mux.HandleFunc("GET "+livenessPath, healthy)
	mux.HandleFunc("GET "+readinessPath, healthy)

	return problems.Unrouted(mux)
}

func healthy(w http.ResponseWriter, _ *http.Request) {
	w.WriteHeader(http.StatusOK)
}
