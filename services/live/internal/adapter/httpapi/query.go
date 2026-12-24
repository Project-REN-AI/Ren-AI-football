// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi

import (
	"fmt"
	"net/url"
	"strconv"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/httpapi/problem"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	firstParameter = "from"
	lastParameter  = "to"
	limitParameter = "limit"
	indexParameter = "index"
	afterParameter = "after"

	maxIndex     = domain.MaxIndex
	defaultLimit = 50
	maxLimit     = 200
)

type query struct {
	values      url.Values
	fieldErrors []problem.FieldError
}

func (q *query) refuse(name, detail string) {
	q.fieldErrors = append(q.fieldErrors, problem.ParameterError(name, detail))
}

func (q *query) required(name string, most int) int {
	if !q.values.Has(name) {
		q.refuse(name, "is required")

		return 0
	}

	return q.optional(name, 1, 0, most)
}

func (q *query) optional(name string, least, fallback, most int) int {
	sent := q.values[name]
	if len(sent) == 0 {
		return fallback
	}

	number, err := strconv.ParseUint(sent[0], 10, 31)
	if err != nil || len(sent) > 1 || int(number) < least || int(number) > most {
		q.refuse(name, fmt.Sprintf("must be one whole number from %d to %d", least, most))
	}

	return int(number)
}

type eventRange struct {
	first, last, limit int
}

func (q *query) eventRange() eventRange {
	wanted := eventRange{
		first: q.optional(firstParameter, 1, 1, maxIndex),
		last:  q.optional(lastParameter, 1, maxIndex, maxIndex),
		limit: q.optional(limitParameter, 1, defaultLimit, maxLimit),
	}

	if len(q.fieldErrors) == 0 && wanted.last < wanted.first {
		q.refuse(lastParameter, "must not be less than "+firstParameter)
	}

	return wanted
}
