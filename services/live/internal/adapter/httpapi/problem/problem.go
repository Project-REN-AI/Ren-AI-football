// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

// Package problem is the single place that writes HTTP error responses, each
// one a Problem (RFC 9457) identified by its ProblemCode. See ADR-0008.
package problem

import (
	"encoding/json"
	"errors"
	"fmt"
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

var invalidRequest = entry{code: "common.invalid-request", status: http.StatusBadRequest, title: "Invalid Request"}

var replayNotFound = entry{code: domain.ReplayNotFoundCode, status: http.StatusNotFound, title: "Replay Not Found"}

var matchNotReplayable = entry{code: domain.MatchNotReplayableCode, status: http.StatusUnprocessableEntity, title: "Match Not Replayable"}

var replayNotActive = entry{code: domain.ReplayNotActiveCode, status: http.StatusConflict, title: "Replay Not Active"}

var tooManyReplays = entry{code: domain.TooManyReplaysCode, status: http.StatusTooManyRequests, title: "Too Many Replays"}

var reprocessingInProgress = entry{code: domain.ReprocessingInProgressCode, status: http.StatusConflict, title: "Reprocessing In Progress"}

var domainEntries = map[domain.ProblemCode]entry{
	dependencyUnavailable.code:  dependencyUnavailable,
	replayNotFound.code:         replayNotFound,
	matchNotReplayable.code:     matchNotReplayable,
	replayNotActive.code:        replayNotActive,
	tooManyReplays.code:         tooManyReplays,
	reprocessingInProgress.code: reprocessingInProgress,
}

type body struct {
	Type     string       `json:"type"`
	Title    string       `json:"title"`
	Status   int          `json:"status"`
	Detail   string       `json:"detail"`
	Code     string       `json:"code"`
	TraceID  string       `json:"traceId"`
	Instance string       `json:"instance"`
	Errors   []FieldError `json:"errors,omitempty"`
}

// FieldError is one invalid field of a request, located either by a JSON
// Pointer into the body or by the name of a query, path or header parameter.
// Build it with BodyFieldError or ParameterError.
type FieldError struct {
	locator locator
	at      string
	detail  string
}

type locator string

const (
	pointerLocator   locator = "pointer"
	parameterLocator locator = "parameter"
)

// MarshalJSON encodes f as {"<pointer|parameter>": at, "detail": detail}.
func (f FieldError) MarshalJSON() ([]byte, error) {
	return json.Marshal(map[string]string{string(f.locator): f.at, "detail": f.detail})
}

// BodyFieldError returns the FieldError of the body member at pointer, a JSON
// Pointer.
func BodyFieldError(pointer, detail string) FieldError {
	return FieldError{locator: pointerLocator, at: pointer, detail: detail}
}

// ParameterError returns the FieldError of the query, path or header
// parameter called name.
func ParameterError(name, detail string) FieldError {
	return FieldError{locator: parameterLocator, at: name, detail: detail}
}

// Writer writes Problems and logs the causes it does not expose.
type Writer struct {
	logger *slog.Logger
}

// NewWriter returns a Writer that logs to logger.
func NewWriter(logger *slog.Logger) Writer {
	return Writer{logger: logger}
}

func (pw Writer) write(w http.ResponseWriter, r *http.Request, kind entry, detail string, fieldErrors ...FieldError) {
	encoded, _ := json.Marshal(body{
		Type:     typeBase + string(kind.code) + ".md",
		Title:    kind.title,
		Status:   kind.status,
		Detail:   detail,
		Code:     string(kind.code),
		TraceID:  trace.SpanContextFromContext(r.Context()).TraceID().String(),
		Instance: r.URL.EscapedPath(),
		Errors:   fieldErrors,
	})
	w.Header().Set("Content-Type", mediaType)
	w.WriteHeader(kind.status)
	_, _ = w.Write(encoded)
}

// WriteError responds to r with the Problem of err. The request context must
// hold the server span, whose trace id becomes the traceId. A DomainError with a
// mapped ProblemCode keeps its detail, and its cause, if any, is logged at warn
// level; anything else becomes common.internal-error with a fixed detail, and err is logged at error
// level with its ProblemCode, if any.
func (pw Writer) WriteError(w http.ResponseWriter, r *http.Request, err error) {
	attrs := []slog.Attr{slog.String("error", err.Error())}

	var domainErr *domain.DomainError
	if errors.As(err, &domainErr) {
		if kind, mapped := domainEntries[domainErr.Code()]; mapped {
			if cause := errors.Unwrap(domainErr); cause != nil {
				pw.logger.LogAttrs(r.Context(), slog.LevelWarn, "request refused",
					slog.String("code", string(kind.code)), slog.String("error", cause.Error()))
			}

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

// WriteInvalidRequest responds to r with a common.invalid-request Problem
// listing one FieldError per invalid field, or none for a body that is not
// JSON.
func (pw Writer) WriteInvalidRequest(w http.ResponseWriter, r *http.Request, fieldErrors ...FieldError) {
	pw.write(w, r, invalidRequest, invalidRequestDetail(len(fieldErrors)), fieldErrors...)
}

func invalidRequestDetail(count int) string {
	switch count {
	case 0:
		return "The body of the request is not a JSON object."
	case 1:
		return "The request has 1 invalid field."
	default:
		return fmt.Sprintf("The request has %d invalid fields.", count)
	}
}
