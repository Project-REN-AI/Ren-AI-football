// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi

import (
	"net/http"
	nethttp "net/http"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/architecture/testdata/service/internal/status"
)

const teapot = 418

func plainError(w http.ResponseWriter) {
	http.Error(w, "boom", http.StatusBadRequest)
}

func aliasedError(w http.ResponseWriter) {
	nethttp.Error(w, "boom", nethttp.StatusInternalServerError)
}

func notFound(w http.ResponseWriter, r *http.Request) {
	http.NotFound(w, r)
}

func errorStatus(w http.ResponseWriter) {
	w.WriteHeader(http.StatusUnprocessableEntity)
}

func literalErrorStatus(w http.ResponseWriter) {
	w.WriteHeader(teapot)
}

func unknownStatus(w http.ResponseWriter, status int) {
	w.WriteHeader(status)
}

func successStatus(w http.ResponseWriter) {
	w.WriteHeader(http.StatusOK)
}

func redirectStatus(w http.ResponseWriter) {
	w.WriteHeader(304)
}

type recorder struct {
	http.ResponseWriter
	status int
}

func (r *recorder) WriteHeader(status int) {
	r.status = status
	r.ResponseWriter.WriteHeader(status)
}

type leaky struct {
	http.ResponseWriter
}

func (l *leaky) WriteHeader(status int) {
	http.Error(l.ResponseWriter, "boom", status)
	l.ResponseWriter.WriteHeader(http.StatusInternalServerError)
}

func functionValue(w http.ResponseWriter) {
	respond := http.Error
	respond(w, "boom", http.StatusBadRequest)
}

func methodValue(w http.ResponseWriter) {
	write := w.WriteHeader
	write(http.StatusBadRequest)
}

func methodExpression(w http.ResponseWriter) {
	http.ResponseWriter.WriteHeader(w, http.StatusBadGateway)
}

func handlers(next http.Handler) []http.Handler {
	return []http.Handler{http.NotFoundHandler(), http.TimeoutHandler(next, 0, "")}
}

func moduleConstant(w http.ResponseWriter) {
	w.WriteHeader(status.Accepted)
}
