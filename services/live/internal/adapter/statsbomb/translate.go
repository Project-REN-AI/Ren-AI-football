// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

// Package statsbomb translates the events of the StatsBomb Open Data into
// Match Events.
package statsbomb

import (
	"cmp"
	"encoding/json/v2"
	"fmt"
	"slices"
	"strings"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

// Translate returns, by index, the events of replay in the content of an events
// file and of the three-sixty file of the same Match, nil when it has none. The
// same contents always give the same events. See ADR-0030. It fails with a
// DomainError of MatchNotReplayableCode, and never makes a value up, when an
// event has an unknown type or value, lacks a required field, or is missing.
func Translate(replay domain.ReplayID, references domain.MatchReferences, events, threeSixty []byte) ([]domain.MatchEvent, error) {
	var rawEvents []rawEvent
	if err := json.Unmarshal(events, &rawEvents); err != nil {
		return nil, domain.MatchNotReplayable("The events of the Match do not follow the Open Data.").CausedBy(err)
	}

	if len(rawEvents) == 0 {
		return nil, domain.MatchNotReplayable("The Match has no events.")
	}

	frames, err := framesByEvent(threeSixty)
	if err != nil {
		return nil, err
	}

	slices.SortStableFunc(rawEvents, func(a, b rawEvent) int { return cmp.Compare(a.Index, b.Index) })

	translated := make([]domain.MatchEvent, 0, len(rawEvents))
	for position, raw := range rawEvents {
		if int64(raw.Index) != int64(position+1) {
			return nil, domain.MatchNotReplayable(fmt.Sprintf("The Match has no single event %d.", position+1))
		}

		r := &reader{references: references}
		event := r.event(&raw, frames[raw.ID])

		if r.problem != "" {
			return nil, domain.MatchNotReplayable(fmt.Sprintf("Event %d of the Match %s.", position+1, r.problem))
		}

		event.Replay = replay
		event.TotalEvents = len(rawEvents)
		translated = append(translated, event)
	}

	return translated, nil
}

func framesByEvent(threeSixty []byte) (map[string]*rawFrame, error) {
	if threeSixty == nil {
		return nil, nil
	}

	var raw []rawFrame
	if err := json.Unmarshal(threeSixty, &raw); err != nil {
		return nil, domain.MatchNotReplayable("The freeze frames of the Match do not follow the Open Data.").CausedBy(err)
	}

	frames := make(map[string]*rawFrame, len(raw))
	for _, frame := range raw {
		frames[frame.EventUUID] = &frame
	}

	return frames, nil
}

func (r *reader) event(raw *rawEvent, frame *rawFrame) domain.MatchEvent {
	kind, known := eventTypes[strings.ToLower(raw.Type.Name)]
	if !known {
		r.refuse("has the unknown type %q", raw.Type.Name)

		return domain.MatchEvent{}
	}

	if kind.needsPlayer {
		present(r, "player", raw.Player)
	}

	if kind.needsLocation && raw.Location == nil {
		r.refuse("has no location")
	}

	event := domain.MatchEvent{
		Index:       int(raw.Index),
		Period:      r.number("period", &raw.Period, 1, maxPeriod),
		PeriodTime:  r.periodTime(raw.Timestamp),
		Minute:      r.count("minute", raw.Minute, 0),
		Second:      r.number("second", raw.Second, 0, maxSecond),
		Type:        kind.translated,
		Team:        r.side(raw.Team),
		Player:      r.optionalPlayer("player", raw.Player),
		Location:    r.optionalLocation("location", raw.Location),
		FreezeFrame: r.freezeFrame(frame),
	}
	kind.details(r, raw, &event)

	return event
}

func (r *reader) freezeFrame(raw *rawFrame) *domain.FreezeFrame {
	if raw == nil {
		return nil
	}

	if raw.VisibleArea == nil || raw.FreezeFrame == nil {
		r.refuse("has a freeze frame without visible_area or freeze_frame")

		return nil
	}

	if len(raw.VisibleArea)%2 != 0 {
		r.refuse("has a visible_area without the y of a corner")

		return nil
	}

	frame := &domain.FreezeFrame{
		VisibleArea: make([]domain.Location, 0, len(raw.VisibleArea)/2),
		Players:     make([]domain.FramedPlayer, 0, len(raw.FreezeFrame)),
	}
	for corner := range slices.Chunk(raw.VisibleArea, 2) {
		frame.VisibleArea = append(frame.VisibleArea, r.location("visible_area corner", corner))
	}

	for _, player := range raw.FreezeFrame {
		frame.Players = append(frame.Players, domain.FramedPlayer{
			Teammate: present(r, "freeze_frame teammate", player.Teammate),
			Actor:    present(r, "freeze_frame actor", player.Actor),
			Keeper:   present(r, "freeze_frame keeper", player.Keeper),
			Location: r.location("freeze_frame location", player.Location),
		})
	}

	return frame
}
