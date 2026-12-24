// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import "time"

// DeliveryStage is which delivery of a MatchEvent this is: the first one, or one
// of the retries that follow a failure, each after a longer Delay. The events of
// one stage never wait for those of another.
type DeliveryStage int

const (
	// FirstDelivery is the stage of an event that never failed.
	FirstDelivery DeliveryStage = iota
	// FirstRetry is the stage of an event that failed once.
	FirstRetry
	// SecondRetry is the stage of an event that failed twice.
	SecondRetry
	// LastRetry is the stage whose failure is final.
	LastRetry
)

var deliveryStages = [...]struct {
	name  string
	delay time.Duration
}{
	FirstDelivery: {name: "main"},
	FirstRetry:    {name: "retry-1s", delay: time.Second},
	SecondRetry:   {name: "retry-10s", delay: 10 * time.Second},
	LastRetry:     {name: "retry-60s", delay: time.Minute},
}

// DeliveryStages returns every DeliveryStage, in order.
func DeliveryStages() []DeliveryStage {
	return []DeliveryStage{FirstDelivery, FirstRetry, SecondRetry, LastRetry}
}

// String returns the name of s.
func (s DeliveryStage) String() string {
	return deliveryStages[s].name
}

// Delay returns how long after its last failure an event is delivered at s.
func (s DeliveryStage) Delay() time.Duration {
	return deliveryStages[s].delay
}

// Attempts returns how many times an event was tried once its delivery at s ends.
func (s DeliveryStage) Attempts() int {
	return int(s) + 1
}

// Next returns the stage of an event that failed at s, and false when none is left.
func (s DeliveryStage) Next() (DeliveryStage, bool) {
	return s + 1, s < LastRetry
}
