// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build !integration

package blackbox_test

import (
	"github.com/Project-REN-AI/Ren-AI-football/services/live/cmd/live"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/httpapi"
	. "github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/httpapi/problem"
	_ "github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/telemetry"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/app"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/application"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	greeter "github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)
