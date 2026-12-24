// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package acceptance_test

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/netip"
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/cucumber/godog"
	"github.com/moby/moby/api/types/container"
	mobynetwork "github.com/moby/moby/api/types/network"
	"github.com/testcontainers/testcontainers-go"
	tccassandra "github.com/testcontainers/testcontainers-go/modules/cassandra"
	"github.com/testcontainers/testcontainers-go/network"
	"github.com/testcontainers/testcontainers-go/wait"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const (
	linkedMatch   = "1b0e7c52-3a6d-4f18-9c24-7d5e8f0a1b2c"
	unlinkedMatch = "2c1f8d63-4b7e-4029-8d35-8e6f901b2c3d"

	webOrigin  = "http://localhost:3000"
	publicHost = "localhost:8085"

	binaryPath   = "/live"
	contractsDir = "/contracts"
	httpPort     = "8080/tcp"

	managementPort = "8081/tcp"

	kafkaAlias        = "kafka"
	kafkaAddress      = kafkaAlias + ":9092"
	kafkaHostPort     = "29092/tcp"
	kafkaStartTimeout = 2 * time.Minute
)

var errNoResponse = errors.New("the service has not answered: no request was made")

func TestReplay(t *testing.T) {
	service := &runningService{t: t}

	testsupport.RunScenarios(t, []string{"replay.feature", "scoreboard.feature", "watching.feature", "limit.feature", "reprocessing.feature"}, func(sc *godog.ScenarioContext) {
		scenario := &replayScenario{}

		sc.Before(func(ctx context.Context, _ *godog.Scenario) (context.Context, error) {
			endpoints, err := service.start()
			scenario.endpoints = endpoints

			return ctx, err
		})
		sc.Step(`^a Match linked to the Data Provider, with its events ingested$`, func() { scenario.match = linkedMatch })
		sc.Step(`^a Match that is not linked to the Data Provider$`, func() { scenario.match = unlinkedMatch })
		sc.Step(`^a viewer asks for a Replay of the Match$`, scenario.askForReplay)
		sc.Step(`^the Replay is created$`, scenario.expectCreated)
		sc.Step(`^the viewer reads the state of the Replay by its id$`, scenario.expectReadableState)
		scenario.registerScoreboardSteps(sc)
		scenario.registerWatchingSteps(sc)
		scenario.registerLimitSteps(sc)
		scenario.registerReprocessingSteps(sc)
		sc.Step(`^the service refuses with (\d+) and a Problem of code "([^"]*)"$`, scenario.expectProblem)
	})
}

type answer struct {
	status      int
	contentType string
	body        []byte
}

type replay struct {
	ID    string `json:"id"`
	Match string `json:"match"`
	State string `json:"state"`

	TotalEvents int `json:"totalEvents"`
}

type replayScenario struct {
	endpoints

	match   string
	answer  *answer
	created replay
	viewer  *viewer
}

func (s *replayScenario) askForReplay(ctx context.Context) error {
	return s.send(ctx, http.MethodPost, "/replays", fmt.Sprintf(`{"match": %q}`, s.match))
}

func (s *replayScenario) expectCreated() error {
	if err := s.decode(http.StatusCreated, "application/json", &s.created); err != nil {
		return err
	}

	if s.created.ID == "" {
		return fmt.Errorf("the Replay has no id: %s", s.answer.body)
	}

	return nil
}

func (s *replayScenario) readCreated() error {
	if s.created.ID != "" {
		return nil
	}

	return s.expectCreated()
}

func (s *replayScenario) expectReadableState(ctx context.Context) error {
	if err := s.send(ctx, http.MethodGet, "/replays/"+s.created.ID, ""); err != nil {
		return err
	}

	var read replay
	if err := s.decode(http.StatusOK, "application/json", &read); err != nil {
		return err
	}

	if read.ID != s.created.ID || read.Match != s.match || read.State == "" {
		return fmt.Errorf("read %s, want the state of Replay %s of Match %s", s.answer.body, s.created.ID, s.match)
	}

	return nil
}

func (s *replayScenario) expectProblem(status int, code string) error {
	var problem struct {
		Code string `json:"code"`
	}
	if err := s.decode(status, "application/problem+json", &problem); err != nil {
		return err
	}

	if problem.Code != code {
		return fmt.Errorf("Problem code = %q, want %q", problem.Code, code)
	}

	return nil
}

type target struct {
	baseURL string
	host    string
	origin  string
}

func (s *replayScenario) send(ctx context.Context, method, path, body string) error {
	return s.sendTo(ctx, target{baseURL: s.baseURL, host: publicHost, origin: webOrigin}, method, path, body)
}

func (s *replayScenario) sendTo(ctx context.Context, to target, method, path, body string) error {
	request, err := http.NewRequestWithContext(ctx, method, to.baseURL+path, strings.NewReader(body))
	if err != nil {
		return err
	}

	request.Host = to.host

	if to.origin != "" {
		request.Header.Set("Origin", to.origin)
	}

	if body != "" {
		request.Header.Set("Content-Type", "application/json")
	}

	response, err := http.DefaultClient.Do(request)
	if err != nil {
		return err
	}

	defer func() { _ = response.Body.Close() }()

	content, err := io.ReadAll(response.Body)
	s.answer = &answer{status: response.StatusCode, contentType: response.Header.Get("Content-Type"), body: content}

	return err
}

func (s *replayScenario) decode(status int, mediaType string, target any) error {
	if s.answer == nil {
		return errNoResponse
	}

	if s.answer.status != status || !strings.HasPrefix(s.answer.contentType, mediaType) {
		return fmt.Errorf("the service answered %d %s %s, want %d %s", s.answer.status, s.answer.contentType, s.answer.body, status, mediaType)
	}

	return json.Unmarshal(s.answer.body, target)
}

type endpoints struct {
	baseURL       string
	managementURL string
	broker        string
}

type runningService struct {
	t         *testing.T
	once      sync.Once
	endpoints endpoints
	err       error
}

func (s *runningService) start() (endpoints, error) {
	s.once.Do(func() { s.endpoints, s.err = startService(s.t) })

	return s.endpoints, s.err
}

func singleNodeKafka(hostAddress string) map[string]string {
	return map[string]string{
		"KAFKA_NODE_ID":                                  "1",
		"KAFKA_PROCESS_ROLES":                            "broker,controller",
		"KAFKA_LISTENERS":                                "PLAINTEXT://:9092,HOST://:29092,CONTROLLER://:9093",
		"KAFKA_ADVERTISED_LISTENERS":                     "PLAINTEXT://" + kafkaAddress + ",HOST://" + hostAddress,
		"KAFKA_CONTROLLER_LISTENER_NAMES":                "CONTROLLER",
		"KAFKA_LISTENER_SECURITY_PROTOCOL_MAP":           "CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT,HOST:PLAINTEXT",
		"KAFKA_CONTROLLER_QUORUM_VOTERS":                 "1@localhost:9093",
		"KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR":         "1",
		"KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR": "1",
		"KAFKA_TRANSACTION_STATE_LOG_MIN_ISR":            "1",
		"KAFKA_HEAP_OPTS":                                "-Xms384m -Xmx384m",
	}
}

func startService(t *testing.T) (endpoints, error) {
	t.Helper()

	binary, err := buildLinuxBinary(t)
	if err != nil {
		return endpoints{}, err
	}

	private, err := network.New(t.Context())
	testcontainers.CleanupNetwork(t, private)

	if err != nil {
		return endpoints{}, fmt.Errorf("create network: %w", err)
	}

	cassandra, err := tccassandra.Run(t.Context(), testsupport.ComposeImage(t, "cassandra"),
		network.WithNetworkName([]string{"cassandra"}, private.Name))
	testcontainers.CleanupContainer(t, cassandra)

	if err != nil {
		return endpoints{}, fmt.Errorf("start cassandra: %w", err)
	}

	dependencies, err := testcontainers.Run(t.Context(), testsupport.ComposeImage(t, "wiremock"),
		testcontainers.WithFiles(testcontainers.ContainerFile{
			HostFilePath:      "testdata/wiremock",
			ContainerFilePath: "/home/wiremock",
			FileMode:          0o755,
		}),
		network.WithNetworkName([]string{"catalog", "ingestion"}, private.Name),
		testcontainers.WithExposedPorts(httpPort),
		testcontainers.WithWaitStrategy(wait.ForHTTP("/__admin/mappings").WithPort(httpPort)))
	testcontainers.CleanupContainer(t, dependencies)

	if err != nil {
		return endpoints{}, fmt.Errorf("start wiremock: %w", err)
	}

	broker, err := unusedAddress(t)
	if err != nil {
		return endpoints{}, err
	}

	kafka, err := testcontainers.Run(t.Context(), testsupport.ComposeImage(t, "kafka"),
		testcontainers.WithEnv(singleNodeKafka(broker.String())),
		testcontainers.WithExposedPorts(kafkaHostPort),
		testcontainers.WithHostConfigModifier(func(config *container.HostConfig) {
			config.PortBindings = mobynetwork.PortMap{
				mobynetwork.MustParsePort(kafkaHostPort): {{HostIP: broker.Addr(), HostPort: strconv.Itoa(int(broker.Port()))}},
			}
		}),
		network.WithNetworkName([]string{kafkaAlias}, private.Name),
		testcontainers.WithWaitStrategyAndDeadline(kafkaStartTimeout, wait.ForLog("Kafka Server started")))
	testcontainers.CleanupContainer(t, kafka)

	if err != nil {
		return endpoints{}, fmt.Errorf("start kafka: %w", err)
	}

	live, err := testcontainers.Run(t.Context(), testsupport.ComposeImage(t, "go-example-runtime"),
		testcontainers.WithFiles(
			testcontainers.ContainerFile{HostFilePath: binary, ContainerFilePath: binaryPath, FileMode: 0o755},
			testcontainers.ContainerFile{HostFilePath: filepath.Join("..", "..", "..", "contracts"), ContainerFilePath: contractsDir, FileMode: 0o755}),
		testcontainers.WithEntrypoint(binaryPath),
		testcontainers.WithEnv(map[string]string{
			"CASSANDRA_HOSTS":             "cassandra",
			"CATALOG_MANAGEMENT_BASE_URL": "http://catalog:8080",
			"INGESTION_API_BASE_URL":      "http://ingestion:8080",
			"KAFKA_BOOTSTRAP_SERVERS":     kafkaAddress,
			"CONTRACTS_DIR":               contractsDir,
			"WEB_ORIGIN":                  webOrigin,
			"LIVE_HOSTS":                  publicHost,
			"REPLAY_ABANDONED_AFTER":      "5s",
		}),
		network.WithNetworkName(nil, private.Name),
		testcontainers.WithExposedPorts(httpPort, managementPort),
		testcontainers.WithWaitStrategy(wait.ForHTTP("/readyz").WithPort(httpPort)))
	testcontainers.CleanupContainer(t, live)

	if err != nil {
		return endpoints{}, fmt.Errorf("start the service: %w", err)
	}

	baseURL, err := live.PortEndpoint(t.Context(), httpPort, "http")
	if err != nil {
		return endpoints{}, err
	}

	managementURL, err := live.PortEndpoint(t.Context(), managementPort, "http")

	return endpoints{baseURL: baseURL, managementURL: managementURL, broker: broker.String()}, err
}

func unusedAddress(t *testing.T) (netip.AddrPort, error) {
	t.Helper()

	listener, err := new(net.ListenConfig).Listen(t.Context(), "tcp", "127.0.0.1:0")
	if err != nil {
		return netip.AddrPort{}, fmt.Errorf("find an unused port: %w", err)
	}

	address, err := netip.ParseAddrPort(listener.Addr().String())

	return address, errors.Join(err, listener.Close())
}

func buildLinuxBinary(t *testing.T) (string, error) {
	t.Helper()

	binary := filepath.Join(t.TempDir(), "live")

	build := exec.CommandContext(t.Context(), "go", "build", "-C", "..", "-o", binary, "./cmd/live")
	build.Env = append(os.Environ(), "CGO_ENABLED=0", "GOOS=linux")

	if output, err := build.CombinedOutput(); err != nil {
		return "", fmt.Errorf("go build: %w\n%s", err, output)
	}

	return binary, nil
}
