// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import (
	cryptorand "crypto/rand"
	"math/rand"
	randv2 "math/rand/v2"
	"time"
)

func Forbidden() {
	_ = time.Now()
	_ = time.Since(time.Time{})
	_ = time.Until(time.Time{})
	_ = time.After(time.Second)
	_ = time.Tick(time.Second)
	_ = time.NewTimer(time.Second)
	_ = time.NewTicker(time.Second)
	_ = time.AfterFunc(time.Second, func() {})
	_ = rand.Int()
	_ = randv2.Int()
	_ = cryptorand.Reader
	time.Sleep(time.Second)
}
