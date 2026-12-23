// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

// Package matchsource holds the adapter of the MatchSource port over the
// management API of the catalog and the read API of the ingestion.
package matchsource

import (
	"context"
	"errors"
	"fmt"
	"net/http"
	"net/url"
	"path/filepath"
	"strconv"
	"time"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/contract"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/statsbomb"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
)

const (
	requestTimeout = 30 * time.Second

	dataProvider = "statsbomb"

	eventsKind       = "events"
	freezeFramesKind = "three-sixty"
)

var errBaseURL = errors.New("not an absolute http URL")

// Source is the MatchSource over the catalog and the ingestion.
type Source struct {
	client        *http.Client
	catalogURL    *url.URL
	ingestionURL  *url.URL
	references    *contract.Schema
	rawRecordPage *contract.Schema
	problem       *contract.Schema
}

// New returns the Source of the catalog, at the base URL of its management port,
// and of the ingestion, whose answers follow the contracts in contractsDir.
func New(catalogURL, ingestionURL, contractsDir string) (*Source, error) {
	catalog, catalogErr := baseURL(catalogURL)
	ingestion, ingestionErr := baseURL(ingestionURL)
	references, referencesErr := contract.LoadComponent(filepath.Join(contractsDir, "catalog", "openapi.yaml"), "MatchReferences")
	page, pageErr := contract.LoadComponent(filepath.Join(contractsDir, "ingestion", "openapi.yaml"), "RawRecordPage")
	problem, problemErr := contract.LoadFile(filepath.Join(contractsDir, "problem", "schema.json"))

	if err := errors.Join(catalogErr, ingestionErr, referencesErr, pageErr, problemErr); err != nil {
		return nil, err
	}

	return &Source{
		client:        &http.Client{Timeout: requestTimeout},
		catalogURL:    catalog,
		ingestionURL:  ingestion,
		references:    references,
		rawRecordPage: page,
		problem:       problem,
	}, nil
}

func baseURL(text string) (*url.URL, error) {
	parsed, err := url.Parse(text)
	if err != nil {
		return nil, err
	}

	if (parsed.Scheme != "http" && parsed.Scheme != "https") || parsed.Host == "" {
		return nil, fmt.Errorf("%q: %w", text, errBaseURL)
	}

	return parsed, nil
}

// LatestReading returns the latest version of the events of match and of its
// freeze frames, and its references in the catalog.
func (s *Source) LatestReading(ctx context.Context, match domain.MatchID) (domain.MatchReading, error) {
	references, err := s.matchReferences(ctx, match)
	if err != nil {
		return domain.MatchReading{}, err
	}

	events, err := s.latestVersion(ctx, references.Match.ExternalID, eventsKind)
	if err != nil {
		return domain.MatchReading{}, err
	}

	if events == nil {
		return domain.MatchReading{}, domain.MatchNotReplayable("The Match has no ingested events.")
	}

	freezeFrames, err := s.latestVersion(ctx, references.Match.ExternalID, freezeFramesKind)
	if err != nil {
		return domain.MatchReading{}, err
	}

	return domain.MatchReading{
		Versions:   domain.MatchVersions{Events: *events, FreezeFrames: freezeFrames},
		References: references.toDomain(),
	}, nil
}

// MatchEvents reads the versions of reading and translates them.
func (s *Source) MatchEvents(ctx context.Context, replay domain.ReplayID, reading domain.MatchReading) ([]domain.MatchEvent, error) {
	events, err := s.content(ctx, reading.Versions.Events)
	if err != nil {
		return nil, err
	}

	var threeSixty []byte
	if frames := reading.Versions.FreezeFrames; frames != nil {
		threeSixty, err = s.content(ctx, *frames)
		if err != nil {
			return nil, err
		}
	}

	return statsbomb.Translate(replay, reading.References, events, threeSixty)
}

type entityReference struct {
	ID         string `json:"id"`
	ExternalID string `json:"externalId"`
}

type matchReferences struct {
	Match    entityReference   `json:"match"`
	HomeTeam entityReference   `json:"homeTeam"`
	AwayTeam entityReference   `json:"awayTeam"`
	Players  []entityReference `json:"players"`
}

func (m matchReferences) toDomain() domain.MatchReferences {
	players := make(map[string]domain.PlayerID, len(m.Players))
	for _, player := range m.Players {
		players[player.ExternalID] = domain.PlayerID(player.ID)
	}

	return domain.MatchReferences{HomeTeam: m.HomeTeam.ExternalID, AwayTeam: m.AwayTeam.ExternalID, Players: players}
}

func (s *Source) matchReferences(ctx context.Context, match domain.MatchID) (matchReferences, error) {
	target := s.catalogURL.JoinPath("matches", string(match), "references", dataProvider)

	answer, err := s.get(ctx, target)
	if err != nil {
		return matchReferences{}, domain.DependencyUnavailable(err)
	}

	if answer.status == http.StatusNotFound {
		return matchReferences{}, s.withoutReferences(answer)
	}

	var references matchReferences
	if err := answer.decode(s.references, &references); err != nil {
		return matchReferences{}, domain.DependencyUnavailable(err)
	}

	return references, nil
}

func (s *Source) withoutReferences(answer answer) error {
	var problem struct {
		Code string `json:"code"`
	}
	if err := s.problem.Decode(answer.body, &problem); err != nil {
		return domain.DependencyUnavailable(fmt.Errorf("%s answered 404 without a Problem: %w", answer.url, err))
	}

	switch problem.Code {
	case "catalog.match-not-found":
		return domain.MatchNotReplayable("The catalog has no such Match.")
	case "catalog.match-link-not-found":
		return domain.MatchNotReplayable("The Match has no Match Link in force.")
	default:
		return domain.DependencyUnavailable(fmt.Errorf("%s answered 404 %s", answer.url, problem.Code))
	}
}

type rawRecordPage struct {
	Items []struct {
		ID     string `json:"id"`
		Latest struct {
			Version    contract.WholeNumber `json:"version"`
			Validation struct {
				Passed bool `json:"passed"`
			} `json:"validation"`
		} `json:"latest"`
	} `json:"items"`
}

func (s *Source) latestVersion(ctx context.Context, externalMatch, kind string) (*domain.RawRecordVersion, error) {
	target := s.ingestionURL.JoinPath("raw-records")
	target.RawQuery = url.Values{"match": {externalMatch}, "kind": {kind}}.Encode()

	answer, err := s.get(ctx, target)
	if err != nil {
		return nil, domain.DependencyUnavailable(err)
	}

	var page rawRecordPage
	if err := answer.decode(s.rawRecordPage, &page); err != nil {
		return nil, domain.DependencyUnavailable(err)
	}

	if len(page.Items) == 0 {
		return nil, nil
	}

	latest := page.Items[0]
	if !latest.Latest.Validation.Passed {
		return nil, domain.MatchNotReplayable("The ingested " + kind + " of the Match do not follow their schema.")
	}

	return &domain.RawRecordVersion{RawRecord: latest.ID, Version: int64(latest.Latest.Version)}, nil
}

func (s *Source) content(ctx context.Context, version domain.RawRecordVersion) ([]byte, error) {
	target := s.ingestionURL.JoinPath("raw-records", version.RawRecord, "versions", strconv.FormatInt(version.Version, 10), "content")

	answer, err := s.get(ctx, target)
	if err != nil {
		return nil, domain.DependencyUnavailable(err)
	}

	if err := answer.requireOK(); err != nil {
		return nil, domain.DependencyUnavailable(err)
	}

	return answer.body, nil
}
