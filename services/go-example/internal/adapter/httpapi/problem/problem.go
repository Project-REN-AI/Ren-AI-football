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

	internalErrorDetail = "The server failed to handle the request."
)

type entry struct {
	code   domain.ProblemCode
	status int
	title  string
}

var internalError = entry{code: "common.internal-error", status: http.StatusInternalServerError, title: "Internal Error"}

var blankName = entry{code: domain.BlankNameCode, status: http.StatusUnprocessableEntity, title: "Blank Name"}

var domainEntries = map[domain.ProblemCode]entry{
	blankName.code: blankName,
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
