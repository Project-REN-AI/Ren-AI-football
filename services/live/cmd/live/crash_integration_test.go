// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package main_test

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"maps"
	"net"
	"net/http"
	"net/netip"
	"os"
	"path/filepath"
	"slices"
	"strconv"
	"strings"
	"testing"
	"time"

	"github.com/coder/websocket"
	"github.com/moby/moby/api/types/container"
	mobynetwork "github.com/moby/moby/api/types/network"
	"github.com/moby/moby/client"
	"github.com/testcontainers/testcontainers-go"
	tccassandra "github.com/testcontainers/testcontainers-go/modules/cassandra"
	"github.com/testcontainers/testcontainers-go/network"
	"github.com/testcontainers/testcontainers-go/wait"
	"github.com/twmb/franz-go/pkg/kgo"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/cassandra"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/clock"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const (
	linkedMatch  = "1b0e7c52-3a6d-4f18-9c24-7d5e8f0a1b2c"
	eventsTopic  = "live.match.events"
	indexHeader  = "index"
	totalEvents  = 8
	beforeTheGap = 3

	kafkaHostPort     = "29092/tcp"
	kafkaStartTimeout = 2 * time.Minute
	replayDeadline    = time.Minute
)

func TestAServiceKilledBetweenTheConfirmationAndThePositionStoresEveryEventOnce(t *testing.T) {
	t.Parallel()

	private, err := network.New(t.Context())
	testcontainers.CleanupNetwork(t, private)

	if err != nil {
		t.Fatalf("create network: %v", err)
	}

	database := startCassandra(t, private.Name)
	broker, _ := startKafka(t, private.Name)
	startCatalogAndIngestion(t, private.Name)

	environment := maps.Clone(settings)
	environment["CATALOG_MANAGEMENT_BASE_URL"] = "http://catalog:8080"
	environment["CATALOG_API_BASE_URL"] = "http://catalog:8080"
	environment["INGESTION_API_BASE_URL"] = "http://ingestion:8080"
	environment["REPLAY_MAX_ACTIVE"] = "1"

	service := runService(t, private.Name, buildLinuxBinary(t, false), environment)
	store := replayStore(t, database)
	id := createReplay(t, service)
	expectNoRoom(t, service)
	watch(t, service, id)

	awaitProgress(t, store, id, domain.ReplayPlaying, beforeTheGap)
	nodetool(t, database, "disablebinary")

	published, _ := awaitMessages(t, broker, beforeTheGap+1)
	kill(t, service)
	nodetool(t, database, "enablebinary")

	awaitProgress(t, store, id, domain.ReplayPlaying, beforeTheGap)

	if want := []int{1, 2, 3, 4}; !slices.Equal(published, want) {
		t.Fatalf("killed with the indexes %v published, want %v", published, want)
	}

	if err := service.Start(t.Context()); err != nil {
		t.Fatalf("start the service again: %v", err)
	}

	awaitProgress(t, store, id, domain.ReplayPaused, beforeTheGap)
	expectNoRoom(t, service)
	watch(t, service, id)

	awaitProgress(t, store, id, domain.ReplayCompleted, totalEvents)

	want := []int{1, 2, 3, 4, 4, 5, 6, 7, 8}
	got, contents := awaitMessages(t, broker, len(want))
	if !slices.Equal(got, want) {
		t.Errorf("the topic has the indexes %v, want %v", got, want)
	}

	expectStored(t, service, id, contents)
	expectLogged(t, service, "scoreboard diverges from the result", linkedMatch, `"scoreboard":"1-0"`, `"result":"0-0"`)
	createReplay(t, service)
}

func expectStored(t *testing.T, service *testcontainers.DockerContainer, id domain.ReplayID, contents map[int][]byte) {
	t.Helper()

	endpoint, err := service.PortEndpoint(t.Context(), httpPort, "http")
	if err != nil {
		t.Fatalf("resolve endpoint: %v", err)
	}

	items := make([]string, 0, len(contents))
	for _, index := range slices.Sorted(maps.Keys(contents)) {
		items = append(items, string(contents[index]))
	}

	path := endpoint + "/replays/" + string(id)
	expect(t, path+"/events", http.StatusOK, `{"items":[`+strings.Join(items, ",")+`]}`)
	expect(t, fmt.Sprintf("%s/scoreboard?index=%d", path, totalEvents), http.StatusOK, fmt.Sprintf(`{"index":%d,"home":1,"away":0}`, totalEvents))
}

func startCassandra(t *testing.T, networkName string) *tccassandra.CassandraContainer {
	t.Helper()

	database, err := tccassandra.Run(t.Context(), testsupport.ComposeImage(t, "cassandra"),
		network.WithNetworkName([]string{cassandraAlias}, networkName))
	testcontainers.CleanupContainer(t, database)

	if err != nil {
		t.Fatalf("start cassandra: %v", err)
	}

	return database
}

func startKafka(t *testing.T, networkName string) (string, testcontainers.Container) {
	t.Helper()

	free, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}

	address := free.Addr().String()
	_, port, _ := net.SplitHostPort(address)

	if err := free.Close(); err != nil {
		t.Fatal(err)
	}

	broker, err := testcontainers.Run(t.Context(), testsupport.ComposeImage(t, "kafka"),
		testcontainers.WithEnv(map[string]string{
			"KAFKA_NODE_ID":                                  "1",
			"KAFKA_PROCESS_ROLES":                            "broker,controller",
			"KAFKA_LISTENERS":                                "PLAINTEXT://:9092,HOST://:29092,CONTROLLER://:9093",
			"KAFKA_ADVERTISED_LISTENERS":                     "PLAINTEXT://" + kafkaAlias + ":9092,HOST://" + address,
			"KAFKA_CONTROLLER_LISTENER_NAMES":                "CONTROLLER",
			"KAFKA_LISTENER_SECURITY_PROTOCOL_MAP":           "CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT,HOST:PLAINTEXT",
			"KAFKA_CONTROLLER_QUORUM_VOTERS":                 "1@localhost:9093",
			"KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR":         "1",
			"KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR": "1",
			"KAFKA_TRANSACTION_STATE_LOG_MIN_ISR":            "1",
			"KAFKA_HEAP_OPTS":                                "-Xms384m -Xmx384m",
		}),
		network.WithNetworkName([]string{kafkaAlias}, networkName),
		testcontainers.WithExposedPorts(kafkaHostPort),
		testcontainers.WithHostConfigModifier(func(config *container.HostConfig) {
			config.PortBindings = mobynetwork.PortMap{
				mobynetwork.MustParsePort(kafkaHostPort): {{HostIP: netip.MustParseAddr("127.0.0.1"), HostPort: port}},
			}
		}),
		testcontainers.WithWaitStrategyAndDeadline(kafkaStartTimeout, wait.ForLog("Kafka Server started")))
	testcontainers.CleanupContainer(t, broker)

	if err != nil {
		t.Fatalf("start kafka: %v", err)
	}

	return address, broker
}

const goallessMatch = `{"request": {"method": "GET", "urlPath": "/matches/` + linkedMatch + `"}, "response": {"jsonBody": {
	"id": "` + linkedMatch + `", "season": "7d4e5f60-7182-4a93-b4c5-d6e7f8091a2b", "startsAt": "2025-08-15T19:00:00Z", "status": "FINISHED",
	"homeTeam": {"id": "3c4d5e6f-7081-4293-a4b5-c6d7e8f90a1b", "name": "Aurora FC"}, "awayTeam": {"id": "4d5e6f70-8192-43a4-b5c6-d7e8f90a1b2c", "name": "Boreal FC"},
	"result": {"regularTime": {"home": 0, "away": 0}}}}}`

func startCatalogAndIngestion(t *testing.T, networkName string) {
	t.Helper()

	stubs := filepath.Join("..", "..", "acceptance", "testdata", "wiremock")

	events, err := os.ReadFile(filepath.Join(stubs, "__files", "events.json"))
	if err != nil {
		t.Fatal(err)
	}

	withAGap := strings.NewReplacer("00:00:02.350", "00:00:10.000", "00:45:00.000", "00:00:11.000").Replace(string(events))

	dependencies, err := testcontainers.Run(t.Context(), testsupport.ComposeImage(t, "wiremock"),
		testcontainers.WithFiles(
			testcontainers.ContainerFile{HostFilePath: stubs, ContainerFilePath: "/home/wiremock", FileMode: 0o755},
			testcontainers.ContainerFile{Reader: strings.NewReader(withAGap), ContainerFilePath: "/home/wiremock/__files/events.json", FileMode: 0o644},
			testcontainers.ContainerFile{Reader: strings.NewReader(goallessMatch), ContainerFilePath: "/home/wiremock/mappings/goalless-match.json", FileMode: 0o644}),
		network.WithNetworkName([]string{"catalog", "ingestion"}, networkName),
		testcontainers.WithExposedPorts(httpPort),
		testcontainers.WithWaitStrategy(wait.ForHTTP("/__admin/mappings").WithPort(httpPort)))
	testcontainers.CleanupContainer(t, dependencies)

	if err != nil {
		t.Fatalf("start wiremock: %v", err)
	}
}

func replayStore(t *testing.T, database *tccassandra.CassandraContainer) *cassandra.ReplayStore {
	t.Helper()

	host, err := database.ConnectionHost(t.Context())
	if err != nil {
		t.Fatalf("resolve cassandra: %v", err)
	}

	session, err := cassandra.NewSession(host)
	if err != nil {
		t.Fatal(err)
	}

	t.Cleanup(session.Close)

	return cassandra.NewReplayStore(session, clock.System{})
}

func createReplay(t *testing.T, service *testcontainers.DockerContainer) domain.ReplayID {
	t.Helper()

	status, id := askForReplay(t, service)
	if status != http.StatusCreated {
		t.Fatalf("POST /replays = %d, want %d", status, http.StatusCreated)
	}

	return id
}

func expectNoRoom(t *testing.T, service *testcontainers.DockerContainer) {
	t.Helper()

	if status, _ := askForReplay(t, service); status != http.StatusTooManyRequests {
		t.Fatalf("POST /replays above the limit = %d, want %d", status, http.StatusTooManyRequests)
	}
}

func askForReplay(t *testing.T, service *testcontainers.DockerContainer) (status int, id domain.ReplayID) {
	t.Helper()

	endpoint, err := service.PortEndpoint(t.Context(), httpPort, "http")
	if err != nil {
		t.Fatalf("resolve endpoint: %v", err)
	}

	expect(t, endpoint+"/readyz", http.StatusOK, "")

	request, err := http.NewRequestWithContext(t.Context(), http.MethodPost, endpoint+"/replays", strings.NewReader(`{"match": "`+linkedMatch+`"}`))
	if err != nil {
		t.Fatal(err)
	}

	request.Host = publicHost
	request.Header.Set("Content-Type", "application/json")

	response, err := http.DefaultClient.Do(request)
	if err != nil {
		t.Fatal(err)
	}

	defer func() { _ = response.Body.Close() }()

	var created struct {
		ID domain.ReplayID `json:"id"`
	}
	if err := json.NewDecoder(response.Body).Decode(&created); err != nil {
		t.Fatalf("POST /replays = %d, %v", response.StatusCode, err)
	}

	return response.StatusCode, created.ID
}

func watch(t *testing.T, service *testcontainers.DockerContainer, id domain.ReplayID) {
	t.Helper()

	endpoint, err := service.PortEndpoint(t.Context(), httpPort, "ws")
	if err != nil {
		t.Fatalf("resolve endpoint: %v", err)
	}

	var conn *websocket.Conn

	testsupport.Eventually(t, statusDeadline, func(ctx context.Context) (err error) {
		conn, _, err = websocket.Dial(ctx, endpoint+"/replays/"+string(id)+"/stream", &websocket.DialOptions{
			Host: publicHost, HTTPHeader: http.Header{"Origin": {settings["WEB_ORIGIN"]}},
		})

		return err
	})

	t.Cleanup(func() { _ = conn.CloseNow() })

	go func() {
		for {
			if _, _, err := conn.Read(context.Background()); err != nil {
				return
			}
		}
	}()
}

func awaitProgress(t *testing.T, store *cassandra.ReplayStore, id domain.ReplayID, state domain.ReplayState, position int) {
	t.Helper()

	testsupport.Eventually(t, replayDeadline, func(ctx context.Context) error {
		replay, err := store.Get(ctx, id)
		if err != nil {
			return errors.Join(err, errors.Unwrap(err))
		}

		if replay.State != state || replay.Position != position {
			return fmt.Errorf("the Replay is %s at %d, want %s at %d", replay.State, replay.Position, state, position)
		}

		return nil
	})
}

func awaitMessages(t *testing.T, broker string, count int) ([]int, map[int][]byte) {
	t.Helper()

	consumer, err := kgo.NewClient(kgo.SeedBrokers(broker), kgo.ConsumeTopics(eventsTopic))
	if err != nil {
		t.Fatal(err)
	}
	defer consumer.Close()

	ctx, cancel := context.WithTimeout(t.Context(), replayDeadline)
	defer cancel()

	var (
		indexes  []int
		contents = map[int][]byte{}
	)

	for len(indexes) < count {
		fetched := consumer.PollFetches(ctx)
		if ctx.Err() != nil {
			t.Fatalf("the topic has the indexes %v, want %d of them", indexes, count)
		}

		fetched.EachRecord(func(record *kgo.Record) {
			index := indexOf(t, record)
			if first, repeated := contents[index]; repeated && !bytes.Equal(first, record.Value) {
				t.Errorf("event %d was published as %s and then as %s", index, first, record.Value)
			}

			contents[index] = record.Value
			indexes = append(indexes, index)
		})
	}

	return indexes, contents
}

func indexOf(t *testing.T, record *kgo.Record) int {
	t.Helper()

	for _, header := range record.Headers {
		if header.Key == indexHeader {
			index, err := strconv.Atoi(string(header.Value))
			if err != nil {
				t.Fatalf("header %s = %q", indexHeader, header.Value)
			}

			return index
		}
	}

	t.Fatalf("a message has no header %s: %s", indexHeader, record.Value)

	return 0
}

func nodetool(t *testing.T, database testcontainers.Container, command string) {
	t.Helper()

	if code, _, err := database.Exec(t.Context(), []string{"nodetool", command}); err != nil || code != 0 {
		t.Fatalf("nodetool %s = %d, %v", command, code, err)
	}
}

func kill(t *testing.T, service testcontainers.Container) {
	t.Helper()

	docker, err := testcontainers.NewDockerClientWithOpts(t.Context())
	if err != nil {
		t.Fatalf("docker client: %v", err)
	}

	defer func() { _ = docker.Close() }()

	if _, err := docker.ContainerKill(t.Context(), service.GetContainerID(), client.ContainerKillOptions{Signal: "KILL"}); err != nil {
		t.Fatalf("kill: %v", err)
	}
}
