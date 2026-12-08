// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package testsupport

import (
	"context"
	"slices"
	"sync"
)

// FakeGreetingStore is an in-memory domain.GreetingStore that keeps every
// saved message in save order. It is safe for concurrent use.
type FakeGreetingStore struct {
	mu       sync.Mutex
	messages []string
}

// NewFakeGreetingStore returns an empty FakeGreetingStore.
func NewFakeGreetingStore() *FakeGreetingStore {
	return &FakeGreetingStore{}
}

// Save appends message to the store.
func (s *FakeGreetingStore) Save(_ context.Context, message string) error {
	s.mu.Lock()
	defer s.mu.Unlock()

	s.messages = append(s.messages, message)

	return nil
}

// Messages returns a copy of the saved messages in save order.
func (s *FakeGreetingStore) Messages(context.Context) ([]string, error) {
	s.mu.Lock()
	defer s.mu.Unlock()

	return slices.Clone(s.messages), nil
}
