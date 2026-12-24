// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package main_test

import (
	"context"
	"encoding/json/v2"
	"errors"
	"fmt"
	"maps"
	"net/http"
	"slices"
	"strings"
	"testing"
	"time"

	"github.com/moby/moby/client"
	"github.com/testcontainers/testcontainers-go"
	"github.com/testcontainers/testcontainers-go/network"
	"github.com/twmb/franz-go/pkg/kadm"
	"github.com/twmb/franz-go/pkg/kgo"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/kafka"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const (
	firstRetryTopic  = "live.match.events.retry-1s"
	deadLettersTopic = "live.match.events.dead-letters"

	publishTimeout   = 5 * time.Second
	longestOutage    = time.Minute
	retriesDeadline  = 2 * time.Minute
	shutdownDeadline = 10 * time.Second
)

func TestNoEventIsLostWhileCassandraIsOutAndTheServiceStopsWithEverythingOut(t *testing.T) {
	t.Parallel()

	private, err := network.New(t.Context())
	testcontainers.CleanupNetwork(t, private)

	if err != nil {
		t.Fatalf("create network: %v", err)
	}

	database := startCassandra(t, private.Name)
	address, broker := startKafka(t, private.Name)
	service := runService(t, private.Name, buildLinuxBinary(t, false), maps.Clone(settings))

	endpoint, err := service.PortEndpoint(t.Context(), httpPort, "http")
	if err != nil {
		t.Fatalf("resolve endpoint: %v", err)
	}

	expect(t, endpoint+"/readyz", http.StatusOK, "")

	const replay domain.ReplayID = "7b1c2d3e-4f50-4617-8293-a4b5c6d7e8f9"

	kept := domain.Replay{
		ID: replay, Match: linkedMatch, State: domain.ReplayCompleted, Speed: 1, ExpiresAt: time.Now().Add(time.Hour),
		Reading: domain.MatchReading{
			Versions:   domain.MatchVersions{Events: domain.RawRecordVersion{RawRecord: linkedMatch, Version: 1}},
			References: domain.MatchReferences{HomeTeam: "1", AwayTeam: "2"},
		},
	}
	if err := replayStore(t, database).Create(t.Context(), kept); err != nil {
		t.Fatal(testsupport.WithCause(err))
	}

	events := []domain.MatchEvent{periodStart(replay, 1), goal(replay, 2), periodStart(replay, 3), periodStart(replay, 4), periodStart(replay, 5)}
	publisher := publisherTo(t, address)

	publish(t, publisher, events[0])
	expectEvents(t, endpoint, replay, events[:1])

	nodetool(t, database, "disablebinary")

	outSince := time.Now()

	publish(t, publisher, events[1])
	publishMalformed(t, address, replay)
	publish(t, publisher, events[2])

	awaitRecord(t, address, firstRetryTopic, 1)

	malformed := awaitRecord(t, address, deadLettersTopic, 1)
	if cause := headerOf(malformed, "failure-cause"); string(malformed.Value) != "{}" || cause != "outside-schema" {
		t.Errorf("the dead letters have %s because of %q, want {} because of outside-schema", malformed.Value, cause)
	}

	nodetool(t, database, "enablebinary")

	if out := time.Since(outSince); out > longestOutage {
		t.Fatalf("Cassandra was out for %v, too close to the end of the retries", out)
	}

	publish(t, publisher, events[3])
	publish(t, publisher, events[4])

	expectEvents(t, endpoint, replay, events)
	expect(t, endpoint+"/replays/"+string(replay)+"/scoreboard?index=5", http.StatusOK, `{"index":5,"home":1,"away":0}`)

	if count := countRecords(t, address, deadLettersTopic); count != 1 {
		t.Errorf("the dead letters have %d messages, want only the malformed one", count)
	}

	waiting := countRecords(t, address, firstRetryTopic)

	nodetool(t, database, "disablebinary")
	publish(t, publisher, periodStart(replay, 6))
	awaitRecord(t, address, firstRetryTopic, waiting+1)
	pause(t, broker)

	grace := shutdownDeadline
	if err := service.Stop(t.Context(), &grace); err != nil {
		t.Fatalf("stop the service: %v", err)
	}

	state, err := service.State(t.Context())
	if err != nil {
		t.Fatal(err)
	}

	if state.ExitCode != 0 {
		t.Errorf("the service exited with %d, want 0 within %v", state.ExitCode, shutdownDeadline)
	}
}

func periodStart(replay domain.ReplayID, index int) domain.MatchEvent {
	return domain.MatchEvent{Replay: replay, Index: index, TotalEvents: 6, Period: 1, Type: domain.EventPeriodStart, Team: domain.SideHome}
}

func goal(replay domain.ReplayID, index int) domain.MatchEvent {
	event := periodStart(replay, index)
	event.Type = domain.EventShot
	event.Player = &domain.Player{Name: "Jana Jardim"}
	event.Location, event.EndLocation = &domain.Location{X: 108, Y: 40}, &domain.Location{X: 120, Y: 41}
	event.Shot = &domain.Shot{Type: domain.ShotTypeOpenPlay, Outcome: domain.ShotGoal, Technique: domain.ShotTechniqueNormal, BodyPart: domain.BodyPartHead}

	return event
}

func publisherTo(t *testing.T, address string) *kafka.Publisher {
	t.Helper()

	publisher, err := kafka.NewPublisher(address)
	if err != nil {
		t.Fatal(err)
	}

	t.Cleanup(publisher.Close)

	return publisher
}

func publish(t *testing.T, publisher *kafka.Publisher, event domain.MatchEvent) {
	t.Helper()

	testsupport.Eventually(t, replayDeadline, func(ctx context.Context) error {
		ctx, cancel := context.WithTimeout(ctx, publishTimeout)
		defer cancel()

		if err := publisher.Publish(ctx, event); err != nil {
			return testsupport.WithCause(err)
		}

		return nil
	})
}

func publishMalformed(t *testing.T, address string, replay domain.ReplayID) {
	t.Helper()

	producer := clientOf(t, address)
	if err := producer.ProduceSync(t.Context(), &kgo.Record{Topic: eventsTopic, Key: []byte(replay), Value: []byte("{}")}).FirstErr(); err != nil {
		t.Fatal(err)
	}
}

func expectEvents(t *testing.T, endpoint string, replay domain.ReplayID, events []domain.MatchEvent) {
	t.Helper()

	items := make([]string, 0, len(events))

	for _, event := range events {
		item, err := json.Marshal(event)
		if err != nil {
			t.Fatal(err)
		}

		items = append(items, string(item))
	}

	want := `{"items":[` + strings.Join(items, ",") + `]}`

	testsupport.Eventually(t, retriesDeadline, func(context.Context) error {
		status, body, err := get(t, endpoint+"/replays/"+string(replay)+"/events")
		if err != nil {
			return err
		}

		if status != http.StatusOK || strings.TrimSpace(body) != want {
			return fmt.Errorf("GET /events = %d %s, want %s", status, body, want)
		}

		return nil
	})
}

func awaitRecord(t *testing.T, address, topic string, count int) *kgo.Record {
	t.Helper()

	reader := clientOf(t, address, kgo.ConsumeTopics(topic), kgo.ConsumeResetOffset(kgo.NewOffset().AtStart()), kgo.MetadataMinAge(time.Second))

	ctx, cancel := context.WithTimeout(t.Context(), replayDeadline)
	defer cancel()

	var records []*kgo.Record

	for len(records) < count {
		records = append(records, reader.PollFetches(ctx).Records()...)

		if ctx.Err() != nil {
			t.Fatalf("%s has %d messages, want %d", topic, len(records), count)
		}
	}

	return records[count-1]
}

func countRecords(t *testing.T, address, topic string) int {
	t.Helper()

	ends, err := kadm.NewClient(clientOf(t, address)).ListEndOffsets(t.Context(), topic)
	if err := errors.Join(err, ends.Error()); err != nil {
		t.Fatalf("list the end offsets of %s: %v", topic, err)
	}

	count := 0

	ends.Each(func(end kadm.ListedOffset) { count += int(end.Offset) })

	return count
}

func clientOf(t *testing.T, address string, options ...kgo.Opt) *kgo.Client {
	t.Helper()

	connected, err := kgo.NewClient(append(options, kgo.SeedBrokers(address))...)
	if err != nil {
		t.Fatal(err)
	}

	t.Cleanup(connected.Close)

	return connected
}

func headerOf(record *kgo.Record, name string) string {
	position := slices.IndexFunc(record.Headers, func(header kgo.RecordHeader) bool { return header.Key == name })
	if position < 0 {
		return ""
	}

	return string(record.Headers[position].Value)
}

func pause(t *testing.T, running testcontainers.Container) {
	t.Helper()

	docker, err := testcontainers.NewDockerClientWithOpts(t.Context())
	if err != nil {
		t.Fatalf("docker client: %v", err)
	}

	defer func() { _ = docker.Close() }()

	if _, err := docker.ContainerPause(t.Context(), running.GetContainerID(), client.ContainerPauseOptions{}); err != nil {
		t.Fatalf("pause: %v", err)
	}
}
