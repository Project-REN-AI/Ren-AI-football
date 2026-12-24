// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi

import (
	"net/http"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/httpapi/problem"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

type eventPageBody struct {
	Items []domain.MatchEvent `json:"items"`
	Next  int                 `json:"next,omitzero"`
}

type goalsBody struct {
	Home int `json:"home"`
	Away int `json:"away"`
}

type scoreboardBody struct {
	Index           int        `json:"index"`
	Home            int        `json:"home"`
	Away            int        `json:"away"`
	PenaltyShootout *goalsBody `json:"penaltyShootout,omitzero"`
}

func (h replayRoutes) events(w http.ResponseWriter, r *http.Request) {
	sent := query{values: r.URL.Query()}
	id := sent.replayID(r)
	wanted := sent.eventRange()

	if len(sent.fieldErrors) > 0 {
		h.problems.WriteInvalidRequest(w, r, sent.fieldErrors...)

		return
	}

	events, err := h.replays.Events(r.Context(), id, wanted.first, wanted.last, wanted.limit+1)
	if err != nil {
		h.problems.WriteError(w, r, err)

		return
	}

	page := eventPageBody{Items: events}
	if len(events) > wanted.limit {
		page = eventPageBody{Items: events[:wanted.limit], Next: events[wanted.limit].Index}
	}

	w.Header().Set("Content-Type", jsonMediaType)
	writeJSON(w, page)
}

func (h replayRoutes) scoreboard(w http.ResponseWriter, r *http.Request) {
	sent := query{values: r.URL.Query()}
	id := sent.replayID(r)
	index := sent.required(indexParameter, maxIndex)

	if len(sent.fieldErrors) > 0 {
		h.problems.WriteInvalidRequest(w, r, sent.fieldErrors...)

		return
	}

	scoreboard, err := h.replays.ScoreboardAt(r.Context(), id, index)
	if err != nil {
		h.problems.WriteError(w, r, err)

		return
	}

	body := scoreboardBody{Index: index, Home: scoreboard.Home, Away: scoreboard.Away}
	if shootout := scoreboard.PenaltyShootout; shootout != nil {
		body.PenaltyShootout = new(goalsBody(*shootout))
	}

	w.Header().Set("Content-Type", jsonMediaType)
	writeJSON(w, body)
}

func (q *query) replayID(r *http.Request) domain.ReplayID {
	id, valid := domain.ParseReplayID(r.PathValue(idParameter))
	if !valid {
		q.fieldErrors = append(q.fieldErrors, problem.ParameterError(idParameter, notAnID))
	}

	return id
}
