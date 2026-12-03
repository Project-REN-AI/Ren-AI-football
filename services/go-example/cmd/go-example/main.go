// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package main

import (
	"context"
	"errors"
	"io"
	"log/slog"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/adapter/httpapi"
	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/adapter/telemetry"
	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/domain"
)

const (
	serviceName     = "go-example"
	listenAddress   = ":8080"
	shutdownTimeout = 10 * time.Second
)

type service struct {
	handler  http.Handler
	logger   *slog.Logger
	shutdown func(context.Context) error
}

func newService(ctx context.Context, stdout io.Writer) (*service, error) {
	signals, err := telemetry.Setup(ctx, serviceName, stdout)
	if err != nil {
		return nil, err
	}

	return &service{
		handler:  signals.Instrument(httpapi.NewHandler(domain.Greet, signals.Logger()), httpapi.HealthPaths()...),
		logger:   signals.Logger(),
		shutdown: signals.Shutdown,
	}, nil
}

func main() {
	slog.SetDefault(telemetry.NewStdoutLogger(os.Stdout, serviceName))

	if err := run(); err != nil {
		slog.Error("service stopped", slog.Any("error", err))
		os.Exit(1)
	}
}

func run() error {
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	svc, err := newService(ctx, os.Stdout)
	if err != nil {
		return err
	}

	slog.SetDefault(svc.logger)

	server := &http.Server{
		Addr:              listenAddress,
		Handler:           svc.handler,
		ReadHeaderTimeout: 5 * time.Second,
		ErrorLog:          slog.NewLogLogger(svc.logger.Handler(), slog.LevelError),
	}

	served := make(chan error, 1)
	go func() { served <- server.ListenAndServe() }()

	svc.logger.InfoContext(ctx, "service started", slog.String("address", listenAddress))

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
		svc.shutdown(shutdownCtx),
	)
}

func ignoreServerClosed(err error) error {
	if errors.Is(err, http.ErrServerClosed) {
		return nil
	}

	return err
}
