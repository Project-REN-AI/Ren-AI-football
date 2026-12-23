// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package contract_test

import (
	"encoding/json/v2"
	"os"
	"path/filepath"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/contract"
)

const document = `components:
  schemas:
    Id: { type: string, minLength: 1 }
    Match:
      type: object
      required: [id, version]
      additionalProperties: false
      properties:
        id: { $ref: "#/components/schemas/Id" }
        version: { type: integer, minimum: 1, maximum: 9223372036854775807 }
`

type match struct {
	ID      string               `json:"id"`
	Version contract.WholeNumber `json:"version"`
}

func TestDecodeTakesOnlyWhatTheComponentAllows(t *testing.T) {
	t.Parallel()

	schema, err := contract.LoadComponent(write(t, "openapi.yaml", document), "Match")
	if err != nil {
		t.Fatal(err)
	}

	for body, want := range map[string]match{
		`{"id": "a", "version": 3}`:                   {"a", 3},
		`{"id": "a", "version": 3.0}`:                 {"a", 3},
		`{"id": "a", "version": 3e0}`:                 {"a", 3},
		`{"id": "a", "version": 9223372036854775807}`: {"a", 1<<63 - 1},
	} {
		var got match
		if err := schema.Decode([]byte(body), &got); err != nil || got != want {
			t.Errorf("Decode(%s) = %+v, %v, want %+v", body, got, err, want)
		}
	}

	for _, body := range []string{
		``, `{`, `null`, `{"id": "a"}`, `{"id": "", "version": 1}`, `{"id": "a", "version": 0}`, `{"id": "a", "version": 1.5}`,
		`{"id": "a", "version": "1"}`, `{"id": "a", "version": 9223372036854775808}`, `{"id": "a", "version": 1, "extra": 1}`,
		`{"id": "a", "id": "b", "version": 1}`, "{\"id\": \"\xff\", \"version\": 1}",
	} {
		var got match
		if err := schema.Decode([]byte(body), &got); err == nil {
			t.Errorf("Decode(%s) = %+v, want an error", body, got)
		}
	}
}

func TestLoadRefusesWhatIsNotASchema(t *testing.T) {
	t.Parallel()

	missing := filepath.Join(t.TempDir(), "missing")
	loads := map[string]func() (*contract.Schema, error){
		"a missing document":  func() (*contract.Schema, error) { return contract.LoadComponent(missing, "Match") },
		"a broken document":   func() (*contract.Schema, error) { return contract.LoadComponent(write(t, "a.yaml", "a: ["), "Match") },
		"a missing component": func() (*contract.Schema, error) { return contract.LoadComponent(write(t, "a.yaml", document), "Team") },
		"a missing file":      func() (*contract.Schema, error) { return contract.LoadFile(missing) },
		"a broken file":       func() (*contract.Schema, error) { return contract.LoadFile(write(t, "a.json", "{")) },
	}
	for name, load := range loads {
		if schema, err := load(); err == nil {
			t.Errorf("%s loaded %v, want an error", name, schema)
		}
	}
}

func TestWholeNumberRefusesWhatIsNotOne(t *testing.T) {
	t.Parallel()

	for _, text := range []string{`1.5`, `"1"`, `null`, `true`, `[1]`, `-9223372036854775809`, `1e400`, `1e99999999999`, ``} {
		var number contract.WholeNumber
		if err := json.Unmarshal([]byte(text), &number); err == nil {
			t.Errorf("%s became %d, want an error", text, number)
		}
	}
}

func write(t *testing.T, name, content string) string {
	t.Helper()

	path := filepath.Join(t.TempDir(), name)
	if err := os.WriteFile(path, []byte(content), 0o600); err != nil {
		t.Fatal(err)
	}

	return path
}
