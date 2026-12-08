// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build !integration

package blackbox_test

import (
	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/cmd/go-example"
	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/adapter/httpapi"
	. "github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/adapter/httpapi/problem"
	_ "github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/adapter/telemetry"
	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/app"
	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/application"
	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/domain"
	greeter "github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/domain"
)
