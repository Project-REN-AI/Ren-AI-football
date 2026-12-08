// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testrules_test

import (
	"testing"
	"time"

	golangmock "github.com/golang/mock/gomock"
	"github.com/stretchr/testify/mock"
	"github.com/testcontainers/testcontainers-go"
	"go.uber.org/mock/gomock"
)

func TestForbidden(t *testing.T) {
	time.Sleep(time.Millisecond)

	_ = golangmock.Controller{}
	_ = gomock.Controller{}
	_ = mock.Mock{}
	_ = testcontainers.Container{}
}
