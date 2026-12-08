// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package acceptance_test

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"testing"

	"github.com/cucumber/godog"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/app"
	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/testsupport"
)

const (
	textContentType    = "text/plain; charset=utf-8"
	problemContentType = "application/problem+json"
)

func TestGreeting(t *testing.T) {
	testsupport.RunScenarios(t, []string{"greeting.feature"}, func(scenario *godog.ScenarioContext) {
		client := &greetingClient{}

		scenario.Before(client.start)
		scenario.After(client.stop)
		scenario.Step(`^a client asks for a greeting for "([^"]*)"$`, client.askForGreeting)
		scenario.Step(`^the service answers (\d+) with the text "([^"]*)"$`, client.answeredText)
		scenario.Step(`^the service answers (\d+) with the Problem code "([^"]*)"$`, client.answeredProblem)
	})
}

type greetingClient struct {
	service  *app.Service
	response *httptest.ResponseRecorder
}

func (c *greetingClient) start(ctx context.Context, _ *godog.Scenario) (context.Context, error) {
	service, err := app.New(ctx, io.Discard)
	c.service = service

	return ctx, err
}

func (c *greetingClient) stop(ctx context.Context, _ *godog.Scenario, err error) (context.Context, error) {
	if c.service == nil {
		return ctx, err
	}

	return ctx, c.service.Shutdown(context.WithoutCancel(ctx))
}

func (c *greetingClient) askForGreeting(ctx context.Context, name string) {
	request := httptest.NewRequestWithContext(ctx, http.MethodGet, "/greetings?name="+url.QueryEscape(name), nil)
	c.response = httptest.NewRecorder()
	c.service.Handler.ServeHTTP(c.response, request)
}

func (c *greetingClient) answeredText(status int, text string) error {
	if err := c.answered(status, textContentType); err != nil {
		return err
	}
	if c.response.Body.String() != text {
		return fmt.Errorf("body = %q, want %q", c.response.Body, text)
	}

	return nil
}

func (c *greetingClient) answeredProblem(status int, code string) error {
	if err := c.answered(status, problemContentType); err != nil {
		return err
	}

	var problem struct {
		Code string `json:"code"`
	}
	if err := json.Unmarshal(c.response.Body.Bytes(), &problem); err != nil {
		return fmt.Errorf("body %q is not a Problem: %w", c.response.Body, err)
	}
	if problem.Code != code {
		return fmt.Errorf("Problem code = %q, want %q", problem.Code, code)
	}

	return nil
}

func (c *greetingClient) answered(status int, contentType string) error {
	if c.response.Code != status {
		return fmt.Errorf("status = %d, want %d", c.response.Code, status)
	}
	if got := c.response.Header().Get("Content-Type"); got != contentType {
		return fmt.Errorf("Content-Type = %q, want %q", got, contentType)
	}

	return nil
}
