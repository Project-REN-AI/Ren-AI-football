// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package acceptance_test

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"net/http"
	"strconv"
	"time"

	"github.com/cucumber/godog"
	"github.com/twmb/franz-go/pkg/kgo"
)

const (
	deadLettersTopic = "live.match.events.dead-letters"
	expiredReplay    = "4e5f6a7b-8c9d-4e0f-a1b2-c3d4e5f6a7b8"

	managementHost = "localhost:8081"
)

type reprocessing struct {
	Republished   int `json:"republished"`
	AlreadyStored int `json:"alreadyStored"`
	Expired       int `json:"expired"`
	Unreadable    int `json:"unreadable"`
}

func (s *replayScenario) registerReprocessingSteps(sc *godog.ScenarioContext) {
	var before, last reprocessing

	reprocess := func(ctx context.Context, query string) error {
		before = last
		last = reprocessing{}

		if err := s.sendTo(ctx, target{baseURL: s.managementURL, host: managementHost}, http.MethodPost, "/dead-letters/reprocessing"+query, ""); err != nil {
			return err
		}

		return s.decode(http.StatusOK, "application/json", &last)
	}
	expect := func(got, want int, what string) error {
		if got != want {
			return fmt.Errorf("%d %s, want %d: %+v after %+v", got, what, want, last, before)
		}

		return nil
	}

	sc.Step(`^every event of the Replay went twice to the dead letters$`, s.giveUpEveryEventTwice)
	sc.Step(`^the maintainer reprocesses the dead letters of the Replay$`, func(ctx context.Context) error {
		return reprocess(ctx, "?replay="+s.created.ID)
	})
	sc.Step(`^the maintainer reprocesses all the dead letters$`, func(ctx context.Context) error { return reprocess(ctx, "") })
	sc.Step(`^every event of the Replay is republished$`, func() error {
		if want := (reprocessing{Republished: s.created.TotalEvents}); last != want {
			return fmt.Errorf("the command answered %+v, want %+v", last, want)
		}

		return nil
	})
	sc.Step(`^every event of the Replay was already stored$`, func() error {
		if want := (reprocessing{AlreadyStored: s.created.TotalEvents}); last != want {
			return fmt.Errorf("the command answered %+v, want %+v", last, want)
		}

		return nil
	})
	sc.Step(`^the Replay gets each event back once$`, func(ctx context.Context) error { return poll(ctx, s.expectEachEventOnce) })
	sc.Step(`^an event of a Replay that no longer exists goes to the dead letters$`, func(ctx context.Context) error {
		return s.sendToDeadLetters(ctx, deadLetter(expiredReplay, "1", []byte("{}")))
	})
	sc.Step(`^a message without a Replay goes to the dead letters$`, func(ctx context.Context) error {
		return s.sendToDeadLetters(ctx, deadLetter("", "", []byte("{}")))
	})
	sc.Step(`^(\d+) more event is counted as expired$`, func(more int) error {
		return expect(last.Expired-before.Expired, more, "more events counted as expired")
	})
	sc.Step(`^(\d+) more message is counted as unreadable$`, func(more int) error {
		return expect(last.Unreadable-before.Unreadable, more, "more messages counted as unreadable")
	})
}

func (s *replayScenario) giveUpEveryEventTwice(ctx context.Context) error {
	if err := s.readCreated(); err != nil {
		return err
	}

	watched := &replayScenario{endpoints: s.endpoints, match: s.match}
	defer watched.stopWatching()

	if err := errors.Join(watched.askForReplay(ctx), watched.expectCreated()); err != nil {
		return err
	}

	if err := watched.reachLastEvent(ctx); err != nil {
		return err
	}

	published, err := watched.publishedEvents(ctx)
	if err != nil {
		return err
	}

	var givenUp []*kgo.Record

	for index := 1; index <= s.created.TotalEvents; index++ {
		value := bytes.ReplaceAll(published[index], []byte(watched.created.ID), []byte(s.created.ID))
		givenUp = append(givenUp, deadLetter(s.created.ID, strconv.Itoa(index), value), deadLetter(s.created.ID, strconv.Itoa(index), value))
	}

	return s.sendToDeadLetters(ctx, givenUp...)
}

func (s *replayScenario) publishedEvents(ctx context.Context) (map[int][]byte, error) {
	ctx, cancel := context.WithTimeout(ctx, replayDeadline)
	defer cancel()

	client, err := kgo.NewClient(kgo.SeedBrokers(s.broker), kgo.ConsumeTopics(eventsTopic), kgo.ConsumeResetOffset(kgo.NewOffset().AtStart()))
	if err != nil {
		return nil, err
	}
	defer client.Close()

	published := map[int][]byte{}

	for len(published) < s.created.TotalEvents {
		fetched := client.PollFetches(ctx)
		if ctx.Err() != nil {
			return nil, fmt.Errorf("the topic has %d events of the Replay, want %d: %w", len(published), s.created.TotalEvents, ctx.Err())
		}

		for _, record := range fetched.Records() {
			if string(record.Key) != s.created.ID {
				continue
			}

			var event struct {
				Index int `json:"index"`
			}
			if err := json.Unmarshal(record.Value, &event); err != nil {
				return nil, err
			}

			published[event.Index] = record.Value
		}
	}

	return published, nil
}

func (s *replayScenario) sendToDeadLetters(ctx context.Context, messages ...*kgo.Record) error {
	client, err := kgo.NewClient(kgo.SeedBrokers(s.broker), kgo.AllowAutoTopicCreation())
	if err != nil {
		return err
	}
	defer client.Close()

	if err := client.ProduceSync(ctx, messages...).FirstErr(); err != nil {
		return fmt.Errorf("send to the dead letters: %w", err)
	}

	return nil
}

func deadLetter(replayID, index string, value []byte) *kgo.Record {
	headers := map[string]string{
		"failure-cause": "dependency-unavailable",
		"attempts":      "4",
		"published-at":  strconv.FormatInt(time.Now().Add(-time.Minute).UnixMilli(), 10),
	}
	if index != "" {
		headers["index"] = index
	}

	message := &kgo.Record{Topic: deadLettersTopic, Key: []byte(replayID), Value: value}
	for name, content := range headers {
		message.Headers = append(message.Headers, kgo.RecordHeader{Key: name, Value: []byte(content)})
	}

	return message
}
