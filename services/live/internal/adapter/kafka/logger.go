// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package kafka

import (
	"context"
	"log/slog"

	"github.com/twmb/franz-go/pkg/kgo"
)

type defaultLogger struct{}

func (defaultLogger) Level() kgo.LogLevel { return kgo.LogLevelWarn }

func (defaultLogger) Log(level kgo.LogLevel, message string, attributes ...any) {
	severity := slog.LevelWarn
	if level == kgo.LogLevelError {
		severity = slog.LevelError
	}

	slog.Log(context.Background(), severity, message, attributes...)
}
