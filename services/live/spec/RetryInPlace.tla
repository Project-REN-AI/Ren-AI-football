SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
---------------------------- MODULE RetryInPlace ----------------------------
EXTENDS IdempotentConsumer

RetryOnTheSameTopic(topic) ==
    /\ At(topic, "failed")
    /\ topic < RetryTopicCount
    /\ MoveTo(topic, "received")
    /\ UNCHANGED <<topicVars, committed, deadLetters, timesCounted, notified>>

=============================================================================
