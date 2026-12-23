// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

// Command main prints, as JSON, the ports of the domain directory given as
// first argument and the types and functions of the test support directory
// given as second. A port is an exported interface with methods that a value
// can have, other than error, which leaves type constraints and any out. Files
// that the go command would not build and test files do not count, and a
// missing directory is empty. A file that does not parse, or a domain whose
// declarations do not type-check, is an error.
package main

import (
	"encoding/json"
	"errors"
	"fmt"
	"go/ast"
	"go/build"
	"go/importer"
	"go/parser"
	"go/token"
	"go/types"
	"io/fs"
	"os"
	"path/filepath"
	"strings"
)

type report struct {
	Ports     []string `json:"ports"`
	Types     []string `json:"types"`
	Functions []string `json:"functions"`
}

func main() {
	if err := run(os.Args[1:]); err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
}

func run(args []string) error {
	if len(args) != 2 {
		return errors.New("usage: go-ports <domain directory> <test support directory>")
	}

	ports, err := portsUnder(args[0])
	if err != nil {
		return err
	}

	typeNames, functionNames, err := declaredUnder(args[1])
	if err != nil {
		return err
	}

	return json.NewEncoder(os.Stdout).Encode(report{Ports: ports, Types: typeNames, Functions: functionNames})
}

func portsUnder(root string) ([]string, error) {
	fset := token.NewFileSet()

	packages, err := parsePackages(fset, root)
	if err != nil {
		return nil, err
	}

	config := types.Config{Importer: importer.ForCompiler(fset, "source", nil), IgnoreFuncBodies: true}
	ports := []string{}

	for dir, files := range packages {
		checked, err := config.Check(dir, fset, files, nil)
		if err != nil {
			return nil, err
		}

		for _, name := range checked.Scope().Names() {
			declared, ok := checked.Scope().Lookup(name).(*types.TypeName)
			if ok && declared.Exported() && isPort(declared.Type()) {
				ports = append(ports, name)
			}
		}
	}

	return ports, nil
}

func isPort(declared types.Type) bool {
	definition, ok := declared.Underlying().(*types.Interface)
	predeclaredError := types.Universe.Lookup("error").Type().Underlying()

	return ok && definition.IsMethodSet() && definition.NumMethods() > 0 && !types.Identical(definition, predeclaredError)
}

func declaredUnder(root string) (typeNames, functionNames []string, err error) {
	packages, err := parsePackages(token.NewFileSet(), root)
	if err != nil {
		return nil, nil, err
	}

	typeNames, functionNames = []string{}, []string{}

	for _, files := range packages {
		for _, file := range files {
			for _, declaration := range file.Decls {
				switch declaration := declaration.(type) {
				case *ast.FuncDecl:
					if declaration.Recv == nil {
						functionNames = append(functionNames, declaration.Name.Name)
					}
				case *ast.GenDecl:
					for _, spec := range declaration.Specs {
						if spec, ok := spec.(*ast.TypeSpec); ok {
							typeNames = append(typeNames, spec.Name.Name)
						}
					}
				}
			}
		}
	}

	return typeNames, functionNames, nil
}

func parsePackages(fset *token.FileSet, root string) (map[string][]*ast.File, error) {
	packages := map[string][]*ast.File{}

	err := filepath.WalkDir(root, func(path string, entry fs.DirEntry, err error) error {
		if err != nil {
			return err
		}

		if entry.IsDir() && entry.Name() == "testdata" {
			return filepath.SkipDir
		}

		if entry.IsDir() || filepath.Ext(path) != ".go" || strings.HasSuffix(path, "_test.go") {
			return nil
		}

		dir, name := filepath.Split(path)

		built, err := build.Default.MatchFile(dir, name)
		if err != nil || !built {
			return err
		}

		file, err := parser.ParseFile(fset, path, nil, parser.SkipObjectResolution)
		if err != nil {
			return err
		}

		packages[dir] = append(packages[dir], file)

		return nil
	})
	if errors.Is(err, fs.ErrNotExist) {
		return packages, nil
	}

	return packages, err
}
