// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package main_test

import (
	"context"
	"errors"
	"fmt"
	"io"
	"maps"
	"net/http"
	"testing"
	"time"

	"github.com/testcontainers/testcontainers-go"
	tccassandra "github.com/testcontainers/testcontainers-go/modules/cassandra"
	"github.com/testcontainers/testcontainers-go/network"
	"github.com/twmb/franz-go/pkg/kadm"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

func TestTheMaintainerReturnsTheDeadLettersAndTheServiceStopsDuringACommand(t *testing.T) {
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

	management, err := service.PortEndpoint(t.Context(), managementPort, "http")
	if err != nil {
		t.Fatalf("resolve the management endpoint: %v", err)
	}

	expect(t, endpoint+"/readyz", http.StatusOK, "")

	const replay domain.ReplayID = "8c2d3e4f-5061-4728-93a4-b5c6d7e8f90a"

	keepReplay(t, database, replay)

	events := []domain.MatchEvent{periodStart(replay, 1), goal(replay, 2)}
	publisher := publisherTo(t, address)

	publish(t, publisher, events[0])
	expectEvents(t, endpoint, replay, events[:1])

	nodetool(t, database, "disablebinary")
	publish(t, publisher, events[1])
	awaitDeadLetter(t, address)
	nodetool(t, database, "enablebinary")

	expect(t, endpoint+"/readyz", http.StatusOK, "")
	expectEvents(t, endpoint, replay, events[:1])

	expectReprocessing(t, management, "", `{"republished":1,"alreadyStored":0,"expired":0,"unreadable":0}`)
	expectEvents(t, endpoint, replay, events)
	expect(t, endpoint+"/replays/"+string(replay)+"/scoreboard?index=2", http.StatusOK, `{"index":2,"home":1,"away":0}`)
	expectReprocessing(t, management, "?replay="+string(replay), `{"republished":0,"alreadyStored":1,"expired":0,"unreadable":0}`)

	pause(t, broker)

	answers := make(chan int, 2)

	for range cap(answers) {
		go func() {
			status, _, _ := reprocess(context.WithoutCancel(t.Context()), management, "")
			answers <- status
		}()
	}

	if status := <-answers; status != http.StatusConflict {
		t.Fatalf("the first of two commands to answer is %d, want %d while the other one runs", status, http.StatusConflict)
	}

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

	if status := <-answers; status != http.StatusServiceUnavailable {
		t.Errorf("the command interrupted by the stop = %d, want %d", status, http.StatusServiceUnavailable)
	}
}

func keepReplay(t *testing.T, database *tccassandra.CassandraContainer, replay domain.ReplayID) {
	t.Helper()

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
}

func awaitDeadLetter(t *testing.T, address string) {
	t.Helper()

	admin := kadm.NewClient(clientOf(t, address))

	testsupport.Eventually(t, retriesDeadline, func(ctx context.Context) error {
		ends, err := admin.ListEndOffsets(ctx, deadLettersTopic)
		if err := errors.Join(err, ends.Error()); err != nil {
			return err
		}

		count := int64(0)

		ends.Each(func(end kadm.ListedOffset) { count += end.Offset })

		if count != 1 {
			return fmt.Errorf("the dead letters have %d messages, want 1", count)
		}

		return nil
	})
}

func expectReprocessing(t *testing.T, management, query, want string) {
	t.Helper()

	if status, answer, err := reprocess(t.Context(), management, query); err != nil || status != http.StatusOK || answer != want {
		t.Errorf("the command %q = %d %s, %v, want %s", query, status, answer, err, want)
	}
}

func reprocess(ctx context.Context, management, query string) (int, string, error) {
	request, err := http.NewRequestWithContext(ctx, http.MethodPost, management+"/dead-letters/reprocessing"+query, nil)
	if err != nil {
		return 0, "", err
	}

	request.Host = "127.0.0.1:8081"

	response, err := http.DefaultClient.Do(request)
	if err != nil {
		return 0, "", err
	}

	defer func() { _ = response.Body.Close() }()

	answer, err := io.ReadAll(response.Body)

	return response.StatusCode, string(answer), err
}
