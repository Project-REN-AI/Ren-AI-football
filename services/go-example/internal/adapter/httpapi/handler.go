// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi

import (
	"log/slog"
	"net/http"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/adapter/httpapi/problem"
)

// Greeter greets name or returns why it cannot, as domain.Greet does.
type Greeter func(name string) (string, error)

// NewHandler routes GET /greetings to greet and answers every error with a
// Problem, logging the causes it hides to logger.
func NewHandler(greet Greeter, logger *slog.Logger) http.Handler {
	problems := problem.NewWriter(logger)

	mux := http.NewServeMux()
	mux.HandleFunc("GET /greetings", func(w http.ResponseWriter, r *http.Request) {
		greeting, err := greet(r.URL.Query().Get("name"))
		if err != nil {
			problems.WriteError(w, r, err)

			return
		}

		w.Header().Set("Content-Type", "text/plain; charset=utf-8")
		_, _ = w.Write([]byte(greeting))
	})

	return mux
}
