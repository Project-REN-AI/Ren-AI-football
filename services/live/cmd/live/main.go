// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package main

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"net"
	"net/http"
	"os"
	"os/signal"
	"path/filepath"
	"strconv"
	"strings"
	"syscall"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/cassandra"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/clock"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/identity"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/kafka"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/matchsource"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/telemetry"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/app"
)

const (
	listenAddress           = ":8080"
	managementListenAddress = ":8081"
	shutdownTimeout         = 10 * time.Second

	cassandraHostsVariable = "CASSANDRA_HOSTS"
	catalogURLVariable     = "CATALOG_MANAGEMENT_BASE_URL"
	kafkaServersVariable   = "KAFKA_BOOTSTRAP_SERVERS"
	ingestionURLVariable   = "INGESTION_API_BASE_URL"
	contractsDirVariable   = "CONTRACTS_DIR"
	webOriginVariable      = "WEB_ORIGIN"
	hostsVariable          = "LIVE_HOSTS"
	abandonedVariable      = "REPLAY_ABANDONED_AFTER"
	maxActiveVariable      = "REPLAY_MAX_ACTIVE"
	gapAfterVariable       = "REPLAY_GAP_AFTER"
	checkAfterVariable     = "REPLAY_CHECK_AFTER"
	catalogAPIVariable     = "CATALOG_API_BASE_URL"
)

func main() {
	slog.SetDefault(telemetry.NewStdoutLogger(os.Stdout, app.ServiceName))

	if err := run(); err != nil {
		slog.Error("service stopped", slog.Any("error", err))
		os.Exit(1)
	}
}

func run() error {
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	settings, err := readSettings()
	if err != nil {
		return err
	}

	session, err := cassandra.NewSession(settings.cassandraHosts...)
	if err != nil {
		return err
	}
	defer session.Close()

	matches, err := matchsource.New(settings.catalogURL, settings.ingestionURL, settings.contractsDir)
	if err != nil {
		return err
	}

	publisher, err := kafka.NewPublisher(settings.kafkaServers...)
	if err != nil {
		return err
	}
	defer publisher.Close()

	subscription, err := kafka.NewSubscription(filepath.Join(settings.contractsDir, "live", "match-event.schema.json"), settings.kafkaServers...)
	if err != nil {
		return err
	}

	ports := app.Ports{
		Readiness:    session,
		Matches:      matches,
		Replays:      cassandra.NewReplayStore(session, clock.System{}),
		Events:       cassandra.NewMatchEventStore(session, clock.System{}),
		Publisher:    publisher,
		Subscription: subscription,
		Retries:      publisher.RetryQueue(),
		DeadLetters:  publisher.DeadLetterQueue(),
		Clock:        clock.System{},
		IDs:          identity.Random{},
	}

	checksScoreboards := settings.catalogAPIURL != ""
	if checksScoreboards {
		if ports.Results, err = matchsource.NewResults(settings.catalogAPIURL, settings.contractsDir); err != nil {
			return fmt.Errorf("%s is refused: %w", catalogAPIVariable, err)
		}
	}

	svc, err := app.New(ctx, os.Stdout, ports, settings.service)
	if err != nil {
		return err
	}

	slog.SetDefault(svc.Logger)

	if !checksScoreboards {
		svc.Logger.WarnContext(ctx, "scoreboards not checked against the results", slog.String("unset", catalogAPIVariable))
	}

	commands, stopCommands := context.WithCancel(ctx)
	defer stopCommands()

	server := newServer(listenAddress, svc.Handler, svc.Logger)
	management := newServer(managementListenAddress, svc.Management, svc.Logger)
	management.BaseContext = func(net.Listener) context.Context { return commands }

	served := make(chan error, 2)
	go func() { served <- server.ListenAndServe() }()
	go func() { served <- management.ListenAndServe() }()

	svc.Logger.InfoContext(ctx, "service started", slog.String("address", listenAddress), slog.String("management_address", managementListenAddress))

	select {
	case err = <-served:
	case <-ctx.Done():
		err = nil
	}

	shutdownCtx, cancel := context.WithTimeout(context.WithoutCancel(ctx), shutdownTimeout)
	defer cancel()

	stopCommands()

	return errors.Join(
		ignoreServerClosed(err),
		management.Shutdown(shutdownCtx),
		server.Shutdown(shutdownCtx),
		svc.Shutdown(shutdownCtx),
	)
}

func newServer(address string, handler http.Handler, logger *slog.Logger) *http.Server {
	return &http.Server{
		Addr:              address,
		Handler:           handler,
		ReadHeaderTimeout: 5 * time.Second,
		ErrorLog:          slog.NewLogLogger(logger.Handler(), slog.LevelError),
	}
}

type settings struct {
	cassandraHosts []string
	kafkaServers   []string
	catalogURL     string
	catalogAPIURL  string
	ingestionURL   string
	contractsDir   string
	service        app.Settings
}

func readSettings() (settings, error) {
	var refused []error

	read := func(variable string) string {
		value := os.Getenv(variable)
		if value == "" {
			refused = append(refused, fmt.Errorf("%s is not set", variable))
		}

		return value
	}

	abandonedAfter, err := positiveDuration(abandonedVariable, app.DefaultAbandonedAfter)
	if err != nil {
		refused = append(refused, err)
	}

	maxActive, err := positiveCount(maxActiveVariable, app.DefaultMaxActiveReplays)
	if err != nil {
		refused = append(refused, err)
	}

	gapAfter, err := positiveDuration(gapAfterVariable, app.DefaultGapAfter)
	if err != nil {
		refused = append(refused, err)
	}

	checkAfter, err := positiveDuration(checkAfterVariable, app.DefaultCheckAfter)
	if err != nil {
		refused = append(refused, err)
	}

	configured := settings{
		cassandraHosts: listed(read(cassandraHostsVariable)),
		kafkaServers:   listed(read(kafkaServersVariable)),
		catalogURL:     read(catalogURLVariable),
		catalogAPIURL:  os.Getenv(catalogAPIVariable),
		ingestionURL:   read(ingestionURLVariable),
		contractsDir:   read(contractsDirVariable),
		service: app.Settings{
			Access:           app.Access{WebOrigin: read(webOriginVariable), Hosts: listed(read(hostsVariable))},
			AbandonedAfter:   abandonedAfter,
			MaxActiveReplays: maxActive,
			GapAfter:         gapAfter,
			CheckAfter:       checkAfter,
		},
	}

	return configured, errors.Join(refused...)
}

func positiveDuration(variable string, fallback time.Duration) (time.Duration, error) {
	value := os.Getenv(variable)
	if value == "" {
		return fallback, nil
	}

	duration, err := time.ParseDuration(value)
	if err != nil || duration <= 0 {
		return 0, fmt.Errorf("%s must be a duration longer than zero, such as 10m", variable)
	}

	return duration, nil
}

func positiveCount(variable string, fallback int) (int, error) {
	value := os.Getenv(variable)
	if value == "" {
		return fallback, nil
	}

	count, err := strconv.Atoi(value)
	if err != nil || count < 1 {
		return 0, fmt.Errorf("%s must be a whole number from 1 up, such as 10", variable)
	}

	return count, nil
}

func listed(value string) []string {
	return strings.FieldsFunc(value, func(r rune) bool { return r == ',' })
}

func ignoreServerClosed(err error) error {
	if errors.Is(err, http.ErrServerClosed) {
		return nil
	}

	return err
}
