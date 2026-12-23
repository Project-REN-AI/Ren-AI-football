// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package main

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"net/http"
	"os"
	"os/signal"
	"strings"
	"syscall"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/cassandra"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/telemetry"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/app"
)

const (
	listenAddress   = ":8080"
	shutdownTimeout = 10 * time.Second

	cassandraHostsVariable = "CASSANDRA_HOSTS"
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

	session, err := openCassandra()
	if err != nil {
		return err
	}
	defer session.Close()

	svc, err := app.New(ctx, os.Stdout, session)
	if err != nil {
		return err
	}

	slog.SetDefault(svc.Logger)

	server := &http.Server{
		Addr:              listenAddress,
		Handler:           svc.Handler,
		ReadHeaderTimeout: 5 * time.Second,
		ErrorLog:          slog.NewLogLogger(svc.Logger.Handler(), slog.LevelError),
	}

	served := make(chan error, 1)
	go func() { served <- server.ListenAndServe() }()

	svc.Logger.InfoContext(ctx, "service started", slog.String("address", listenAddress))

	select {
	case err = <-served:
	case <-ctx.Done():
		err = nil
	}

	shutdownCtx, cancel := context.WithTimeout(context.WithoutCancel(ctx), shutdownTimeout)
	defer cancel()

	return errors.Join(
		ignoreServerClosed(err),
		server.Shutdown(shutdownCtx),
		svc.Shutdown(shutdownCtx),
	)
}

func openCassandra() (*cassandra.Session, error) {
	hosts := strings.FieldsFunc(os.Getenv(cassandraHostsVariable), func(r rune) bool { return r == ',' })

	session, err := cassandra.NewSession(hosts...)
	if err != nil {
		return nil, fmt.Errorf("%s: %w", cassandraHostsVariable, err)
	}

	return session, nil
}

func ignoreServerClosed(err error) error {
	if errors.Is(err, http.ErrServerClosed) {
		return nil
	}

	return err
}
