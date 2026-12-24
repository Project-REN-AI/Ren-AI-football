// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain_test

import (
	"reflect"
	"testing"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

var (
	playing         = domain.Replay{State: domain.ReplayPlaying, Speed: 2, Position: 1, TotalEvents: 3}
	pausedByAbsence = domain.Replay{State: domain.ReplayPaused, Speed: 2, Position: 1, TotalEvents: 3}
	pausedOnRequest = domain.Replay{State: domain.ReplayPaused, Speed: 2, Position: 1, TotalEvents: 3, PauseRequested: true}
	completed       = domain.Replay{State: domain.ReplayCompleted, Speed: 2, Position: 3, TotalEvents: 3}
	ended           = domain.Replay{State: domain.ReplayEnded, Speed: 2, Position: 1, TotalEvents: 3}
)

func at(speed domain.Speed, replay domain.Replay) domain.Replay {
	replay.Speed = speed

	return replay
}

func TestEachCommandInEachState(t *testing.T) {
	t.Parallel()

	commands := map[string]domain.ReplayCommand{
		"pause": domain.PauseCommand, "resume": domain.ResumeCommand, "end": domain.EndCommand, "speed": domain.SpeedCommand(30),
	}

	for name, tt := range map[string]struct {
		from domain.Replay
		want map[string]domain.Replay
	}{
		"playing": {playing, map[string]domain.Replay{
			"pause": pausedOnRequest, "resume": playing, "end": ended, "speed": at(30, playing),
		}},
		"paused by absence": {pausedByAbsence, map[string]domain.Replay{
			"pause": pausedOnRequest, "resume": pausedByAbsence, "end": ended, "speed": at(30, pausedByAbsence),
		}},
		"paused on request": {pausedOnRequest, map[string]domain.Replay{
			"pause": pausedOnRequest, "resume": pausedByAbsence, "end": ended, "speed": at(30, pausedOnRequest),
		}},
		"completed": {completed, nil},
		"ended":     {ended, nil},
	} {
		for asked, command := range commands {
			got, err := tt.from.Obey(command)

			want, allowed := tt.want[asked]
			if !allowed {
				assertCode(t, err, domain.ReplayNotActiveCode)

				continue
			}

			if err != nil || !reflect.DeepEqual(got, want) {
				t.Errorf("%s, %s gives %+v, %v, want %+v", name, asked, got, err, want)
			}

			if again, err := got.Obey(command); asked != "end" && (err != nil || !reflect.DeepEqual(again, want)) {
				t.Errorf("%s, %s twice gives %+v, %v, want still %+v", name, asked, again, err, want)
			}
		}
	}
}

func TestAViewerUndoesOnlyThePauseByAbsence(t *testing.T) {
	t.Parallel()

	for name, tt := range map[string]struct{ from, watched, alone domain.Replay }{
		"playing":           {playing, playing, pausedByAbsence},
		"paused by absence": {pausedByAbsence, playing, pausedByAbsence},
		"paused on request": {pausedOnRequest, pausedOnRequest, pausedOnRequest},
		"completed":         {completed, completed, completed},
		"ended":             {ended, ended, ended},
	} {
		if got := tt.from.Attended(true); !reflect.DeepEqual(got, tt.watched) {
			t.Errorf("%s, watched, is %+v, want %+v", name, got, tt.watched)
		}

		if got := tt.from.Attended(false); !reflect.DeepEqual(got, tt.alone) {
			t.Errorf("%s, without viewers, is %+v, want %+v", name, got, tt.alone)
		}
	}
}

func TestOnlyAnActiveReplayPublishesOrEnds(t *testing.T) {
	t.Parallel()

	for name, tt := range map[string]struct {
		from, ended, published domain.Replay
		active                 bool
	}{
		"playing":           {playing, ended, completed, true},
		"paused by absence": {pausedByAbsence, ended, completed, true},
		"paused on request": {pausedOnRequest, ended, completed, true},
		"completed":         {completed, completed, completed, false},
		"ended":             {ended, ended, ended, false},
	} {
		if got := tt.from.Ended(); !reflect.DeepEqual(got, tt.ended) {
			t.Errorf("%s, ended, is %+v, want %+v", name, got, tt.ended)
		}

		if got := tt.from.PublishedNext().PublishedNext(); !reflect.DeepEqual(got, tt.published) {
			t.Errorf("%s, after its last event, is %+v, want %+v", name, got, tt.published)
		}

		if got := tt.from.State.Active(); got != tt.active {
			t.Errorf("%s is active = %v, want %v", name, got, tt.active)
		}
	}
}

func TestChangingTheSpeedKeepsTheInstantOfTheMatch(t *testing.T) {
	t.Parallel()

	start := time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC)
	after := func(seconds float64) time.Time { return start.Add(time.Duration(seconds * float64(time.Second))) }

	for name, tt := range map[string]struct {
		speed  domain.Speed
		change func(*domain.Pace)
		due    []time.Time
	}{
		"faster at the start":          {1, func(p *domain.Pace) { p.Interrupt(0, 10, start) }, []time.Time{after(6), after(12)}},
		"faster in the middle":         {1, func(p *domain.Pace) { p.Interrupt(0, 2, after(20)) }, []time.Time{after(40), after(70)}},
		"slower in the middle":         {10, func(p *domain.Pace) { p.Interrupt(0, 1, after(3)) }, []time.Time{after(33), after(93)}},
		"the same speed":               {5, func(p *domain.Pace) { p.Interrupt(0, 5, after(7)) }, []time.Time{after(12), after(24)}},
		"there and back":               {1, func(p *domain.Pace) { p.Interrupt(0, 5, after(10)); p.Interrupt(0, 1, after(11)) }, []time.Time{after(56), after(116)}},
		"after a pause":                {1, func(p *domain.Pace) { p.Postpone(time.Hour); p.Interrupt(0, 2, after(3620)) }, []time.Time{after(3640), after(3670)}},
		"past an event reached late":   {1, func(p *domain.Pace) { p.Reach(1, after(100)); p.Interrupt(1, 2, after(110)) }, []time.Time{after(105), after(135)}},
		"past an event reached early":  {1, func(p *domain.Pace) { p.Reach(1, after(60)); p.Interrupt(1, 2, after(80)) }, []time.Time{after(70), after(100)}},
		"past an event tolerably late": {1, func(p *domain.Pace) { p.Reach(1, after(60.9)) }, []time.Time{after(60), after(120)}},
		"past an event a second late":  {1, func(p *domain.Pace) { p.Reach(1, after(61)) }, []time.Time{after(61), after(121)}},
		"faster past a late event":     {1, func(p *domain.Pace) { p.Interrupt(0, 30, after(100)) }, []time.Time{after(100), after(102)}},
		"slower past a late event":     {30, func(p *domain.Pace) { p.Interrupt(0, 1, after(2.5)) }, []time.Time{after(2.5), after(62.5)}},
	} {
		pace := domain.NewPace([]domain.MatchEvent{{Period: 1, PeriodTime: 60_000}, {Period: 1, PeriodTime: 120_000}}, tt.speed, 0, start)
		tt.change(pace)

		if got := []time.Time{pace.DueAt(1), pace.DueAt(2)}; !reflect.DeepEqual(got, tt.due) {
			t.Errorf("%s: due at %v, want %v", name, got, tt.due)
		}
	}
}

func TestAPausePostponesWhatWasLeftOfTheWait(t *testing.T) {
	t.Parallel()

	start := time.Date(2026, 12, 23, 18, 0, 0, 0, time.UTC)
	pace := domain.NewPace([]domain.MatchEvent{{Period: 1}, {Period: 1, PeriodTime: 60_000}}, 2, 1, start)

	pace.Postpone(time.Hour)
	pace.Postpone(time.Second)

	if got, want := pace.DueAt(2), start.Add(time.Hour+31*time.Second); !got.Equal(want) {
		t.Errorf("due at %v, want %v", got, want)
	}
}
