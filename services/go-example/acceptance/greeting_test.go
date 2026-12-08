// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package acceptance_test

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"mime"
	"net/http"
	"net/http/httptest"
	"net/url"
	"testing"

	"github.com/cucumber/godog"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/app"
	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/testsupport"
)

const (
	plainTextMediaType = "text/plain"
	problemMediaType   = "application/problem+json"
)

var errNoResponse = errors.New("the service has not answered: no request was made")

func TestGreeting(t *testing.T) {
	testsupport.RunScenarios(t, []string{"greeting.feature"}, func(sc *godog.ScenarioContext) {
		scenario := &greetingScenario{}

		sc.Before(scenario.start)
		sc.After(scenario.stop)
		sc.Step(`^a client asks for a greeting for "([^"]*)"$`, scenario.askForGreeting)
		sc.Step(`^the service answers (\d+) with the plain text "([^"]*)"$`, scenario.expectPlainText)
		sc.Step(`^the service answers (\d+) with a Problem of code "([^"]*)"$`, scenario.expectProblem)
	})
}

type greetingScenario struct {
	service  *app.Service
	response *httptest.ResponseRecorder
}

func (s *greetingScenario) start(ctx context.Context, _ *godog.Scenario) (context.Context, error) {
	service, err := app.New(ctx, io.Discard)
	s.service = service

	return ctx, err
}

func (s *greetingScenario) stop(ctx context.Context, _ *godog.Scenario, _ error) (context.Context, error) {
	if s.service == nil {
		return ctx, nil
	}

	return ctx, s.service.Shutdown(context.WithoutCancel(ctx))
}

func (s *greetingScenario) askForGreeting(ctx context.Context, name string) {
	request := httptest.NewRequestWithContext(ctx, http.MethodGet, "/greetings?name="+url.QueryEscape(name), nil)
	s.response = httptest.NewRecorder()
	s.service.Handler.ServeHTTP(s.response, request)
}

func (s *greetingScenario) expectPlainText(status int, text string) error {
	if err := s.expectStatusAndMediaType(status, plainTextMediaType); err != nil {
		return err
	}
	if s.response.Body.String() != text {
		return fmt.Errorf("body = %q, want %q", s.response.Body, text)
	}

	return nil
}

func (s *greetingScenario) expectProblem(status int, code string) error {
	if err := s.expectStatusAndMediaType(status, problemMediaType); err != nil {
		return err
	}

	var problem struct {
		Code string `json:"code"`
	}
	if err := json.Unmarshal(s.response.Body.Bytes(), &problem); err != nil {
		return fmt.Errorf("body %q is not a Problem: %w", s.response.Body, err)
	}
	if problem.Code != code {
		return fmt.Errorf("Problem code = %q, want %q", problem.Code, code)
	}

	return nil
}

func (s *greetingScenario) expectStatusAndMediaType(status int, mediaType string) error {
	if s.response == nil {
		return errNoResponse
	}
	if s.response.Code != status {
		return fmt.Errorf("status = %d, want %d", s.response.Code, status)
	}

	contentType := s.response.Header().Get("Content-Type")
	got, _, err := mime.ParseMediaType(contentType)
	if err != nil || got != mediaType {
		return fmt.Errorf("Content-Type = %q, want media type %q", contentType, mediaType)
	}

	return nil
}
