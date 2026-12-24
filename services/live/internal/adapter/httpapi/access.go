// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi

import (
	"net/http"
	"slices"
	"strings"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/httpapi/problem"
)

// Access says who may call the API, so that another site open in the same
// browser cannot. See ADR-0033.
type Access struct {
	// WebOrigin is the only origin a browser may call from, or empty for none.
	WebOrigin string
	// Hosts are the values of the Host header the service answers to.
	Hosts []string
}

func (a Access) guard(problems problem.Writer, next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if slices.Contains(HealthPaths(), r.URL.Path) {
			next.ServeHTTP(w, r)

			return
		}

		if !slices.ContainsFunc(a.Hosts, func(host string) bool { return strings.EqualFold(host, r.Host) }) {
			problems.WriteInvalidRequest(w, r, problem.ParameterError("Host", "Host is not one the service answers to"))

			return
		}

		w.Header().Set("Vary", "Origin")

		origins := r.Header.Values("Origin")
		if len(origins) == 0 {
			next.ServeHTTP(w, r)

			return
		}

		if len(origins) > 1 || origins[0] == "" || origins[0] != a.WebOrigin {
			problems.WriteInvalidRequest(w, r, problem.ParameterError("Origin", "Origin is not the one of the web"))

			return
		}

		w.Header().Set("Access-Control-Allow-Origin", a.WebOrigin)

		if r.Method == http.MethodOptions && r.Header.Get("Access-Control-Request-Method") != "" {
			w.Header().Set("Access-Control-Allow-Methods", "GET, POST")
			w.Header().Set("Access-Control-Allow-Headers", "Content-Type")
			w.WriteHeader(http.StatusNoContent)

			return
		}

		next.ServeHTTP(w, r)
	})
}
