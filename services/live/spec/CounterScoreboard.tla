SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
------------------------- MODULE CounterScoreboard -------------------------
EXTENDS IdempotentConsumer

CounterAfterWrite(count) == count + 1

=============================================================================
