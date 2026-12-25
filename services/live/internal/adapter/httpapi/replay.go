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

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/contract"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/httpapi/problem"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	maxBodyBytes = 4 << 10

	idParameter = "id"
	matchMember = "match"
	speedMember = "speed"

	jsonMediaType = "application/json"

	notAnID   = "must be a lowercase UUID"
	notASpeed = "must be 1, 2, 5, 10 or 30"
	required  = "is required"
)

var errNotJSON = errors.New("the body is not a JSON object")

type replayBody struct {
	ID              domain.ReplayID    `json:"id"`
	Match           domain.MatchID     `json:"match"`
	State           domain.ReplayState `json:"state"`
	Speed           domain.Speed       `json:"speed"`
	TotalEvents     int                `json:"totalEvents"`
	Versions        versionsBody       `json:"versions"`
	HasFreezeFrames *bool              `json:"hasFreezeFrames,omitzero"`
	CreatedAt       time.Time          `json:"createdAt"`
	ExpiresAt       time.Time          `json:"expiresAt"`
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
	stream   Stream
	problems problem.Writer
}

func (h replayRoutes) create(w http.ResponseWriter, r *http.Request) {
	wanted, fieldErrors, err := readCreation(w, r)
	if err != nil || len(fieldErrors) > 0 {
		h.problems.WriteInvalidRequest(w, r, fieldErrors...)

		return
	}

	replay, err := h.replays.Create(r.Context(), wanted.match, wanted.speed)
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
		ID:              replay.ID,
		Match:           replay.Match,
		State:           replay.State,
		Speed:           replay.Speed,
		TotalEvents:     replay.TotalEvents,
		Versions:        versions,
		HasFreezeFrames: replay.HasFreezeFrames,
		CreatedAt:       replay.CreatedAt,
		ExpiresAt:       replay.ExpiresAt,
	}
}

type creation struct {
	match domain.MatchID
	speed domain.Speed
}

func readCreation(w http.ResponseWriter, r *http.Request) (creation, []problem.FieldError, error) {
	members, fieldErrors, err := readMembers(w, r)
	if err != nil || len(fieldErrors) > 0 {
		return creation{}, fieldErrors, err
	}

	wanted := creation{speed: domain.RealTime}
	wanted.match, fieldErrors = matchOf(members)

	if _, sent := members[speedMember]; sent {
		speed, speedErrors := speedOf(members)
		wanted.speed, fieldErrors = speed, append(fieldErrors, speedErrors...)
	}

	return wanted, append(fieldErrors, unknownMembers(members, matchMember, speedMember)...), nil
}

func readSpeed(w http.ResponseWriter, r *http.Request) (domain.Speed, []problem.FieldError, error) {
	members, fieldErrors, err := readMembers(w, r)
	if err != nil || len(fieldErrors) > 0 {
		return 0, fieldErrors, err
	}

	speed, fieldErrors := speedOf(members)

	return speed, append(fieldErrors, unknownMembers(members, speedMember)...), nil
}

func readMembers(w http.ResponseWriter, r *http.Request) (map[string]jsontext.Value, []problem.FieldError, error) {
	if mediaType, _, err := mime.ParseMediaType(r.Header.Get("Content-Type")); err != nil || mediaType != jsonMediaType {
		return nil, []problem.FieldError{problem.ParameterError("Content-Type", "Content-Type must be "+jsonMediaType)}, nil
	}

	content, err := io.ReadAll(http.MaxBytesReader(w, r.Body, maxBodyBytes))
	if err != nil {
		return nil, nil, err
	}

	var members map[string]jsontext.Value
	if err := json.Unmarshal(content, &members); err != nil {
		return nil, nil, err
	}

	if members == nil {
		return nil, nil, errNotJSON
	}

	return members, nil, nil
}

func unknownMembers(members map[string]jsontext.Value, known ...string) []problem.FieldError {
	var unknown []problem.FieldError

	for _, name := range slices.Sorted(maps.Keys(members)) {
		if !slices.Contains(known, name) {
			unknown = append(unknown, problem.BodyFieldError(pointerTo(name), "is not a member of the request"))
		}
	}

	return unknown
}

func matchOf(members map[string]jsontext.Value) (domain.MatchID, []problem.FieldError) {
	value, sent := members[matchMember]
	if !sent {
		return "", []problem.FieldError{problem.BodyFieldError(pointerTo(matchMember), required)}
	}

	var text string
	if value.Kind() == '"' && json.Unmarshal(value, &text) == nil {
		if match, valid := domain.ParseMatchID(text); valid {
			return match, nil
		}
	}

	return "", []problem.FieldError{problem.BodyFieldError(pointerTo(matchMember), notAnID)}
}

func speedOf(members map[string]jsontext.Value) (domain.Speed, []problem.FieldError) {
	value, sent := members[speedMember]
	if !sent {
		return 0, []problem.FieldError{problem.BodyFieldError(pointerTo(speedMember), required)}
	}

	var times contract.WholeNumber
	if json.Unmarshal(value, &times) == nil {
		if speed, valid := domain.ParseSpeed(int64(times)); valid {
			return speed, nil
		}
	}

	return 0, []problem.FieldError{problem.BodyFieldError(pointerTo(speedMember), notASpeed)}
}

func pointerTo(name string) string {
	return string(jsontext.Pointer("").AppendToken(name))
}
