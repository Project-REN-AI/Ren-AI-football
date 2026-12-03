// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi

import (
	"errors"
	"net/http"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/domain"
)

const (
	livenessPath  = "/livez"
	readinessPath = "/readyz"
)

// HealthPaths returns the paths of the liveness and readiness probes that
// NewHandler serves.
func HealthPaths() []string {
	return []string{livenessPath, readinessPath}
}

func NewHandler() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /greetings", greet)
	mux.HandleFunc("GET "+livenessPath, healthy)
	mux.HandleFunc("GET "+readinessPath, healthy)

	return mux
}

func greet(w http.ResponseWriter, r *http.Request) {
	greeting, err := domain.Greet(r.URL.Query().Get("name"))
	if errors.Is(err, domain.ErrBlankName) {
		http.Error(w, err.Error(), http.StatusBadRequest)

		return
	}

	w.Header().Set("Content-Type", "text/plain; charset=utf-8")
	_, _ = w.Write([]byte(greeting))
}

func healthy(w http.ResponseWriter, _ *http.Request) {
	w.WriteHeader(http.StatusOK)
}
