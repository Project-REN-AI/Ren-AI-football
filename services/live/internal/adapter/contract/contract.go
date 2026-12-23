// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

// Package contract reads what other services answer only as the schemas of
// contracts/ allow.
package contract

import (
	"bytes"
	"encoding/json/v2"
	"fmt"
	"os"
	"path/filepath"

	"github.com/santhosh-tekuri/jsonschema/v6"
	"go.yaml.in/yaml/v3"
)

// Schema is one schema of contracts/. It is safe for concurrent use.
type Schema struct {
	compiled *jsonschema.Schema
}

// LoadComponent returns the schema called component of the OpenAPI document
// at path.
func LoadComponent(path, component string) (*Schema, error) {
	content, err := os.ReadFile(path)
	if err != nil {
		return nil, err
	}

	var document any
	if err := yaml.Unmarshal(content, &document); err != nil {
		return nil, fmt.Errorf("parse %s: %w", path, err)
	}

	return compile(path, "#/components/schemas/"+component, document)
}

// LoadFile returns the JSON Schema at path.
func LoadFile(path string) (*Schema, error) {
	content, err := os.ReadFile(path)
	if err != nil {
		return nil, err
	}

	document, err := jsonschema.UnmarshalJSON(bytes.NewReader(content))
	if err != nil {
		return nil, fmt.Errorf("parse %s: %w", path, err)
	}

	return compile(path, "", document)
}

func compile(path, fragment string, document any) (*Schema, error) {
	absolute, err := filepath.Abs(path)
	if err != nil {
		return nil, err
	}

	compiler := jsonschema.NewCompiler()
	if err := compiler.AddResource(absolute, document); err != nil {
		return nil, fmt.Errorf("read %s: %w", path, err)
	}

	compiled, err := compiler.Compile(absolute + fragment)
	if err != nil {
		return nil, fmt.Errorf("compile %s: %w", path, err)
	}

	return &Schema{compiled: compiled}, nil
}

// Decode fills target, a pointer, with the JSON document body, or returns why
// body is not one the schema allows.
func (s *Schema) Decode(body []byte, target any) error {
	instance, err := jsonschema.UnmarshalJSON(bytes.NewReader(body))
	if err != nil {
		return err
	}

	if err := s.compiled.Validate(instance); err != nil {
		return err
	}

	return json.Unmarshal(body, target)
}
