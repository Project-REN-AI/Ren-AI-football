// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package httpapi

import (
	"encoding/json/jsontext"
	"encoding/json/v2"
	"errors"
	"io"
	"maps"
	"mime"
	"net/http"
	"slices"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/httpapi/problem"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	maxCreationBytes = 4 << 10

	idParameter = "id"
	matchMember = "match"

	jsonMediaType = "application/json"

	notAnID = "must be a lowercase UUID"
)

var errNotJSON = errors.New("the body is not a JSON object")

type replayBody struct {
	ID          domain.ReplayID    `json:"id"`
	Match       domain.MatchID     `json:"match"`
	State       domain.ReplayState `json:"state"`
	TotalEvents int                `json:"totalEvents"`
	Versions    versionsBody       `json:"versions"`
	CreatedAt   time.Time          `json:"createdAt"`
	ExpiresAt   time.Time          `json:"expiresAt"`
}

type versionsBody struct {
	Events       int64 `json:"events"`
	FreezeFrames int64 `json:"freezeFrames,omitzero"`
}

type replayabilityBody struct {
	Replayable bool `json:"replayable"`
}

type replayRoutes struct {
	replays  *domain.Replays
	problems problem.Writer
}

func (h replayRoutes) create(w http.ResponseWriter, r *http.Request) {
	match, fieldErrors, err := readCreation(w, r)
	if err != nil || len(fieldErrors) > 0 {
		h.problems.WriteInvalidRequest(w, r, fieldErrors...)

		return
	}

	replay, err := h.replays.Create(r.Context(), match)
	if err != nil {
		h.problems.WriteError(w, r, err)

		return
	}

	w.Header().Set("Location", "/replays/"+string(replay.ID))
	w.Header().Set("Content-Type", jsonMediaType)
	w.WriteHeader(http.StatusCreated)
	writeJSON(w, bodyOf(replay))
}

func (h replayRoutes) get(w http.ResponseWriter, r *http.Request) {
	id, valid := domain.ParseReplayID(r.PathValue(idParameter))
	if !valid {
		h.problems.WriteInvalidRequest(w, r, problem.ParameterError(idParameter, notAnID))

		return
	}

	replay, err := h.replays.Get(r.Context(), id)
	if err != nil {
		h.problems.WriteError(w, r, err)

		return
	}

	w.Header().Set("Content-Type", jsonMediaType)
	writeJSON(w, bodyOf(replay))
}

func (h replayRoutes) replayability(w http.ResponseWriter, r *http.Request) {
	match, valid := domain.ParseMatchID(r.PathValue(idParameter))
	if !valid {
		h.problems.WriteInvalidRequest(w, r, problem.ParameterError(idParameter, notAnID))

		return
	}

	replayable, err := h.replays.Replayable(r.Context(), match)
	if err != nil {
		h.problems.WriteError(w, r, err)

		return
	}

	w.Header().Set("Content-Type", jsonMediaType)
	writeJSON(w, replayabilityBody{Replayable: replayable})
}

func writeJSON(w http.ResponseWriter, body any) {
	encoded, _ := json.Marshal(body)
	_, _ = w.Write(encoded)
}

func bodyOf(replay domain.Replay) replayBody {
	versions := versionsBody{Events: replay.Reading.Versions.Events.Version}
	if replay.Reading.Versions.FreezeFrames != nil {
		versions.FreezeFrames = replay.Reading.Versions.FreezeFrames.Version
	}

	return replayBody{
		ID:          replay.ID,
		Match:       replay.Match,
		State:       replay.State,
		TotalEvents: replay.TotalEvents,
		Versions:    versions,
		CreatedAt:   replay.CreatedAt,
		ExpiresAt:   replay.ExpiresAt,
	}
}

func readCreation(w http.ResponseWriter, r *http.Request) (domain.MatchID, []problem.FieldError, error) {
	if mediaType, _, err := mime.ParseMediaType(r.Header.Get("Content-Type")); err != nil || mediaType != jsonMediaType {
		return "", []problem.FieldError{problem.ParameterError("Content-Type", "Content-Type must be "+jsonMediaType)}, nil
	}

	content, err := io.ReadAll(http.MaxBytesReader(w, r.Body, maxCreationBytes))
	if err != nil {
		return "", nil, err
	}

	var members map[string]jsontext.Value
	if err := json.Unmarshal(content, &members); err != nil {
		return "", nil, err
	}

	if members == nil {
		return "", nil, errNotJSON
	}

	match, fieldErrors := matchOf(members)

	for _, name := range slices.Sorted(maps.Keys(members)) {
		if name != matchMember {
			fieldErrors = append(fieldErrors, problem.BodyFieldError(pointerTo(name), "is not a member of the request"))
		}
	}

	return match, fieldErrors, nil
}

func matchOf(members map[string]jsontext.Value) (domain.MatchID, []problem.FieldError) {
	value, sent := members[matchMember]
	if !sent {
		return "", []problem.FieldError{problem.BodyFieldError(pointerTo(matchMember), "is required")}
	}

	var text string
	if value.Kind() == '"' && json.Unmarshal(value, &text) == nil {
		if match, valid := domain.ParseMatchID(text); valid {
			return match, nil
		}
	}

	return "", []problem.FieldError{problem.BodyFieldError(pointerTo(matchMember), notAnID)}
}

func pointerTo(name string) string {
	return string(jsontext.Pointer("").AppendToken(name))
}
