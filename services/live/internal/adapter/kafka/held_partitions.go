// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package kafka

import (
	"context"
	"errors"
	"time"

	"github.com/twmb/franz-go/pkg/kgo"
)

const heldRetryInterval = 15 * time.Second

type heldPartitions struct {
	client  *kgo.Client
	records map[int32]*kgo.Record
	retryAt time.Time
}

func (h *heldPartitions) has(partition int32) bool {
	return h.records[partition] != nil
}

func (h *heldPartitions) hold(record *kgo.Record) {
	if len(h.records) == 0 {
		h.retryAt = time.Now().Add(heldRetryInterval)
	}

	h.records[record.Partition] = record
	h.client.PauseFetchPartitions(map[string][]int32{MatchEventsTopic: {record.Partition}})
}

func (h *heldPartitions) poll(ctx context.Context) kgo.Fetches {
	if len(h.records) == 0 {
		return h.client.PollFetches(ctx)
	}

	if !time.Now().Before(h.retryAt) {
		h.release()

		return h.client.PollFetches(ctx)
	}

	ctx, cancel := context.WithDeadline(ctx, h.retryAt)
	defer cancel()

	fetches := h.client.PollFetches(ctx)
	if errors.Is(fetches.Err0(), context.DeadlineExceeded) {
		return nil
	}

	return fetches
}

func (h *heldPartitions) release() {
	offsets := make(map[int32]kgo.EpochOffset, len(h.records))
	partitions := make([]int32, 0, len(h.records))

	for partition, record := range h.records {
		offsets[partition] = kgo.EpochOffset{Epoch: record.LeaderEpoch, Offset: record.Offset}
		partitions = append(partitions, partition)
	}

	h.client.SetOffsets(map[string]map[int32]kgo.EpochOffset{MatchEventsTopic: offsets})
	h.client.ResumeFetchPartitions(map[string][]int32{MatchEventsTopic: partitions})
	clear(h.records)
}
