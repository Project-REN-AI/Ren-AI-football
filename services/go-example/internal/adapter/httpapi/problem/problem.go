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

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/domain"
)

const (
	typeBase  = "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/docs/problems/"
	mediaType = "application/problem+json"

	internalErrorDetail  = "The server failed to handle the request."
	invalidRequestDetail = "The request has invalid fields."
)

type entry struct {
	code   domain.ProblemCode
	status int
	title  string
}

var internalError = entry{code: "common.internal-error", status: http.StatusInternalServerError, title: "Internal Error"}

var invalidRequest = entry{code: "common.invalid-request", status: http.StatusBadRequest, title: "Invalid Request"}

var blankName = entry{code: domain.BlankNameCode, status: http.StatusUnprocessableEntity, title: "Blank Name"}

var domainEntries = map[domain.ProblemCode]entry{
	blankName.code: blankName,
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
type FieldError struct {
	Pointer   string `json:"pointer,omitempty"`
	Parameter string `json:"parameter,omitempty"`
	Detail    string `json:"detail"`
}

// BodyFieldError returns the FieldError of the body member at pointer, a JSON
// Pointer (RFC 6901) such as "/match/kickoff".
func BodyFieldError(pointer, detail string) FieldError {
	return FieldError{Pointer: pointer, Detail: detail}
}

// ParameterError returns the FieldError of the query, path or header
// parameter called name.
func ParameterError(name, detail string) FieldError {
	return FieldError{Parameter: name, Detail: detail}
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

// WriteInvalidRequest responds to r with a common.invalid-request Problem
// listing one FieldError per invalid field, first included, so the list is
// never empty.
func (pw Writer) WriteInvalidRequest(w http.ResponseWriter, r *http.Request, first FieldError, rest ...FieldError) {
	pw.write(w, r, invalidRequest, invalidRequestDetail, append([]FieldError{first}, rest...)...)
}
