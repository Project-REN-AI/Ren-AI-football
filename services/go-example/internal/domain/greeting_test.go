// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain_test

import (
	"errors"
	"testing"

	"github.com/Project-REN-AI/Ren-AI-football/services/go-example/internal/domain"
)

func TestGreetAddressesTheName(t *testing.T) {
	t.Parallel()

	greeting, err := domain.Greet("Ren Football")
	if err != nil {
		t.Fatalf("Greet(%q) returned error %v", "Ren Football", err)
	}

	if greeting != "Hello, Ren Football!" {
		t.Errorf("Greet(%q) = %q, want %q", "Ren Football", greeting, "Hello, Ren Football!")
	}
}

func TestGreetRejectsABlankNameWithItsProblemCode(t *testing.T) {
	t.Parallel()

	_, err := domain.Greet("  ")

	var domainErr *domain.DomainError
	if !errors.As(err, &domainErr) {
		t.Fatalf("Greet(%q) error = %v, want a *DomainError", "  ", err)
	}

	if domainErr.Code() != "example.blank-name" {
		t.Errorf("Code() = %q, want %q", domainErr.Code(), "example.blank-name")
	}
}
