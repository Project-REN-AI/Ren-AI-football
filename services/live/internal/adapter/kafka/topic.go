// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package kafka

import (
	"context"
	"errors"
	"fmt"
	"sync/atomic"

	"github.com/twmb/franz-go/pkg/kadm"
	"github.com/twmb/franz-go/pkg/kerr"
	"github.com/twmb/franz-go/pkg/kgo"
)

// MatchEventsTopic is the topic of the MatchEvents of every Replay.
const MatchEventsTopic = "live.match.events"

const (
	topicPartitions        = 3
	topicReplicationFactor = 1
)

func topicConfigs() map[string]*string {
	return map[string]*string{
		"cleanup.policy":      new("delete"),
		"retention.ms":        new("86400000"),
		"segment.ms":          new("3600000"),
		"min.insync.replicas": new("1"),
	}
}

type topicState struct {
	ensured   bool
	recreated bool
}

type topic struct {
	client *kgo.Client
	admin  *kadm.Client
	turn   chan struct{}
	state  atomic.Pointer[topicState]
}

func newTopic(client *kgo.Client) *topic {
	t := &topic{client: client, admin: kadm.NewClient(client), turn: make(chan struct{}, 1)}
	t.state.Store(&topicState{})

	return t
}

func (t *topic) ensure(ctx context.Context) (*topicState, error) {
	if state := t.state.Load(); state.ensured {
		return state, nil
	}

	select {
	case t.turn <- struct{}{}:
	case <-ctx.Done():
		return nil, ctx.Err()
	}

	type result struct {
		state *topicState
		err   error
	}

	done := make(chan result, 1)

	go func() {
		defer func() { <-t.turn }()

		state, err := t.converge(ctx)
		done <- result{state: state, err: err}
	}()

	select {
	case got := <-done:
		return got.state, got.err
	case <-ctx.Done():
		return nil, ctx.Err()
	}
}

func (t *topic) forget(failed *topicState, recreated bool) {
	t.state.CompareAndSwap(failed, &topicState{recreated: recreated})
}

func (t *topic) converge(ctx context.Context) (*topicState, error) {
	state := t.state.Load()
	if state.ensured {
		return state, nil
	}

	created, err := t.create(ctx)
	if err != nil {
		return nil, fmt.Errorf("ensure topic %s: %w", MatchEventsTopic, err)
	}

	// The broker may silently drop what is produced after a purge of a topic it still knows:
	// https://pkg.go.dev/github.com/twmb/franz-go/pkg/kgo#Client.PurgeTopicsFromClient
	if created || state.recreated {
		t.client.PurgeTopicsFromClient(MatchEventsTopic)
	}

	ensured := &topicState{ensured: true}
	t.state.Store(ensured)

	return ensured, nil
}

func (t *topic) create(ctx context.Context) (bool, error) {
	_, err := t.admin.CreateTopic(ctx, topicPartitions, topicReplicationFactor, topicConfigs(), MatchEventsTopic)
	if !errors.Is(err, kerr.TopicAlreadyExists) {
		return err == nil, err
	}

	var configs []kadm.AlterConfig
	for name, value := range topicConfigs() {
		configs = append(configs, kadm.AlterConfig{Op: kadm.SetConfig, Name: name, Value: value})
	}

	altered, err := t.admin.AlterTopicConfigs(ctx, configs, MatchEventsTopic)
	if err != nil {
		return false, err
	}

	_, err = altered.On(MatchEventsTopic, func(response *kadm.AlterConfigsResponse) error { return response.Err })

	return false, err
}
