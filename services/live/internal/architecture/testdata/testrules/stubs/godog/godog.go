// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package godog

type Options struct{}

type TestSuite struct{}

func (TestSuite) Run() int { return 0 }

func RunWithOptions(string, func(), Options) int { return 0 }
