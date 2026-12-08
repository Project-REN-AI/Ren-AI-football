// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build architecture

package architecture_test

import (
	"bufio"
	"go/build/constraint"
	"io/fs"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"testing"
)

const (
	integrationTag    = "integration"
	integrationSuffix = "_integration_test.go"
)

func TestIntegrationTestsLiveInIntegrationFilesWithTheBuildTag(t *testing.T) {
	misplaced, err := misplacedIntegrationTests(serviceRoot)
	if err != nil {
		t.Fatal(err)
	}

	for _, file := range misplaced {
		t.Errorf("%s: an integration test is a *_integration_test.go file with the build tag integration, and only that", file)
	}
}

func TestCategoryRuleRejectsAnIntegrationSuffixWithoutTheTagAndTheTagWithoutTheSuffix(t *testing.T) {
	misplaced, err := misplacedIntegrationTests("testdata/categories")
	if err != nil {
		t.Fatal(err)
	}

	want := []string{"tagged.go", "tagged_test.go", "untagged_integration_test.go"}
	if !slices.Equal(misplaced, want) {
		t.Errorf("misplaced = %q, want %q", misplaced, want)
	}
}

// See ADR-0015
func misplacedIntegrationTests(root string) ([]string, error) {
	var misplaced []string
	err := filepath.WalkDir(root, func(path string, entry fs.DirEntry, err error) error {
		if err != nil {
			return err
		}
		if entry.IsDir() {
			if path != root && (entry.Name() == "testdata" || strings.HasPrefix(entry.Name(), ".")) {
				return filepath.SkipDir
			}

			return nil
		}
		if filepath.Ext(path) != ".go" {
			return nil
		}

		tagged, err := requiresIntegrationTag(path)
		if err != nil {
			return err
		}
		if tagged != strings.HasSuffix(entry.Name(), integrationSuffix) {
			rel, err := filepath.Rel(root, path)
			if err != nil {
				return err
			}
			misplaced = append(misplaced, filepath.ToSlash(rel))
		}

		return nil
	})

	return misplaced, err
}

func requiresIntegrationTag(path string) (bool, error) {
	file, err := os.Open(path)
	if err != nil {
		return false, err
	}
	defer func() { _ = file.Close() }()

	scanner := bufio.NewScanner(file)
	for scanner.Scan() {
		line := scanner.Text()
		if strings.HasPrefix(line, "package ") {
			break
		}
		if !constraint.IsGoBuild(line) {
			continue
		}
		expr, err := constraint.Parse(line)
		if err != nil {
			return false, err
		}

		return !expr.Eval(func(tag string) bool { return tag != integrationTag }), nil
	}

	return false, scanner.Err()
}
