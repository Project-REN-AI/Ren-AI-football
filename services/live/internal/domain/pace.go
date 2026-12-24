// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import "time"

const toleratedDelay = time.Second

// Pace tells when to publish each event of a Replay. An event is due when the
// latest time of its period so far comes, at the Speed of the Replay, and a period starts
// when the one before it ends.
type Pace struct {
	playedAt []time.Duration
	speed    Speed
	position int
	reached  time.Time
	overdue  bool
}

// NewPace returns the Pace of a Replay of events that has published position of
// them and goes on from there at now.
func NewPace(events []MatchEvent, speed Speed, position int, now time.Time) *Pace {
	playedAt := make([]time.Duration, 1, len(events)+1)

	var (
		period              int
		periodStart, latest time.Duration
	)

	for _, event := range events {
		if event.Period > period {
			period, periodStart = event.Period, latest
		}

		if event.Period == period {
			latest = max(latest, periodStart+time.Duration(event.PeriodTime)*time.Millisecond)
		}

		playedAt = append(playedAt, latest)
	}

	return &Pace{playedAt: playedAt, speed: speed, position: position, reached: now}
}

// DueAt returns when to publish the event that takes the Replay to position.
func (p *Pace) DueAt(position int) time.Time {
	return p.reached.Add((p.playedAt[position] - p.playedAt[p.position]) / time.Duration(p.speed))
}

// Reach tells the Pace that the Replay got to position at now. A Replay one
// second late or more, or whose wait for an overdue event was interrupted, goes on
// from now, at its Speed, instead of rushing to make up for the delay.
func (p *Pace) Reach(position int, now time.Time) {
	if p.overdue || now.Sub(p.DueAt(position)) >= toleratedDelay {
		p.position, p.reached, p.overdue = position, now, false
	}
}

// Postpone makes every event not published yet due d later, as after a pause of d.
func (p *Pace) Postpone(d time.Duration) {
	p.reached = p.reached.Add(d)
}

// Interrupt tells the Pace that the wait for the event after position was
// interrupted until now, and that the Replay goes on at speed. It goes on from the
// instant of the Match it is at, also between two events, but never past the next
// event, however late the event is.
func (p *Pace) Interrupt(position int, speed Speed, now time.Time) {
	played := now.Sub(p.reached) * time.Duration(p.speed)

	if next := position + 1; next < len(p.playedAt) {
		if due := p.playedAt[next] - p.playedAt[p.position]; played > due {
			played, p.overdue = due, true
		}
	}

	p.reached, p.speed = now.Add(-played/time.Duration(speed)), speed
}
