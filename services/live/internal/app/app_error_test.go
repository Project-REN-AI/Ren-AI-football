// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package app_test

import (
	"io"
	"strings"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/app"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

func TestNewRefusesAMalformedResourceAttribute(t *testing.T) {
	t.Setenv("OTEL_RESOURCE_ATTRIBUTES", "missing-value")

	svc, err := app.New(t.Context(), io.Discard, fakePorts(testsupport.NewFakeReadinessCheck()), settings)

	if svc != nil || err == nil || !strings.Contains(err.Error(), "missing-value") {
		t.Errorf("app.New = %v, %v; want no service and an error naming the malformed attribute", svc, err)
	}
}
