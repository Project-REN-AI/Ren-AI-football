// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build architecture

package architecture_test

import (
	"errors"
	"fmt"
	"go/parser"
	"go/token"
	"io/fs"
	"path/filepath"
	"slices"
	"strconv"
	"strings"
	"testing"
)

const (
	modulePath    = "github.com/Project-REN-AI/Ren-AI-football/services/go-example"
	acceptanceDir = "acceptance"
)

var publicEdge = []string{
	modulePath + "/internal/app",
	modulePath + "/internal/testsupport",
}

func TestAcceptanceImportsOnlyTheStartupPointAndTheTestSupport(t *testing.T) {
	violations, err := importsPastThePublicEdge(filepath.Join(serviceRoot, acceptanceDir))
	if err != nil {
		t.Fatal(err)
	}

	for _, v := range violations {
		t.Errorf("%s: acceptance/ imports only %q, its own packages, the standard library and third-party packages", v, publicEdge)
	}
}

func TestBlackBoxRuleRejectsEveryOtherServicePackageWhateverTheBuildTagOrImportForm(t *testing.T) {
	got, err := importsPastThePublicEdge("testdata/blackbox")
	if err != nil {
		t.Fatal(err)
	}

	want := []string{
		"forbidden_test.go:8 " + modulePath + "/cmd/go-example",
		"forbidden_test.go:9 " + modulePath + "/internal/adapter/httpapi",
		"forbidden_test.go:10 " + modulePath + "/internal/adapter/httpapi/problem",
		"forbidden_test.go:11 " + modulePath + "/internal/adapter/telemetry",
		"forbidden_test.go:13 " + modulePath + "/internal/application",
		"forbidden_test.go:14 " + modulePath + "/internal/domain",
		"forbidden_test.go:15 " + modulePath + "/internal/domain",
		"nested/steps_integration_test.go:11 " + modulePath + "/acceptanceextra",
		"nested/steps_integration_test.go:12 " + modulePath + "/internal/domain",
		"world.go:6 " + modulePath + "/internal/adapter/httpapi",
	}
	if !slices.Equal(got, want) {
		t.Errorf("violations = %q, want %q", got, want)
	}
}

// See ADR-0014
func importsPastThePublicEdge(dir string) ([]string, error) {
	fset := token.NewFileSet()

	var violations []string
	err := filepath.WalkDir(dir, func(path string, entry fs.DirEntry, err error) error {
		if err != nil {
			return err
		}
		if entry.IsDir() || filepath.Ext(path) != ".go" {
			return nil
		}

		file, err := parser.ParseFile(fset, path, nil, parser.ImportsOnly)
		if err != nil {
			return err
		}

		rel, err := filepath.Rel(dir, path)
		if err != nil {
			return err
		}

		for _, spec := range file.Imports {
			imported, err := strconv.Unquote(spec.Path.Value)
			if err != nil {
				return err
			}
			if isServicePackage(imported) && !slices.Contains(publicEdge, imported) && !isAcceptancePackage(imported) {
				violations = append(violations, fmt.Sprintf("%s:%d %s", filepath.ToSlash(rel), fset.Position(spec.Pos()).Line, imported))
			}
		}

		return nil
	})
	if errors.Is(err, fs.ErrNotExist) {
		return nil, nil
	}

	return violations, err
}

func isAcceptancePackage(path string) bool {
	acceptance := modulePath + "/" + acceptanceDir

	return path == acceptance || strings.HasPrefix(path, acceptance+"/")
}

func isServicePackage(path string) bool {
	return path == modulePath || strings.HasPrefix(path, modulePath+"/")
}
