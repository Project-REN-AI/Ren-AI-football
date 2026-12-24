// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi

import (
	"cmp"
	"fmt"
	"maps"
	"net/http"
	"net/url"
	"slices"
	"strconv"
	"strings"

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
	refused     map[string]struct{}
	fieldErrors []problem.FieldError
}

func queryOf(r *http.Request) query {
	sent := query{values: url.Values{}, refused: map[string]struct{}{}}

	for pair := range strings.SplitSeq(r.URL.RawQuery, "&") {
		decoded, err := url.ParseQuery(pair)
		if err != nil {
			sent.refuse(nameIn(pair), "must be percent-encoded, with no semicolon")
		}

		for name, values := range decoded {
			sent.values[name] = append(sent.values[name], values...)
		}
	}

	return sent
}

func nameIn(pair string) string {
	raw, _, _ := strings.Cut(pair, "=")
	if name, err := url.QueryUnescape(raw); err == nil {
		return name
	}

	return raw
}

func (q *query) refuse(name, detail string) {
	if _, repeated := q.refused[name]; repeated {
		return
	}

	q.refused[name] = struct{}{}
	q.fieldErrors = append(q.fieldErrors, problem.ParameterError(cmp.Or(name, "="), detail))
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

func (q *query) refuseAllBut(name string) {
	for _, sent := range slices.Sorted(maps.Keys(q.values)) {
		if sent != name {
			q.refuse(sent, "is not a parameter of this operation")
		}
	}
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
