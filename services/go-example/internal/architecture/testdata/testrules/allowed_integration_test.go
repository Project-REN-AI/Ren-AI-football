// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package testrules_test

import (
	"testing"

	"github.com/testcontainers/testcontainers-go"
)

func TestAllowed(t *testing.T) {
	_ = testcontainers.Container{}
}
