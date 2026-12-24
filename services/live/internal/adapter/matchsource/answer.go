// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package matchsource

import (
	"context"
	"fmt"
	"io"
	"net/http"
	"net/url"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/contract"
)

const maxAnswerBytes = 128 << 20

type answer struct {
	url    *url.URL
	status int
	body   []byte
}

func get(ctx context.Context, client *http.Client, target *url.URL) (answer, error) {
	request, err := http.NewRequestWithContext(ctx, http.MethodGet, target.String(), nil)
	if err != nil {
		return answer{}, err
	}

	response, err := client.Do(request)
	if err != nil {
		return answer{}, err
	}

	defer func() { _ = response.Body.Close() }()

	body, err := io.ReadAll(io.LimitReader(response.Body, maxAnswerBytes+1))
	if err != nil {
		return answer{}, fmt.Errorf("%s answered %d, but its body broke: %w", target, response.StatusCode, err)
	}

	if len(body) > maxAnswerBytes {
		return answer{}, fmt.Errorf("%s answered more than %d bytes", target, maxAnswerBytes)
	}

	return answer{url: target, status: response.StatusCode, body: body}, nil
}

func (a answer) problemCode(schema *contract.Schema) (string, error) {
	var problem struct {
		Code string `json:"code"`
	}
	if err := schema.Decode(a.body, &problem); err != nil {
		return "", fmt.Errorf("%s answered %d without a Problem: %w", a.url, a.status, err)
	}

	return problem.Code, nil
}

func (a answer) requireOK() error {
	if a.status != http.StatusOK {
		return fmt.Errorf("%s answered %d", a.url, a.status)
	}

	return nil
}

func (a answer) decode(schema *contract.Schema, target any) error {
	if err := a.requireOK(); err != nil {
		return err
	}

	if err := schema.Decode(a.body, target); err != nil {
		return fmt.Errorf("%s answered outside its contract: %w", a.url, err)
	}

	return nil
}
