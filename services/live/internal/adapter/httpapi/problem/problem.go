// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

// Package problem is the single place that writes HTTP error responses, each
// one a Problem (RFC 9457) identified by its ProblemCode. See ADR-0008.
package problem

import (
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"

	"go.opentelemetry.io/otel/trace"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	typeBase  = "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/"
	mediaType = "application/problem+json"

	internalErrorDetail    = "The server failed to handle the request."
	notFoundDetail         = "No resource exists at this path."
	methodNotAllowedDetail = "The resource does not support this method; see the Allow header."
)

type entry struct {
	code   domain.ProblemCode
	status int
	title  string
}

var internalError = entry{code: "common.internal-error", status: http.StatusInternalServerError, title: "Internal Error"}

var notFound = entry{code: "common.not-found", status: http.StatusNotFound, title: "Not Found"}

var methodNotAllowed = entry{code: "common.method-not-allowed", status: http.StatusMethodNotAllowed, title: "Method Not Allowed"}

var dependencyUnavailable = entry{code: domain.DependencyUnavailableCode, status: http.StatusServiceUnavailable, title: "Dependency Unavailable"}

var domainEntries = map[domain.ProblemCode]entry{
	dependencyUnavailable.code: dependencyUnavailable,
}

type body struct {
	Type     string `json:"type"`
	Title    string `json:"title"`
	Status   int    `json:"status"`
	Detail   string `json:"detail"`
	Code     string `json:"code"`
	TraceID  string `json:"traceId"`
	Instance string `json:"instance"`
}

// Writer writes Problems and logs the causes it does not expose.
type Writer struct {
	logger *slog.Logger
}

// NewWriter returns a Writer that logs to logger.
func NewWriter(logger *slog.Logger) Writer {
	return Writer{logger: logger}
}

func (pw Writer) write(w http.ResponseWriter, r *http.Request, kind entry, detail string) {
	encoded, _ := json.Marshal(body{
		Type:     typeBase + string(kind.code) + ".md",
		Title:    kind.title,
		Status:   kind.status,
		Detail:   detail,
		Code:     string(kind.code),
		TraceID:  trace.SpanContextFromContext(r.Context()).TraceID().String(),
		Instance: r.URL.EscapedPath(),
	})
	w.Header().Set("Content-Type", mediaType)
	w.WriteHeader(kind.status)
	_, _ = w.Write(encoded)
}

// WriteError responds to r with the Problem of err. The request context must
// hold the server span, whose trace id becomes the traceId. A DomainError with a
// mapped ProblemCode keeps its detail; anything else becomes
// common.internal-error with a fixed detail, and err is logged at error
// level with its ProblemCode, if any.
func (pw Writer) WriteError(w http.ResponseWriter, r *http.Request, err error) {
	attrs := []slog.Attr{slog.String("error", err.Error())}

	var domainErr *domain.DomainError
	if errors.As(err, &domainErr) {
		if kind, mapped := domainEntries[domainErr.Code()]; mapped {
			pw.write(w, r, kind, domainErr.Error())

			return
		}

		attrs = append(attrs, slog.String("code", string(domainErr.Code())))
	}

	pw.logger.LogAttrs(r.Context(), slog.LevelError, "request failed", attrs...)
	pw.write(w, r, internalError, internalErrorDetail)
}

// Unrouted returns a handler that serves mux, except that the 404 and 405
// the ServeMux replies to a request no pattern matches become Problems:
// common.not-found, and common.method-not-allowed keeping the Allow header
// the ServeMux computed. Every other ServeMux reply, such as its redirects,
// passes through unchanged.
func (pw Writer) Unrouted(mux *http.ServeMux) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		fallback, pattern := mux.Handler(r)
		if pattern != "" {
			mux.ServeHTTP(w, r)

			return
		}

		reply := &unroutedReply{header: http.Header{}}
		fallback.ServeHTTP(reply, r)

		switch reply.status {
		case http.StatusNotFound:
			pw.write(w, r, notFound, notFoundDetail)
		case http.StatusMethodNotAllowed:
			w.Header().Set("Allow", reply.header.Get("Allow"))
			pw.write(w, r, methodNotAllowed, methodNotAllowedDetail)
		default:
			mux.ServeHTTP(w, r)
		}
	})
}

type unroutedReply struct {
	header http.Header
	status int
}

func (d *unroutedReply) Header() http.Header { return d.header }

func (d *unroutedReply) WriteHeader(status int) { d.status = status }

func (d *unroutedReply) Write(body []byte) (int, error) { return len(body), nil }
