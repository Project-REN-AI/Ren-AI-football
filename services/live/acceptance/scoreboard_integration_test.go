// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package acceptance_test

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"net/http"
	"slices"
	"time"

	"github.com/cucumber/godog"
	"github.com/twmb/franz-go/pkg/kgo"
)

const (
	ownGoalMatch  = "3d209e74-5c8f-413a-9e46-9f70a12c3d01"
	shootoutMatch = "3d209e74-5c8f-413a-9e46-9f70a12c3d02"

	eventsTopic    = "live.match.events"
	replayDeadline = time.Minute
	pollInterval   = 100 * time.Millisecond
)

var goalIndexesOfOwnGoalMatch = []int{3, 4, 5, 6}

type goals struct {
	Home int `json:"home"`
	Away int `json:"away"`
}

type scoreboard struct {
	goals

	Index           int    `json:"index"`
	PenaltyShootout *goals `json:"penaltyShootout"`
}

func (s *replayScenario) registerScoreboardSteps(sc *godog.ScenarioContext) {
	sc.Step(`^a Match that ends 2-1 with an own goal of the away Team$`, func() { s.match = ownGoalMatch })
	sc.Step(`^a Match that ends 1-1 and 3-2 in the Penalty Shootout$`, func() { s.match = shootoutMatch })
	sc.Step(`^every goal is delivered again before the last event$`, s.deliverGoalsAgain)
	sc.Step(`^the Replay reaches the last event$`, s.reachLastEvent)
	sc.Step(`^the Scoreboard at the last event is (\d+)-(\d+)$`, func(ctx context.Context, home, away int) error {
		return s.expectScoreboard(ctx, s.created.TotalEvents, goals{home, away})
	})
	sc.Step(`^the Scoreboard at the event (\d+) is (\d+)-(\d+)$`, func(ctx context.Context, index, home, away int) error {
		return s.expectScoreboard(ctx, index, goals{home, away})
	})
	sc.Step(`^the Penalty Shootout at the last event is (\d+)-(\d+)$`, s.expectShootout)
	sc.Step(`^the Scoreboard at the event (\d+) has no Penalty Shootout$`, s.expectNoShootout)
	sc.Step(`^the Replay has each event once$`, s.expectEachEventOnce)
}

func (s *replayScenario) deliverGoalsAgain(ctx context.Context) error {
	if err := s.expectCreated(); err != nil {
		return err
	}

	last := goalIndexesOfOwnGoalMatch[len(goalIndexesOfOwnGoalMatch)-1]
	if err := s.awaitStored(ctx, last); err != nil {
		return err
	}

	client, err := kgo.NewClient(kgo.SeedBrokers(s.broker), kgo.ConsumeTopics(eventsTopic), kgo.ConsumeResetOffset(kgo.NewOffset().AtStart()))
	if err != nil {
		return err
	}
	defer client.Close()

	delivered, err := s.goalMessages(ctx, client)
	if err != nil {
		return err
	}

	if err := client.ProduceSync(ctx, delivered...).FirstErr(); err != nil {
		return fmt.Errorf("deliver the goals again: %w", err)
	}

	stored, err := s.storedIndexes(ctx)
	if err != nil {
		return err
	}

	if slices.Contains(stored, s.created.TotalEvents) {
		return errors.New("the last event came before the goals were delivered again")
	}

	return nil
}

func (s *replayScenario) goalMessages(ctx context.Context, client *kgo.Client) ([]*kgo.Record, error) {
	ctx, cancel := context.WithTimeout(ctx, replayDeadline)
	defer cancel()

	var messages []*kgo.Record

	for len(messages) < len(goalIndexesOfOwnGoalMatch) {
		fetched := client.PollFetches(ctx)
		if ctx.Err() != nil {
			return nil, fmt.Errorf("the topic has %d goals of the Replay, want %d: %w", len(messages), len(goalIndexesOfOwnGoalMatch), ctx.Err())
		}

		for _, record := range fetched.Records() {
			var event struct {
				Index int `json:"index"`
			}
			if string(record.Key) != s.created.ID {
				continue
			}

			if err := json.Unmarshal(record.Value, &event); err != nil {
				return nil, err
			}

			if slices.Contains(goalIndexesOfOwnGoalMatch, event.Index) {
				messages = append(messages, &kgo.Record{Topic: eventsTopic, Key: record.Key, Value: record.Value, Headers: record.Headers})
			}
		}
	}

	return messages, nil
}

func (s *replayScenario) reachLastEvent(ctx context.Context) error {
	if s.created.ID == "" {
		if err := s.expectCreated(); err != nil {
			return err
		}
	}

	return s.awaitStored(ctx, s.created.TotalEvents)
}

func (s *replayScenario) awaitStored(ctx context.Context, index int) error {
	ctx, cancel := context.WithTimeout(ctx, replayDeadline)
	defer cancel()

	ticker := time.NewTicker(pollInterval)
	defer ticker.Stop()

	for {
		stored, err := s.storedIndexes(ctx)
		if err == nil && slices.Contains(stored, index) {
			return nil
		}

		select {
		case <-ctx.Done():
			return fmt.Errorf("the Replay has the events %v, want the event %d: %w", stored, index, errors.Join(err, ctx.Err()))
		case <-ticker.C:
		}
	}
}

func (s *replayScenario) storedIndexes(ctx context.Context) ([]int, error) {
	if err := s.send(ctx, http.MethodGet, "/replays/"+s.created.ID+"/events", ""); err != nil {
		return nil, err
	}

	var page struct {
		Items []struct {
			Index int `json:"index"`
		} `json:"items"`
	}
	if err := s.decode(http.StatusOK, "application/json", &page); err != nil {
		return nil, err
	}

	indexes := make([]int, 0, len(page.Items))
	for _, item := range page.Items {
		indexes = append(indexes, item.Index)
	}

	return indexes, nil
}

func (s *replayScenario) expectEachEventOnce(ctx context.Context) error {
	stored, err := s.storedIndexes(ctx)
	if err != nil {
		return err
	}

	want := make([]int, s.created.TotalEvents)
	for position := range want {
		want[position] = position + 1
	}

	if !slices.Equal(stored, want) {
		return fmt.Errorf("the Replay has the events %v, want %v", stored, want)
	}

	return nil
}

func (s *replayScenario) scoreboardAt(ctx context.Context, index int) (scoreboard, error) {
	if err := s.send(ctx, http.MethodGet, fmt.Sprintf("/replays/%s/scoreboard?index=%d", s.created.ID, index), ""); err != nil {
		return scoreboard{}, err
	}

	var got scoreboard
	if err := s.decode(http.StatusOK, "application/json", &got); err != nil {
		return scoreboard{}, err
	}

	if got.Index != index {
		return scoreboard{}, fmt.Errorf("read the Scoreboard at the event %d, want the one at %d", got.Index, index)
	}

	return got, nil
}

func (s *replayScenario) expectScoreboard(ctx context.Context, index int, want goals) error {
	got, err := s.scoreboardAt(ctx, index)
	if err != nil {
		return err
	}

	if got.goals != want {
		return fmt.Errorf("the Scoreboard at the event %d is %s, want %d-%d", index, s.answer.body, want.Home, want.Away)
	}

	return nil
}

func (s *replayScenario) expectShootout(ctx context.Context, home, away int) error {
	got, err := s.scoreboardAt(ctx, s.created.TotalEvents)
	if err != nil {
		return err
	}

	if want := (goals{home, away}); got.PenaltyShootout == nil || *got.PenaltyShootout != want {
		return fmt.Errorf("the Scoreboard is %s, want the Penalty Shootout %d-%d", s.answer.body, home, away)
	}

	return nil
}

func (s *replayScenario) expectNoShootout(ctx context.Context, index int) error {
	got, err := s.scoreboardAt(ctx, index)
	if err != nil {
		return err
	}

	if got.PenaltyShootout != nil {
		return fmt.Errorf("the Scoreboard at the event %d is %s, want no Penalty Shootout", index, s.answer.body)
	}

	return nil
}
