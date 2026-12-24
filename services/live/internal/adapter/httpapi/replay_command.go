// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi

import (
	"net/http"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

func (h replayRoutes) command(command domain.ReplayCommand) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		sent := queryOf(r)

		id := sent.replayID(r)
		if len(sent.fieldErrors) > 0 {
			h.problems.WriteInvalidRequest(w, r, sent.fieldErrors...)

			return
		}

		h.obey(w, r, id, command)
	}
}

func (h replayRoutes) changeSpeed(w http.ResponseWriter, r *http.Request) {
	sent := queryOf(r)

	id := sent.replayID(r)
	speed, fieldErrors, err := readSpeed(w, r)

	sent.fieldErrors = append(sent.fieldErrors, fieldErrors...)
	if err != nil || len(sent.fieldErrors) > 0 {
		h.problems.WriteInvalidRequest(w, r, sent.fieldErrors...)

		return
	}

	h.obey(w, r, id, domain.SpeedCommand(speed))
}

func (h replayRoutes) obey(w http.ResponseWriter, r *http.Request, id domain.ReplayID, command domain.ReplayCommand) {
	replay, err := h.replays.Command(r.Context(), id, command)
	if err != nil {
		h.problems.WriteError(w, r, err)

		return
	}

	w.Header().Set("Content-Type", jsonMediaType)
	writeJSON(w, bodyOf(replay))
}
