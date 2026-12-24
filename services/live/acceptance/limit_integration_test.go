// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package acceptance_test

import (
	"context"
	"errors"
	"fmt"
	"net/http"

	"github.com/cucumber/godog"
)

const (
	pauseCommand = "pause"
	endCommand   = "end"
)

func (s *replayScenario) registerLimitSteps(sc *godog.ScenarioContext) {
	var paused []*replayScenario

	sc.After(func(ctx context.Context, _ *godog.Scenario, _ error) (context.Context, error) {
		var failures []error

		for _, viewer := range paused {
			failures = append(failures, viewer.command(ctx, endCommand))
			viewer.stopWatching()
		}

		return ctx, errors.Join(failures...)
	})
	sc.Step(`^(\d+) viewers who paused their own Replay of the Match$`, func(ctx context.Context, count int) error {
		for range count {
			viewer := &replayScenario{endpoints: s.endpoints, match: s.match}
			if err := viewer.pauseOwnReplay(ctx); err != nil {
				viewer.stopWatching()

				return fmt.Errorf("after %d paused Replays: %w", len(paused), err)
			}

			paused = append(paused, viewer)
		}

		return nil
	})
	sc.Step(`^one of the \d+ viewers ends their Replay$`, func(ctx context.Context) error {
		first := paused[0]
		if err := first.command(ctx, endCommand); err != nil {
			return err
		}

		first.stopWatching()
		paused = paused[1:]

		return nil
	})
}

func (s *replayScenario) pauseOwnReplay(ctx context.Context) error {
	if err := poll(ctx, func(ctx context.Context) error {
		return errors.Join(s.askForReplay(ctx), s.expectCreated())
	}); err != nil {
		return err
	}

	if err := s.watch(ctx); err != nil {
		return err
	}

	return s.command(ctx, pauseCommand)
}

func (s *replayScenario) command(ctx context.Context, name string) error {
	if err := s.send(ctx, http.MethodPost, "/replays/"+s.created.ID+"/"+name, ""); err != nil {
		return err
	}

	var answered replay

	return s.decode(http.StatusOK, "application/json", &answered)
}
