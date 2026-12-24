// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package app_test

import (
	"context"
	"encoding/json"
	"fmt"
	"maps"
	"net/http"
	"net/http/httptest"
	"slices"
	"strings"
	"testing"
	"testing/synctest"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const checkDelay = 90 * time.Second

func TestTheScoreboardOfACompletedReplayIsCheckedAgainstTheResult(t *testing.T) {
	t.Parallel()

	in := func(period int, by domain.Side) testsupport.EventTime {
		return testsupport.EventTime{Period: period, Goal: by}
	}
	untilTheShootout := []testsupport.EventTime{
		in(1, domain.SideHome), in(2, domain.SideAway), in(3, domain.SideAway), in(4, domain.SideHome), in(5, domain.SideHome), in(5, domain.SideHome), in(5, domain.SideAway),
	}

	for name, tt := range map[string]struct {
		times  []testsupport.EventTime
		result *domain.MatchResult
		want   []string
	}{
		"equal":             {[]testsupport.EventTime{in(1, domain.SideHome)}, resultOf(1, 0), nil},
		"diverging":         {[]testsupport.EventTime{in(1, domain.SideHome)}, resultOf(1, 1), []string{"WARN 1-0, want 1-1"}},
		"without a result":  {[]testsupport.EventTime{in(1, domain.SideHome)}, nil, nil},
		"decided apart":     {untilTheShootout, &domain.MatchResult{RegularTime: domain.Goals{Home: 1, Away: 1}, ExtraTime: &domain.Goals{Home: 1, Away: 1}, Penalties: &domain.Goals{Home: 2, Away: 1}}, nil},
		"another shootout":  {untilTheShootout, &domain.MatchResult{RegularTime: domain.Goals{Home: 1, Away: 1}, ExtraTime: &domain.Goals{Home: 1, Away: 1}, Penalties: &domain.Goals{Home: 3, Away: 1}}, []string{"WARN 2-2 (2-1), want 2-2 (3-1)"}},
		"no extra time":     {untilTheShootout, &domain.MatchResult{RegularTime: domain.Goals{Home: 1, Away: 1}, Penalties: &domain.Goals{Home: 2, Away: 1}}, []string{"WARN 2-2 (2-1), want 1-1 (2-1)"}},
		"shootout unplayed": {untilTheShootout[:2], &domain.MatchResult{RegularTime: domain.Goals{Home: 1, Away: 1}, Penalties: &domain.Goals{}}, []string{"WARN 1-1, want 1-1 (0-0)"}},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				stage := newStage(t)
				if tt.result != nil {
					stage.results.Finish(t, linkedMatch, *tt.result)
				}

				id := stage.create(t, tt.times...)
				watch(t, stage.server, id, "").expect(t, "STATE COMPLETED")
				synctest.Wait()

				stage.expectChecks(t, tt.want...)

				stage.let(time.Hour)
				stage.expectChecks(t, tt.want...)

				if log := stage.log.String(); strings.Contains(log, string(id)) {
					t.Errorf("the log has the id of the Replay: %s", log)
				}
			})
		})
	}
}

func TestAReplayWithAGapIsCheckedNinetySecondsAfterItCompletedAndAgainAtEachLateEvent(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		stage.results.Finish(t, linkedMatch, *resultOf(0, 2))

		id := stage.completeRetaining(t, 3)

		stage.let(checkDelay - aMoment)
		stage.expectChecks(t)
		stage.let(aMoment)
		stage.expectChecks(t, "WARN 0-0, want 0-2")

		stage.events.Start()
		stage.publish(t, periodEnd(id, 4))
		synctest.Wait()
		stage.expectChecks(t, "WARN 0-0, want 0-2")

		stage.publish(t, lateGoal(id, 3))
		synctest.Wait()
		stage.expectChecks(t, "WARN 0-0, want 0-2", "WARN 0-1, want 0-2")

		stage.publish(t, lateGoal(id, 2))
		synctest.Wait()
		stage.publish(t, lateGoal(id, 2))
		synctest.Wait()
		stage.expectChecks(t, "WARN 0-0, want 0-2", "WARN 0-1, want 0-2", "INFO 0-2, want 0-2")
	})
}

func TestALastGoalStillOnItsWayIsNoDivergence(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		stage.results.Finish(t, linkedMatch, *resultOf(5, 5))
		stage.completeRetaining(t, 1)
		stage.expectChecks(t)

		stage.events.Start()
		stage.let(time.Second)
		stage.expectChecks(t, "WARN 0-1, want 5-5")
	})
}

func TestAReplayThatEndedBeforeItsLastEventIsNeverChecked(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		stage.results.Finish(t, linkedMatch, *resultOf(5, 5))
		id := stage.create(t, scored(0, domain.SideHome), atSecond(3600))
		watch(t, stage.server, id, "").expect(t, "EVENT 1 1-0")
		expectAnswer(t, stage.service, id, "end", "", http.StatusOK, "ENDED")

		stage.let(time.Hour)
		stage.restart(t)
		stage.let(time.Hour)
		stage.expectChecks(t)
	})
}

func TestTheCheckWaitsForTheCatalog(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		stage.results.Finish(t, linkedMatch, *resultOf(5, 5))
		stage.results.Stop(t)
		stage.completeRetaining(t, 1)

		stage.events.Start()
		stage.let(time.Minute)
		stage.expectChecks(t)

		stage.results.Start(t)
		stage.let(time.Minute)
		stage.expectChecks(t, "WARN 0-1, want 5-5")
	})
}

func TestAnEventStoredDuringACheckIsCheckedToo(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		stage.results.Finish(t, linkedMatch, *resultOf(0, 1))
		id := stage.completeRetaining(t, 1)

		stage.events.during("after the scoreboard", func() {
			stage.events.Start()
			stage.publish(t, lateGoal(id, 2))
		})

		stage.let(checkDelay)
		stage.expectChecks(t, "WARN 0-0, want 0-1", "INFO 0-1, want 0-1")
	})
}

func TestARestartChecksAgainWhatCompletedBeforeIt(t *testing.T) {
	t.Parallel()

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		stage.results.Finish(t, linkedMatch, *resultOf(5, 5))
		stage.completeRetaining(t, 1)

		stage.let(time.Minute)
		stage.restart(t)

		stage.let(checkDelay - aMoment)
		stage.expectChecks(t)
		stage.let(aMoment)
		stage.expectChecks(t, "WARN 0-0, want 5-5")

		stage.events.Start()
		stage.let(time.Minute)
		stage.expectChecks(t, "WARN 0-0, want 5-5", "WARN 0-1, want 5-5")

		stage.restart(t)
		stage.expectChecks(t, "WARN 0-0, want 5-5", "WARN 0-1, want 5-5", "WARN 0-1, want 5-5")
	})
}

func TestAReplayThatExpiresIsNotChecked(t *testing.T) {
	t.Parallel()

	const lifetime = 24 * time.Hour

	patient := settings
	patient.CheckAfter = 2 * lifetime

	for name, expire := range map[string]func(*stage){
		"before its check": func(s *stage) { s.let(lifetime); s.let(2 * lifetime) },
		"during its check": func(s *stage) {
			s.events.during("before the scoreboard", func() { s.clock.Advance(lifetime) })
			s.events.Start()
			s.let(time.Second)
		},
	} {
		t.Run(name, func(t *testing.T) {
			t.Parallel()

			synctest.Test(t, func(t *testing.T) {
				stage := newStageWith(t, patient)
				stage.results.Finish(t, linkedMatch, *resultOf(0, 1))
				stage.completeRetaining(t, 1)
				expire(stage)
				stage.expectChecks(t)
			})
		})
	}
}

func TestAServiceWithoutTheResultsChecksNothing(t *testing.T) {
	t.Parallel()

	ports := fakePorts(testsupport.NewFakeReadinessCheck())
	matches := testsupport.NewFakeMatchSource()
	ports.Matches, ports.Results = matches, nil

	matches.Link(t, linkedMatch, "5e6f7081-92a3-44b5-86c7-e8f90a1b2c3d")
	matches.IngestEvents(t, linkedMatch, 1)

	service := start(t, ports)
	t.Cleanup(func() { _ = service.Shutdown(context.WithoutCancel(t.Context())) })

	created := request(t, service, http.MethodPost, "/replays", fmt.Sprintf(`{"match": %q}`, linkedMatch))
	watch(t, serveOnPipe(t, service), created.ID, "").expect(t, "EVENT 1 0-0", "STATE COMPLETED")
}

func TestTheMissingEventsAndTheDivergencesOfEachMatchAreExported(t *testing.T) {
	for name, tt := range map[string]struct {
		then                 func(*stage, *testing.T)
		missing, divergences map[string]int64
	}{
		"while two Replays diverge": {
			func(*stage, *testing.T) {}, map[string]int64{"": 2}, map[string]int64{"match=" + string(linkedMatch): 2},
		},
		"once one was corrected": {
			func(s *stage, t *testing.T) {
				s.events.Start()
				s.publish(t, lateGoal(secondReplay, 2))
				synctest.Wait()
			},
			map[string]int64{"": 1},
			map[string]int64{"match=" + string(linkedMatch): 1},
		},
		"once the Match has no result any more": {
			func(s *stage, t *testing.T) {
				s.results.Schedule(t, linkedMatch)
				s.events.Start()

				for _, id := range []domain.ReplayID{firstReplay, secondReplay} {
					s.publish(t, lateGoal(id, 2))
				}

				synctest.Wait()
			},
			map[string]int64{"": 0},
			map[string]int64{},
		},
		"once both expired": {
			func(s *stage, _ *testing.T) { s.let(24 * time.Hour) }, map[string]int64{"": 0}, map[string]int64{},
		},
	} {
		t.Run(name, func(t *testing.T) {
			collector := collectOutsideTheBubble(t)

			synctest.Test(t, func(t *testing.T) {
				stage := newStage(t)
				stage.results.Finish(t, linkedMatch, *resultOf(0, 1))
				stage.completeRetaining(t, 1)
				stage.events.Start()
				stage.completeRetaining(t, 1)
				stage.let(checkDelay)
				tt.then(stage, t)

				if err := stage.service.Shutdown(context.WithoutCancel(t.Context())); err != nil {
					t.Fatalf("shutdown: %v", err)
				}
			})

			for metric, want := range map[string]map[string]int64{
				"live.match.events.missing":           tt.missing,
				"live.scoreboard.divergences.current": tt.divergences,
			} {
				if got := collector.gauges(t, metric); !maps.Equal(got, want) {
					t.Errorf("exported %s = %v, want %v", metric, got, want)
				}
			}
		})
	}
}

func TestTheDelayOfAnEventFoundInTheStoreIsNotMeasured(t *testing.T) {
	collector := collectOutsideTheBubble(t)

	synctest.Test(t, func(t *testing.T) {
		stage := newStage(t)
		id := stage.create(t, atSecond(0), scored(1, domain.SideAway))
		watch(t, stage.server, id, "").expect(t, "SNAPSHOT 0-0")
		stage.let(0)

		viewer := watch(t, stage.server, id, "?after=1")
		viewer.expect(t, "SNAPSHOT 0-0")
		stage.events.LoseAnswers()
		stage.let(time.Second)
		stage.let(gapDelay)
		viewer.expect(t, "EVENT 2 0-1")

		if err := stage.service.Shutdown(context.WithoutCancel(t.Context())); err != nil {
			t.Fatalf("shutdown: %v", err)
		}
	})

	if count, sum := collector.deliveryDelay(t); count > 1 || sum != 0 {
		t.Errorf("exported %d deliveries that took %v s, want none of the event 2", count, sum)
	}
}

func collectOutsideTheBubble(t *testing.T) *otlpCollector {
	t.Helper()

	collector := &otlpCollector{}
	receiver := httptest.NewUnstartedServer(collector)
	receiver.Config.SetKeepAlivesEnabled(false)
	receiver.Start()
	t.Cleanup(receiver.Close)
	t.Setenv("OTEL_EXPORTER_OTLP_ENDPOINT", receiver.URL)

	return collector
}

const (
	firstReplay  domain.ReplayID = "00000000-0000-4000-8000-000000000001"
	secondReplay domain.ReplayID = "00000000-0000-4000-8000-000000000002"
)

func (s *stage) completeRetaining(t *testing.T, goals int) domain.ReplayID {
	t.Helper()

	id := s.create(t, append([]testsupport.EventTime{atSecond(0)}, slices.Repeat([]testsupport.EventTime{scored(1, domain.SideAway)}, goals)...)...)
	viewer := watch(t, s.server, id, "")
	s.let(0)
	viewer.expect(t, "EVENT 1 0-0")
	s.events.FailWith(domain.DependencyUnavailable(errNotAsked))
	s.let(time.Second)
	viewer.expect(t, "STATE COMPLETED")

	return id
}

func periodEnd(replay domain.ReplayID, index int) domain.MatchEvent {
	event := quiet(index)
	event.Replay = replay

	return event
}

func lateGoal(replay domain.ReplayID, index int) domain.MatchEvent {
	event := goal(index, 1, domain.SideAway)
	event.Replay = replay

	return event
}

func resultOf(home, away int) *domain.MatchResult {
	return &domain.MatchResult{RegularTime: domain.Goals{Home: home, Away: away}}
}

func (s *stage) expectChecks(t *testing.T, want ...string) {
	t.Helper()

	var got []string

	for raw := range strings.Lines(s.log.String()) {
		var line struct{ Level, Message, Match, Scoreboard, Result string }
		if err := json.Unmarshal([]byte(raw), &line); err != nil || line.Scoreboard == "" {
			continue
		}

		if line.Match != string(linkedMatch) {
			t.Errorf("checked the Match %q, want %q", line.Match, linkedMatch)
		}

		got = append(got, fmt.Sprintf("%s %s, want %s", line.Level, line.Scoreboard, line.Result))
	}

	if !slices.Equal(got, want) {
		t.Errorf("the log has the checks %q, want %q", got, want)
	}
}

func (c *otlpCollector) gauges(t *testing.T, name string) map[string]int64 {
	t.Helper()

	values := map[string]int64{}

	for _, metric := range c.metrics(t, name) {
		for _, point := range metric.GetGauge().GetDataPoints() {
			key := ""
			for _, attribute := range point.GetAttributes() {
				key += attribute.GetKey() + "=" + attribute.GetValue().GetStringValue()
			}

			values[key] = point.GetAsInt()
		}
	}

	return values
}
