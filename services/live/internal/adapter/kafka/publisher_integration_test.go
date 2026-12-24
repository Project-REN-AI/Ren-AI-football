// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

//go:build integration

package kafka_test

import (
	"context"
	"encoding/json/v2"
	"errors"
	"fmt"
	"net"
	"reflect"
	"slices"
	"strconv"
	"sync"
	"testing"
	"time"

	"github.com/moby/moby/api/types/container"
	"github.com/moby/moby/api/types/network"
	"github.com/moby/moby/client"
	"github.com/testcontainers/testcontainers-go"
	"github.com/twmb/franz-go/pkg/kadm"
	"github.com/twmb/franz-go/pkg/kgo"
	"github.com/twmb/franz-go/pkg/kmsg"

	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/clock"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/adapter/kafka"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/domain"
	"github.com/Project-REN-AI/Ren-AI-football/services/live/internal/testsupport"
)

const (
	startDeadline    = time.Minute
	readDeadline     = 15 * time.Second
	publishTimeout   = 2 * time.Second
	recoveryDeadline = 30 * time.Second
)

var errTopicStillThere = errors.New("the topic is still there")

func TestPublisher(t *testing.T) {
	t.Parallel()

	broker := startBroker(t)
	publisher := newPublisher(t, broker.address)
	replays := &testsupport.FakeReplayIDGenerator{}

	t.Run("gives its configs to a topic that exists with others", func(t *testing.T) {
		broker.createTopic(t, map[string]*string{"retention.ms": new("1000"), "cleanup.policy": new("compact")})

		publish(t, publisher, eventOf(replays.NewReplayID(), 1))
		broker.expectTopic(t, kafka.MatchEventsTopic)
	})

	t.Run("creates the topic with its configs and publishes again once the topic is gone", func(t *testing.T) {
		broker.deleteTopic(t, kafka.MatchEventsTopic)

		events := publishConcurrently(t, publisher, replays)

		broker.expectTopic(t, kafka.MatchEventsTopic)
		broker.expectEachInOrder(t, events)
	})

	t.Run("publishes again once another client recreates the topic", func(t *testing.T) {
		broker.deleteTopic(t, kafka.MatchEventsTopic)
		broker.createTopic(t, nil)

		events := publishConcurrently(t, publisher, replays)

		broker.expectTopic(t, kafka.MatchEventsTopic)
		broker.expectEachInOrder(t, events)
	})

	t.Run("publishes the message of the contract", func(t *testing.T) {
		event := eventOf(replays.NewReplayID(), 12)
		publish(t, publisher, event)

		value, err := json.Marshal(event)
		if err != nil {
			t.Fatal(err)
		}

		got := broker.messages(t, kafka.MatchEventsTopic, string(event.Replay))
		if len(got) != 1 {
			t.Fatalf("messages = %d, want 1", len(got))
		}

		if string(got[0].Key) != string(event.Replay) || string(got[0].Value) != string(value) {
			t.Errorf("message = %s: %s, want %s: %s", got[0].Key, got[0].Value, event.Replay, value)
		}

		if headers := got[0].Headers; len(headers) != 2 || !reflect.DeepEqual(headers[0], kgo.RecordHeader{Key: "index", Value: []byte("12")}) || headers[1].Key != "traceparent" {
			t.Errorf("headers = %v, want the index 12 and a traceparent", headers)
		}
	})

	t.Run("loses no event it published around those given up before they were sent", func(t *testing.T) {
		replay := replays.NewReplayID()
		canceled, cancel := context.WithCancel(t.Context())
		cancel()

		var want []int

		for index := 1; index <= 9; index += 2 {
			publish(t, publisher, eventOf(replay, index))
			want = append(want, index)

			if err := publisher.Publish(canceled, eventOf(replay, index+1)); !isUnavailable(err) {
				t.Errorf("Publish() = %v with a canceled context, want %s", err, domain.DependencyUnavailableCode)
			}
		}

		got := slices.DeleteFunc(broker.indexes(t, replay), func(index int) bool { return index%2 == 0 })
		if !slices.Equal(got, want) {
			t.Errorf("published = %v, want %v", got, want)
		}
	})

	t.Run("returns at the deadline of each event while the broker is out, whatever the deadline of the others", func(t *testing.T) {
		publish(t, publisher, eventOf(replayID, 1))
		broker.pause(t)

		patient, cancel := context.WithCancel(t.Context())

		var patients, others sync.WaitGroup

		for range 5 {
			patients.Go(func() { _ = publisher.Publish(patient, eventOf(replayID, 1)) })
			others.Go(func() { expectUnavailableAtTheDeadline(t, publishing(publisher)) })
		}

		others.Wait()
		cancel()
		patients.Wait()
		broker.unpause(t)
	})

	t.Run("is a MatchEventPublisher", func(t *testing.T) {
		testsupport.MatchEventPublisherContract(t, testsupport.PublisherOnBroker{
			Publisher: publisher,
			Published: broker.events,
			Stop:      broker.pause,
			Start:     broker.unpause,
		})
	})

	t.Run("is a MatchEventRepublisher", func(t *testing.T) {
		testsupport.MatchEventRepublisherContract(t, testsupport.RepublisherOnBroker{
			Republisher: publisher,
			Clock:       clock.System{},
			Messages:    broker.published,
			Stop:        broker.pause,
			Start:       broker.unpause,
		})
	})
}

func eventOf(replay domain.ReplayID, index int) domain.MatchEvent {
	return domain.MatchEvent{Replay: replay, Index: index, TotalEvents: 12, Period: 1, Type: domain.EventPeriodStart, Team: domain.SideHome}
}

func publish(t *testing.T, publisher *kafka.Publisher, event domain.MatchEvent) {
	t.Helper()

	testsupport.Eventually(t, recoveryDeadline, func(ctx context.Context) error {
		ctx, cancel := context.WithTimeout(ctx, publishTimeout)
		defer cancel()

		if err := publisher.Publish(ctx, event); err != nil {
			return errors.Join(err, errors.Unwrap(err))
		}

		return nil
	})
}

func publishConcurrently(t *testing.T, publisher *kafka.Publisher, ids *testsupport.FakeReplayIDGenerator) map[domain.ReplayID]int {
	t.Helper()

	const (
		replays = 8
		events  = 20
	)

	published := map[domain.ReplayID]int{}
	for range replays {
		published[ids.NewReplayID()] = events
	}

	t.Run("concurrently", func(t *testing.T) {
		for replay := range published {
			t.Run(string(replay), func(t *testing.T) {
				t.Parallel()

				for index := range events {
					publish(t, publisher, eventOf(replay, index+1))
				}
			})
		}
	})

	return published
}

type broker struct {
	address     string
	containerID string
	docker      client.APIClient
	client      *kgo.Client
	admin       *kadm.Client
}

func startBroker(t *testing.T) *broker {
	t.Helper()

	address := unusedAddress(t)

	_, port, err := net.SplitHostPort(address)
	if err != nil {
		t.Fatal(err)
	}

	running, err := testcontainers.Run(
		t.Context(), testsupport.ComposeImage(t, "kafka"),
		testcontainers.WithEnv(map[string]string{
			"KAFKA_NODE_ID":                                  "1",
			"KAFKA_PROCESS_ROLES":                            "broker,controller",
			"KAFKA_LISTENERS":                                "PLAINTEXT://:9092,CONTROLLER://:9093",
			"KAFKA_ADVERTISED_LISTENERS":                     "PLAINTEXT://" + address,
			"KAFKA_CONTROLLER_LISTENER_NAMES":                "CONTROLLER",
			"KAFKA_LISTENER_SECURITY_PROTOCOL_MAP":           "CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT",
			"KAFKA_CONTROLLER_QUORUM_VOTERS":                 "1@localhost:9093",
			"KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR":         "1",
			"KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR": "1",
			"KAFKA_TRANSACTION_STATE_LOG_MIN_ISR":            "1",
			"KAFKA_HEAP_OPTS":                                "-Xms384m -Xmx384m",
			"KAFKA_LOG_RETENTION_CHECK_INTERVAL_MS":          "2000",
			"KAFKA_LOG_INITIAL_TASK_DELAY_MS":                "1000",
		}),
		testcontainers.WithExposedPorts("9092/tcp"),
		testcontainers.WithHostConfigModifier(func(config *container.HostConfig) {
			config.PortBindings = network.PortMap{network.MustParsePort("9092/tcp"): {{HostPort: port}}}
		}),
	)
	testcontainers.CleanupContainer(t, running)

	if err != nil {
		t.Fatalf("start kafka: %v", err)
	}

	docker, err := testcontainers.NewDockerClientWithOpts(t.Context())
	if err != nil {
		t.Fatalf("docker client: %v", err)
	}

	t.Cleanup(func() { _ = docker.Close() })

	reader, err := kgo.NewClient(kgo.SeedBrokers(address))
	if err != nil {
		t.Fatal(err)
	}

	t.Cleanup(reader.Close)
	testsupport.Eventually(t, startDeadline, func(ctx context.Context) error { return reader.Ping(ctx) })

	return &broker{address: address, containerID: running.GetContainerID(), docker: docker, client: reader, admin: kadm.NewClient(reader)}
}

func (b *broker) pause(t *testing.T) {
	t.Helper()

	if _, err := b.docker.ContainerPause(t.Context(), b.containerID, client.ContainerPauseOptions{}); err != nil {
		t.Fatalf("pause kafka: %v", err)
	}
}

func (b *broker) unpause(t *testing.T) {
	t.Helper()

	if _, err := b.docker.ContainerUnpause(t.Context(), b.containerID, client.ContainerUnpauseOptions{}); err != nil {
		t.Fatalf("unpause kafka: %v", err)
	}
}

func (b *broker) createTopic(t *testing.T, configs map[string]*string) {
	t.Helper()

	if _, err := b.admin.CreateTopic(t.Context(), 3, 1, configs, kafka.MatchEventsTopic); err != nil {
		t.Fatalf("create the topic: %v", err)
	}
}

func (b *broker) deleteTopic(t *testing.T, topic string) {
	t.Helper()

	if _, err := b.admin.DeleteTopic(t.Context(), topic); err != nil {
		t.Fatalf("delete the topic: %v", err)
	}

	testsupport.Eventually(t, readDeadline, func(ctx context.Context) error {
		topics, err := b.admin.ListTopics(ctx)
		if err != nil {
			return err
		}

		if topics.Has(topic) {
			return errTopicStillThere
		}

		return nil
	})
}

func (b *broker) expectTopic(t *testing.T, topic string) {
	t.Helper()

	topics, err := b.admin.ListTopics(t.Context(), topic)
	if err != nil {
		t.Fatal(err)
	}

	partitions := topics[topic].Partitions
	if len(partitions) != 3 || partitions.NumReplicas() != 1 {
		t.Errorf("%s has %d partitions of %d replicas, want 3 of 1", topic, len(partitions), partitions.NumReplicas())
	}

	described, err := b.admin.DescribeTopicConfigs(t.Context(), topic)
	if err != nil {
		t.Fatal(err)
	}

	resource, err := described.On(topic, nil)
	if err != nil || resource.Err != nil {
		t.Fatalf("describe the topic: %v", errors.Join(err, resource.Err))
	}

	got := map[string]string{}

	for _, config := range resource.Configs {
		if config.Source == kmsg.ConfigSourceDynamicTopicConfig {
			got[config.Key] = config.MaybeValue()
		}
	}

	want := map[string]string{"cleanup.policy": "delete", "retention.ms": "86400000", "segment.ms": "3600000", "min.insync.replicas": "1", "max.message.bytes": "2096128"}
	if topic != kafka.MatchEventsTopic {
		want["retention.ms"], want["max.message.bytes"] = "604800000", "2097152"
	}

	if !reflect.DeepEqual(got, want) {
		t.Errorf("configs of %s = %v, want %v", topic, got, want)
	}
}

func (b *broker) expectEachInOrder(t *testing.T, events map[domain.ReplayID]int) {
	t.Helper()

	for replay, total := range events {
		want := make([]int, total)
		for position := range want {
			want[position] = position + 1
		}

		if got := slices.Compact(b.indexes(t, replay)); !slices.Equal(got, want) {
			t.Errorf("published of %s = %v, want %v", replay, got, want)
		}
	}
}

func (b *broker) messages(t *testing.T, topic, key string) []*kgo.Record {
	t.Helper()

	ends, err := b.admin.ListEndOffsets(t.Context(), topic)
	if err != nil || ends.Error() != nil {
		t.Fatalf("list the end offsets: %v", errors.Join(err, ends.Error()))
	}

	unread := map[int32]int64{}

	ends.Each(func(end kadm.ListedOffset) {
		if end.Offset > 0 {
			unread[end.Partition] = end.Offset
		}
	})

	consumer, err := kgo.NewClient(kgo.SeedBrokers(b.address), kgo.ConsumeTopics(topic), kgo.ConsumeResetOffset(kgo.NewOffset().AtStart()))
	if err != nil {
		t.Fatal(err)
	}
	defer consumer.Close()

	ctx, cancel := context.WithTimeout(t.Context(), readDeadline)
	defer cancel()

	var messages []*kgo.Record

	for len(unread) > 0 {
		fetches := consumer.PollFetches(ctx)
		if err := fetches.Err(); err != nil {
			t.Fatalf("read the topic, partitions unread %v: %v", unread, err)
		}

		fetches.EachRecord(func(record *kgo.Record) {
			if string(record.Key) == key {
				messages = append(messages, record)
			}

			if record.Offset+1 >= unread[record.Partition] {
				delete(unread, record.Partition)
			}
		})
	}

	return messages
}

func (b *broker) published(t *testing.T, key string) []domain.MatchEventMessage {
	t.Helper()

	var published []domain.MatchEventMessage
	for _, message := range b.messages(t, kafka.MatchEventsTopic, key) {
		published = append(published, domain.MatchEventMessage{
			Key: string(message.Key), Index: header(message, "index"), Value: message.Value, PublishedAt: message.Timestamp.UTC(),
		})
	}

	return published
}

func (b *broker) indexes(t *testing.T, replay domain.ReplayID) []int {
	t.Helper()

	var indexes []int

	for _, message := range b.messages(t, kafka.MatchEventsTopic, string(replay)) {
		index, err := strconv.Atoi(string(message.Headers[0].Value))
		if err != nil {
			t.Fatal(fmt.Errorf("index of a message: %w", err))
		}

		indexes = append(indexes, index)
	}

	return indexes
}

func (b *broker) events(t *testing.T, replay domain.ReplayID) []domain.MatchEvent {
	t.Helper()

	var events []domain.MatchEvent

	for _, message := range b.messages(t, kafka.MatchEventsTopic, string(replay)) {
		var event domain.MatchEvent
		if err := json.Unmarshal(message.Value, &event); err != nil {
			t.Fatal(err)
		}

		events = append(events, event)
	}

	return events
}
