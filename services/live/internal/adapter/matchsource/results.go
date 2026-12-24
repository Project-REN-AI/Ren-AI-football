// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package matchsource

import (
	"context"
	"errors"
	"fmt"
	"net/http"
	"net/url"
	"path/filepath"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/contract"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

type Results struct {
	client     *http.Client
	catalogURL *url.URL
	match      *contract.Schema
	problem    *contract.Schema
}

// NewResults returns the Results of the catalog, at the base URL of its public API,
// whose answers follow the contracts in contractsDir.
func NewResults(catalogURL, contractsDir string) (*Results, error) {
	catalog, catalogErr := baseURL(catalogURL)
	match, matchErr := contract.LoadComponent(filepath.Join(contractsDir, "catalog", "openapi.yaml"), "Match")
	problem, problemErr := contract.LoadFile(filepath.Join(contractsDir, "problem", "schema.json"))

	if err := errors.Join(catalogErr, matchErr, problemErr); err != nil {
		return nil, err
	}

	return &Results{client: &http.Client{Timeout: requestTimeout}, catalogURL: catalog, match: match, problem: problem}, nil
}

type goals struct {
	Home contract.WholeNumber `json:"home"`
	Away contract.WholeNumber `json:"away"`
}

func (g *goals) toDomain() *domain.Goals {
	if g == nil {
		return nil
	}

	return &domain.Goals{Home: int(g.Home), Away: int(g.Away)}
}

type finishedMatch struct {
	Result *struct {
		RegularTime goals  `json:"regularTime"`
		ExtraTime   *goals `json:"extraTime"`
		Penalties   *goals `json:"penalties"`
	} `json:"result"`
}

func (r *Results) Result(ctx context.Context, match domain.MatchID) (domain.MatchResult, bool, error) {
	answer, err := get(ctx, r.client, r.catalogURL.JoinPath("matches", string(match)))
	if err != nil {
		return domain.MatchResult{}, false, domain.DependencyUnavailable(err)
	}

	if answer.status == http.StatusNotFound {
		return domain.MatchResult{}, false, r.withoutMatch(answer)
	}

	var read finishedMatch
	if err := answer.decode(r.match, &read); err != nil {
		return domain.MatchResult{}, false, domain.DependencyUnavailable(err)
	}

	if read.Result == nil {
		return domain.MatchResult{}, false, nil
	}

	return domain.MatchResult{
		RegularTime: *read.Result.RegularTime.toDomain(),
		ExtraTime:   read.Result.ExtraTime.toDomain(),
		Penalties:   read.Result.Penalties.toDomain(),
	}, true, nil
}

func (r *Results) withoutMatch(answer answer) error {
	code, err := answer.problemCode(r.problem)
	if err != nil {
		return domain.DependencyUnavailable(err)
	}

	if code != matchNotFound {
		return domain.DependencyUnavailable(fmt.Errorf("%s answered 404 %s", answer.url, code))
	}

	return nil
}
