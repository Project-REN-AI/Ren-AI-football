// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package statsbomb

import (
	"fmt"
	"math"
	"strconv"
	"strings"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/contract"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	timestampLayout = "15:04:05.000"
	maxPeriod       = 5
	maxSecond       = 59
)

type reader struct {
	references domain.MatchReferences
	problem    string
}

func (r *reader) refuse(format string, args ...any) {
	if r.problem == "" {
		r.problem = fmt.Sprintf(format, args...)
	}
}

func required[T ~string](r *reader, field string, value *named, names vocabulary[T]) T {
	if value == nil {
		r.refuse("has no %s", field)

		return ""
	}

	return optional(r, field, value, names)
}

func optional[T ~string](r *reader, field string, value *named, names vocabulary[T]) T {
	if value == nil {
		return ""
	}

	translated, known := names[strings.ToLower(value.Name)]
	if !known {
		r.refuse("has the unknown %s %q", field, value.Name)
	}

	return translated
}

func present[T any](r *reader, field string, value *T) T {
	if value == nil {
		r.refuse("has no %s", field)

		return *new(T)
	}

	return *value
}

func (r *reader) number(field string, value *contract.WholeNumber, least, most int64) int {
	number := int64(present(r, field, value))
	if value != nil && (number < least || number > most) {
		r.refuse("has the %s %d, not one from %d to %d", field, number, least, most)
	}

	return int(number)
}

func (r *reader) count(field string, value *contract.WholeNumber, least int64) int {
	return r.number(field, value, least, math.MaxInt32)
}

func (r *reader) periodTime(timestamp string) domain.PeriodTime {
	clock, err := time.Parse(timestampLayout, timestamp)
	if err != nil || clock.Format(timestampLayout) != timestamp {
		r.refuse("has the timestamp %q", timestamp)

		return 0
	}

	return domain.PeriodTime(clock.Sub(time.Date(0, time.January, 1, 0, 0, 0, 0, time.UTC)).Milliseconds())
}

func (r *reader) side(team named) domain.Side {
	switch r.externalID("team", team) {
	case r.references.HomeTeam:
		return domain.SideHome
	case r.references.AwayTeam:
		return domain.SideAway
	default:
		r.refuse("is of a Team that does not play the Match")

		return ""
	}
}

func (r *reader) externalID(field string, value named) string {
	return strconv.FormatInt(int64(present(r, field+" id", value.ID)), 10)
}

func (r *reader) player(field string, value *named) domain.Player {
	player := present(r, field, value)
	if value == nil {
		return domain.Player{}
	}

	if player.Name == "" {
		r.refuse("has a %s without name", field)
	}

	return domain.Player{ID: r.references.Players[r.externalID(field, player)], Name: player.Name}
}

func (r *reader) optionalPlayer(field string, value *named) *domain.Player {
	if value == nil {
		return nil
	}

	return new(r.player(field, value))
}

func (r *reader) location(field string, value []float64) domain.Location {
	if len(value) != 2 {
		r.refuse("has the %s %v, not a point", field, value)

		return domain.Location{}
	}

	return domain.Location{X: value[0], Y: value[1]}
}

func (r *reader) optionalLocation(field string, value []float64) *domain.Location {
	if value == nil {
		return nil
	}

	return new(r.location(field, value))
}

func (r *reader) shotEnd(value []float64) *domain.Location {
	if len(value) != 3 {
		return new(r.location("shot end_location", value))
	}

	return &domain.Location{X: value[0], Y: value[1], Z: &value[2]}
}
