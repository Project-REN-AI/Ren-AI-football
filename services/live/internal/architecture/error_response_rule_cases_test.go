// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build architecture

package architecture_test

import (
	"slices"
	"testing"
)

const serviceRoot = "../.."

func TestErrorResponsesComeOnlyFromTheProblemPackage(t *testing.T) {
	violations, err := errorResponsesOutsideProblem(serviceRoot)
	if err != nil {
		t.Fatal(err)
	}

	for _, v := range violations {
		t.Errorf("%s: error response written outside %s: %s", v.position, problemPackage, v.call)
	}
}

func TestRuleRejectsErrorResponsesWrittenOutsideTheProblemPackage(t *testing.T) {
	violations, err := errorResponsesOutsideProblem("testdata/service")
	if err != nil {
		t.Fatal(err)
	}

	got := make([]string, 0, len(violations))
	for _, v := range violations {
		got = append(got, v.position+" "+v.call)
	}

	want := []string{
		"internal/adapter/dotted/dotted.go:8:2 http.Error",
		"internal/adapter/httpapi/handler.go:15:7 http.Error",
		"internal/adapter/httpapi/handler.go:19:10 http.Error",
		"internal/adapter/httpapi/handler.go:23:7 http.NotFound",
		"internal/adapter/httpapi/handler.go:27:2 WriteHeader(422)",
		"internal/adapter/httpapi/handler.go:31:2 WriteHeader(418)",
		"internal/adapter/httpapi/handler.go:35:2 WriteHeader(status)",
		"internal/adapter/httpapi/handler.go:61:7 http.Error",
		"internal/adapter/httpapi/handler.go:62:2 WriteHeader(500)",
		"internal/adapter/httpapi/handler.go:66:18 http.Error",
		"internal/adapter/httpapi/handler.go:71:11 WriteHeader",
		"internal/adapter/httpapi/handler.go:76:2 WriteHeader(502)",
		"internal/adapter/httpapi/handler.go:80:29 http.NotFoundHandler",
		"internal/adapter/httpapi/handler.go:80:53 http.TimeoutHandler",
	}
	if !slices.Equal(got, want) {
		t.Errorf("violations = %q, want %q", got, want)
	}
}
