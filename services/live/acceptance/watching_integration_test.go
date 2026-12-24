// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package acceptance_test

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"net"
	"net/http"
	"net/url"
	"slices"
	"sync"
	"time"

	"github.com/cucumber/godog"
	"golang.org/x/net/websocket"
)

const (
	snapshotMessage = "SNAPSHOT"
	eventMessage    = "EVENT"
	stateMessage    = "STATE"
)

var errNotWatching = errors.New("nobody is watching the Replay")

type message struct {
	Type  string `json:"type"`
	State string `json:"state"`
	Event struct {
		Index int `json:"index"`
	} `json:"event"`
	Scoreboard *goals `json:"scoreboard"`
}

func (s *replayScenario) registerWatchingSteps(sc *godog.ScenarioContext) {
	sc.After(func(ctx context.Context, _ *godog.Scenario, _ error) (context.Context, error) {
		s.stopWatching()

		return ctx, nil
	})
	sc.Step(`^the viewer watches the Replay$`, s.watch)
	sc.Step(`^the viewer leaves after the event (\d+)$`, s.leaveAfter)
	sc.Step(`^the viewer first receives the state of the Replay and its Scoreboard$`, s.expectSnapshotFirst)
	sc.Step(`^the viewer receives every event of the Match$`, s.expectEveryEventReceived)
	sc.Step(`^the Scoreboard received with the event (\d+) is (\d+)-(\d+)$`, func(ctx context.Context, index, home, away int) error {
		return s.expectReceivedScoreboard(ctx, index, goals{home, away})
	})
	sc.Step(`^the Scoreboard received with the last event is (\d+)-(\d+)$`, func(ctx context.Context, home, away int) error {
		return s.expectReceivedScoreboard(ctx, s.created.TotalEvents, goals{home, away})
	})
	sc.Step(`^the viewer is told that the Replay is "([^"]*)"$`, s.expectToldState)
	sc.Step(`^the Replay becomes "([^"]*)"$`, s.expectState)
	sc.Step(`^the Replay still has the event (\d+)$`, s.expectStored)
}

func (s *replayScenario) streamPath() string {
	return "/replays/" + s.created.ID + "/stream"
}

func (s *replayScenario) watch(ctx context.Context) error {
	if s.viewer != nil {
		return nil
	}

	if err := s.readCreated(); err != nil {
		return err
	}

	joined, err := joinReplay(ctx, s.baseURL, s.streamPath())
	if err != nil {
		return fmt.Errorf("watch the Replay: %w", err)
	}

	s.viewer = joined

	return nil
}

func (s *replayScenario) watchIfOffered(ctx context.Context) error {
	if err := s.readCreated(); err != nil {
		return err
	}

	if err := s.send(ctx, http.MethodGet, s.streamPath(), ""); err != nil {
		return err
	}

	if s.expectProblem(http.StatusNotFound, "common.not-found") == nil {
		return nil
	}

	return s.watch(ctx)
}

func (s *replayScenario) stopWatching() {
	if s.viewer != nil {
		s.viewer.leave()
		s.viewer = nil
	}
}

func (s *replayScenario) leaveAfter(ctx context.Context, index int) error {
	if _, err := s.awaitMessage(ctx, eventWith(index)); err != nil {
		return err
	}

	s.stopWatching()

	return nil
}

func (s *replayScenario) expectSnapshotFirst(ctx context.Context) error {
	first, err := s.awaitMessage(ctx, func(message) bool { return true })
	if err != nil {
		return err
	}

	if first.Type != snapshotMessage || first.State == "" || first.Scoreboard == nil {
		return fmt.Errorf("the first message is %+v, want a %s with the state and the Scoreboard", first, snapshotMessage)
	}

	return nil
}

func (s *replayScenario) expectEveryEventReceived(ctx context.Context) error {
	for index := 1; index <= s.created.TotalEvents; index++ {
		if _, err := s.awaitMessage(ctx, eventWith(index)); err != nil {
			return err
		}
	}

	return nil
}

func (s *replayScenario) expectReceivedScoreboard(ctx context.Context, index int, want goals) error {
	received, err := s.awaitMessage(ctx, eventWith(index))
	if err != nil {
		return err
	}

	if received.Scoreboard == nil || *received.Scoreboard != want {
		return fmt.Errorf("the Scoreboard received with the event %d is %+v, want %+v", index, received.Scoreboard, want)
	}

	return nil
}

func (s *replayScenario) expectToldState(ctx context.Context, state string) error {
	_, err := s.awaitMessage(ctx, func(received message) bool { return received.Type == stateMessage && received.State == state })

	return err
}

func (s *replayScenario) expectState(ctx context.Context, state string) error {
	return poll(ctx, func(ctx context.Context) error {
		if err := s.send(ctx, http.MethodGet, "/replays/"+s.created.ID, ""); err != nil {
			return err
		}

		var read replay
		if err := s.decode(http.StatusOK, "application/json", &read); err != nil {
			return err
		}

		if read.State != state {
			return fmt.Errorf("the Replay is %s, want %s", read.State, state)
		}

		return nil
	})
}

func (s *replayScenario) expectStored(ctx context.Context, index int) error {
	stored, err := s.storedIndexes(ctx)
	if err != nil {
		return err
	}

	if !slices.Contains(stored, index) {
		return fmt.Errorf("the Replay has the events %v, want the event %d among them", stored, index)
	}

	return nil
}

func (s *replayScenario) awaitMessage(ctx context.Context, wanted func(message) bool) (message, error) {
	if s.viewer == nil {
		return message{}, errNotWatching
	}

	var found message

	err := poll(ctx, func(context.Context) error {
		received, ended := s.viewer.seen()

		position := slices.IndexFunc(received, wanted)
		if position < 0 {
			return errors.Join(fmt.Errorf("no such message among %+v", received), ended)
		}

		found = received[position]

		return nil
	})

	return found, err
}

func eventWith(index int) func(message) bool {
	return func(received message) bool { return received.Type == eventMessage && received.Event.Index == index }
}

func poll(ctx context.Context, attempt func(ctx context.Context) error) error {
	ctx, cancel := context.WithTimeout(ctx, replayDeadline)
	defer cancel()

	ticker := time.NewTicker(pollInterval)
	defer ticker.Stop()

	for {
		err := attempt(ctx)
		if err == nil {
			return nil
		}

		select {
		case <-ctx.Done():
			return errors.Join(err, ctx.Err())
		case <-ticker.C:
		}
	}
}

type viewer struct {
	connection *websocket.Conn
	done       chan struct{}

	mu       sync.Mutex
	received []message
	ended    error
}

func joinReplay(ctx context.Context, baseURL, path string) (*viewer, error) {
	service, err := url.Parse(baseURL)
	if err != nil {
		return nil, err
	}

	config, err := websocket.NewConfig("ws://"+publicHost+path, webOrigin)
	if err != nil {
		return nil, err
	}

	ctx, cancel := context.WithTimeout(ctx, replayDeadline)
	defer cancel()

	network, err := new(net.Dialer).DialContext(ctx, "tcp", service.Host)
	if err != nil {
		return nil, err
	}

	deadline, _ := ctx.Deadline()
	if err := network.SetDeadline(deadline); err != nil {
		return nil, errors.Join(err, network.Close())
	}

	connection, err := websocket.NewClient(config, network)
	if err != nil {
		return nil, errors.Join(err, network.Close())
	}

	if err := network.SetDeadline(time.Time{}); err != nil {
		return nil, errors.Join(err, network.Close())
	}

	joined := &viewer{connection: connection, done: make(chan struct{})}
	go joined.receive()

	return joined, nil
}

func (v *viewer) receive() {
	defer close(v.done)

	for {
		var (
			content  []byte
			received message
		)

		err := websocket.Message.Receive(v.connection, &content)
		if err == nil {
			err = json.Unmarshal(content, &received)
		}

		v.mu.Lock()
		if err == nil {
			v.received = append(v.received, received)
		} else {
			v.ended = fmt.Errorf("the viewer receives no more: %w", err)
		}
		v.mu.Unlock()

		if err != nil {
			return
		}
	}
}

func (v *viewer) seen() ([]message, error) {
	v.mu.Lock()
	defer v.mu.Unlock()

	return slices.Clone(v.received), v.ended
}

func (v *viewer) leave() {
	_ = v.connection.Close()
	<-v.done
}
