// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build architecture

package architecture_test

import (
	"fmt"
	"go/ast"
	"go/build"
	"go/constant"
	"go/importer"
	"go/parser"
	"go/token"
	"go/types"
	"io"
	"io/fs"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"slices"
	"strings"
)

const problemPackage = "internal/adapter/httpapi/problem"

var errorResponders = []string{"Error", "NotFound", "NotFoundHandler", "TimeoutHandler"}

type violation struct {
	position string
	call     string
}

// See ADR-0008
func errorResponsesOutsideProblem(root string) ([]violation, error) {
	dirs, err := goPackageDirs(root)
	if err != nil {
		return nil, err
	}

	fset := token.NewFileSet()
	imports := importer.ForCompiler(fset, "gc", exportData)

	var violations []violation
	for _, dir := range dirs {
		rel, err := filepath.Rel(root, dir)
		if err != nil {
			return nil, err
		}
		if filepath.ToSlash(rel) == problemPackage {
			continue
		}

		found, err := errorResponsesIn(root, dir, fset, imports)
		if err != nil {
			return nil, err
		}
		violations = append(violations, found...)
	}

	return violations, nil
}

func exportData(path string) (io.ReadCloser, error) {
	export, err := exec.Command("go", "list", "-export", "-f", "{{.Export}}", path).Output()
	if err != nil {
		return nil, fmt.Errorf("go list -export %s: %w", path, err)
	}

	return os.Open(strings.TrimSpace(string(export)))
}

func goPackageDirs(root string) ([]string, error) {
	var dirs []string
	err := filepath.WalkDir(root, func(path string, entry fs.DirEntry, err error) error {
		if err != nil {
			return err
		}
		if !entry.IsDir() {
			return nil
		}
		if path != root && (entry.Name() == "testdata" || strings.HasPrefix(entry.Name(), ".")) {
			return filepath.SkipDir
		}
		dirs = append(dirs, path)

		return nil
	})

	return dirs, err
}

func errorResponsesIn(root, dir string, fset *token.FileSet, imports types.Importer) ([]violation, error) {
	pkg, err := build.ImportDir(dir, 0)
	if _, empty := err.(*build.NoGoError); empty {
		return nil, nil
	}
	if err != nil {
		return nil, err
	}

	files := make([]*ast.File, 0, len(pkg.GoFiles))
	for _, name := range pkg.GoFiles {
		file, err := parser.ParseFile(fset, filepath.Join(dir, name), nil, parser.SkipObjectResolution)
		if err != nil {
			return nil, err
		}
		files = append(files, file)
	}

	info := &types.Info{
		Types: map[ast.Expr]types.TypeAndValue{},
		Uses:  map[*ast.Ident]types.Object{},
		Defs:  map[*ast.Ident]types.Object{},
	}
	config := types.Config{Importer: imports}
	if _, err := config.Check(pkg.ImportPath, fset, files, info); err != nil {
		return nil, err
	}

	var violations []violation
	report := func(node ast.Node, call string) {
		violations = append(violations, violation{position: relativePosition(root, fset.Position(node.Pos())), call: call})
	}
	for _, file := range files {
		checkFile(file, info, report)
	}

	return violations, nil
}

func checkFile(file *ast.File, info *types.Info, report func(ast.Node, string)) {
	callees := map[ast.Expr]*ast.CallExpr{}
	var forwarded types.Object

	ast.Inspect(file, func(node ast.Node) bool {
		switch node := node.(type) {
		case *ast.FuncDecl:
			forwarded = forwardedStatus(node, info)
		case *ast.CallExpr:
			callees[ast.Unparen(node.Fun)] = node
		case *ast.Ident:
			fn, ok := info.Uses[node].(*types.Func)
			if !ok {
				return true
			}
			if isErrorResponder(fn) {
				report(node, "http."+fn.Name())
			}
		case *ast.SelectorExpr:
			if !isWriteHeader(info.Uses[node.Sel]) {
				return true
			}
			call, called := callees[node]
			if !called {
				report(node, "WriteHeader")

				return true
			}
			status := call.Args[len(call.Args)-1]
			if ident, ok := status.(*ast.Ident); ok && forwarded != nil && info.Uses[ident] == forwarded {
				return true
			}
			if name, errorStatus := writtenStatus(status, info); errorStatus {
				report(call, "WriteHeader("+name+")")
			}
		}

		return true
	})
}

func forwardedStatus(decl *ast.FuncDecl, info *types.Info) types.Object {
	if !isWriteHeader(info.Defs[decl.Name]) {
		return nil
	}
	params := decl.Type.Params.List
	if len(params[0].Names) != 1 {
		return nil
	}

	return info.Defs[params[0].Names[0]]
}

func writtenStatus(status ast.Expr, info *types.Info) (string, bool) {
	value := info.Types[status].Value
	if value == nil {
		return types.ExprString(status), true
	}
	if code, exact := constant.Int64Val(value); exact && code < http.StatusBadRequest {
		return "", false
	}

	return value.ExactString(), true
}

func isErrorResponder(fn *types.Func) bool {
	return isNetHTTP(fn.Pkg()) && fn.Signature().Recv() == nil && slices.Contains(errorResponders, fn.Name())
}

func isWriteHeader(object types.Object) bool {
	fn, ok := object.(*types.Func)
	if !ok || fn.Name() != "WriteHeader" || fn.Signature().Recv() == nil {
		return false
	}
	params, results := fn.Signature().Params(), fn.Signature().Results()
	if params.Len() != 1 || results.Len() != 0 {
		return false
	}
	status, isBasic := params.At(0).Type().(*types.Basic)

	return isBasic && status.Kind() == types.Int
}

func isNetHTTP(pkg *types.Package) bool {
	return pkg != nil && pkg.Path() == "net/http"
}

func relativePosition(root string, position token.Position) string {
	rel, err := filepath.Rel(root, position.Filename)
	if err != nil {
		rel = position.Filename
	}
	position.Filename = filepath.ToSlash(rel)

	return position.String()
}
