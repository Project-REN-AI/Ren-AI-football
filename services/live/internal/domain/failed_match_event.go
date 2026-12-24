// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import "time"

// FailureCause is why a MatchEvent could not be stored.
type FailureCause string

const (
	// CauseOutsideSchema is the cause of a message that is no MatchEvent, which no
	// retry corrects.
	CauseOutsideSchema FailureCause = "outside-schema"
	// CauseDependencyUnavailable is the cause of an event whose store did not answer.
	CauseDependencyUnavailable FailureCause = "dependency-unavailable"
	// CauseUnexpected is the cause of an event that failed in any other way.
	CauseUnexpected FailureCause = "unexpected"
)

// FailureCauseOf returns the cause of an event that err kept from being stored.
func FailureCauseOf(err error) FailureCause {
	if isUnavailable(err) {
		return CauseDependencyUnavailable
	}

	return CauseUnexpected
}

// MatchEventMessage is a message as its publisher sent it, whatever it holds: Key
// is meant to be the id of the Replay and Index the index of the event, in
// decimal, but nothing checked them. PublishedAt is when it was first published, in
// UTC and to the millisecond, however many times it was sent since.
type MatchEventMessage struct {
	Key         string
	Index       string
	Value       []byte
	PublishedAt time.Time
}

// FailedMatchEvent is a message that was not stored: why, after how many
// Attempts, and when the last one ended, to the millisecond.
type FailedMatchEvent struct {
	Message  MatchEventMessage
	Cause    FailureCause
	Attempts int
	FailedAt time.Time
}

// NewFailedMatchEvent returns the FailedMatchEvent of message, which failed at
// stage because of cause at failedAt.
func NewFailedMatchEvent(message MatchEventMessage, stage DeliveryStage, cause FailureCause, failedAt time.Time) FailedMatchEvent {
	return FailedMatchEvent{Message: message, Cause: cause, Attempts: stage.Attempts(), FailedAt: failedAt.UTC().Truncate(time.Millisecond)}
}
