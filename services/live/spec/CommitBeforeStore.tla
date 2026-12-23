SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
------------------------- MODULE CommitBeforeStore -------------------------
EXTENDS IdempotentConsumer

CommittableBeforeStoring == {"received", "settled"}

=============================================================================
