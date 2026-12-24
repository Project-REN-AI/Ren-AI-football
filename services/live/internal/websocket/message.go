// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package websocket

import "github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"

type messageType string

const (
	snapshotMessage messageType = "SNAPSHOT"
	eventMessage    messageType = "EVENT"
	stateMessage    messageType = "STATE"
	gapMessage      messageType = "GAP"
)

type goalsBody struct {
	Home int `json:"home"`
	Away int `json:"away"`
}

type scoreboardBody struct {
	Home            int        `json:"home"`
	Away            int        `json:"away"`
	PenaltyShootout *goalsBody `json:"penaltyShootout,omitzero"`
}

type snapshotBody struct {
	Type          messageType        `json:"type"`
	State         domain.ReplayState `json:"state"`
	Scoreboard    scoreboardBody     `json:"scoreboard"`
	MissingEvents int                `json:"missingEvents"`
}

type eventBody struct {
	Type       messageType       `json:"type"`
	Event      domain.MatchEvent `json:"event"`
	Scoreboard scoreboardBody    `json:"scoreboard"`
}

type stateBody struct {
	Type  messageType        `json:"type"`
	State domain.ReplayState `json:"state"`
}

type gapBody struct {
	Type          messageType `json:"type"`
	MissingEvents int         `json:"missingEvents"`
}

func snapshotOf(state domain.ReplayState, scoreboard domain.Scoreboard, missing int) snapshotBody {
	return snapshotBody{Type: snapshotMessage, State: state, Scoreboard: scoreboardOf(scoreboard), MissingEvents: missing}
}

func eventOf(event domain.MatchEvent, scoreboard domain.Scoreboard) eventBody {
	return eventBody{Type: eventMessage, Event: event, Scoreboard: scoreboardOf(scoreboard)}
}

func stateOf(state domain.ReplayState) stateBody {
	return stateBody{Type: stateMessage, State: state}
}

func gapOf(missing int) gapBody {
	return gapBody{Type: gapMessage, MissingEvents: missing}
}

func scoreboardOf(scoreboard domain.Scoreboard) scoreboardBody {
	body := scoreboardBody{Home: scoreboard.Home, Away: scoreboard.Away}
	if shootout := scoreboard.PenaltyShootout; shootout != nil {
		body.PenaltyShootout = new(goalsBody(*shootout))
	}

	return body
}
