SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
------------------------- MODULE IdempotentConsumer -------------------------
EXTENDS Naturals, Sequences

CONSTANTS
    Replays,
    Indexes,
    MalformedIndexes,
    RetryTopicCount,
    MaxDisturbances

VARIABLES
    publications,
    uncommitted,
    committed,
    step,
    deadLetters,
    timesCounted,
    notified,
    expiredReplays,
    reprocessing,
    disturbances

topicVars == <<publications, uncommitted>>
rowVars == <<timesCounted, expiredReplays>>
vars == <<topicVars, committed, step, deadLetters, rowVars, notified, reprocessing, disturbances>>

-----------------------------------------------------------------------------

Events == [replay : Replays, index : Indexes]
Messages == [event : Events, publication : Nat \ {0}]

MainTopic == 0
Topics == MainTopic..RetryTopicCount
RetryTopics == Topics \ {MainTopic}

Steps == {"received", "stored", "failed", "settled"}

WellFormed(event) == event.index \notin MalformedIndexes
Expired(event) == event.replay \in expiredReplays
Published(event) == publications[event] > 0
Stored(event) == timesCounted[event] > 0
DeadLettered(event) == \E message \in deadLetters : message.event = event

HasMessage(topic) == uncommitted[topic] # <<>>
CurrentMessage(topic) == Head(uncommitted[topic])
CurrentEvent(topic) == CurrentMessage(topic).event
At(topic, current) == HasMessage(topic) /\ step[topic] = current

-----------------------------------------------------------------------------

Init ==
    /\ publications = [event \in Events |-> 0]
    /\ uncommitted = [topic \in Topics |-> <<>>]
    /\ committed = {}
    /\ step = [topic \in Topics |-> "received"]
    /\ deadLetters = {}
    /\ timesCounted = [event \in Events |-> 0]
    /\ notified = {}
    /\ expiredReplays = {}
    /\ reprocessing = {}
    /\ disturbances = 0

Disturb ==
    /\ disturbances < MaxDisturbances
    /\ disturbances' = disturbances + 1

AppendToMain(event) ==
    /\ publications' = [publications EXCEPT ![event] = @ + 1]
    /\ uncommitted' = [uncommitted EXCEPT ![MainTopic] =
        Append(@, [event |-> event, publication |-> publications[event] + 1])]

Publish(event) ==
    /\ ~Expired(event)
    /\ ~Published(event)
    /\ AppendToMain(event)
    /\ UNCHANGED <<committed, step, deadLetters, rowVars, notified, reprocessing, disturbances>>

PublishAgain(event) ==
    /\ ~Expired(event)
    /\ Published(event)
    /\ Disturb
    /\ AppendToMain(event)
    /\ UNCHANGED <<committed, step, deadLetters, rowVars, notified, reprocessing>>

-----------------------------------------------------------------------------

MoveTo(topic, next) == step' = [step EXCEPT ![topic] = next]

CountAfterUpsert(count) == 1

WriteRow(event) == timesCounted' = [timesCounted EXCEPT ![event] = CountAfterUpsert(@)]

DiscardExpired(topic) ==
    /\ At(topic, "received")
    /\ WellFormed(CurrentEvent(topic))
    /\ Expired(CurrentEvent(topic))
    /\ MoveTo(topic, "settled")
    /\ UNCHANGED <<topicVars, committed, deadLetters, timesCounted, notified>>

Store(topic) ==
    /\ At(topic, "received")
    /\ WellFormed(CurrentEvent(topic))
    /\ ~Expired(CurrentEvent(topic))
    /\ WriteRow(CurrentEvent(topic))
    /\ MoveTo(topic, "stored")
    /\ UNCHANGED <<topicVars, committed, deadLetters, notified>>

StoreTimesOutAfterWriting(topic) ==
    /\ At(topic, "received")
    /\ WellFormed(CurrentEvent(topic))
    /\ ~Expired(CurrentEvent(topic))
    /\ WriteRow(CurrentEvent(topic))
    /\ MoveTo(topic, "failed")
    /\ UNCHANGED <<topicVars, committed, deadLetters, notified>>

StoreFails(topic) ==
    /\ At(topic, "received")
    /\ WellFormed(CurrentEvent(topic))
    /\ MoveTo(topic, "failed")
    /\ UNCHANGED <<topicVars, committed, deadLetters, timesCounted, notified>>

NotifyWebSocket(topic) ==
    /\ At(topic, "stored")
    /\ notified' = notified \union {CurrentMessage(topic)}
    /\ MoveTo(topic, "settled")
    /\ UNCHANGED <<topicVars, committed, deadLetters, timesCounted>>

SendToNextRetry(topic) ==
    /\ At(topic, "failed")
    /\ topic < RetryTopicCount
    /\ uncommitted' = [uncommitted EXCEPT ![topic + 1] = Append(@, CurrentMessage(topic))]
    /\ MoveTo(topic, "settled")
    /\ UNCHANGED <<publications, committed, deadLetters, timesCounted, notified>>

GoesToDeadLetters(topic) ==
    \/ At(topic, "received") /\ ~WellFormed(CurrentEvent(topic))
    \/ At(topic, "failed") /\ topic = RetryTopicCount

SendToDeadLetters(topic) ==
    /\ GoesToDeadLetters(topic)
    /\ deadLetters' = deadLetters \union {CurrentMessage(topic)}
    /\ MoveTo(topic, "settled")
    /\ UNCHANGED <<topicVars, committed, timesCounted, notified>>

CommittableSteps == {"settled"}

CommitOffset(topic) ==
    /\ HasMessage(topic)
    /\ step[topic] \in CommittableSteps
    /\ committed' = committed \union {CurrentMessage(topic)}
    /\ uncommitted' = [uncommitted EXCEPT ![topic] = Tail(@)]
    /\ MoveTo(topic, "received")
    /\ UNCHANGED <<publications, deadLetters, timesCounted, notified>>

Consume(topic) ==
    /\ \/ DiscardExpired(topic)
       \/ Store(topic)
       \/ StoreTimesOutAfterWriting(topic)
       \/ StoreFails(topic)
       \/ NotifyWebSocket(topic)
       \/ SendToNextRetry(topic)
       \/ SendToDeadLetters(topic)
       \/ CommitOffset(topic)
    /\ UNCHANGED <<expiredReplays, reprocessing, disturbances>>

-----------------------------------------------------------------------------

ReprocessingScopes == {Replays} \union {{replay} : replay \in Replays}

StartReprocessing(replays) ==
    /\ Disturb
    /\ reprocessing = {}
    /\ reprocessing' = {event \in Events : event.replay \in replays /\ DeadLettered(event)}
    /\ reprocessing' # {}
    /\ UNCHANGED <<topicVars, committed, step, deadLetters, rowVars, notified>>

ReprocessEvent(event) ==
    /\ event \in reprocessing
    /\ IF Expired(event) \/ Stored(event) THEN UNCHANGED topicVars ELSE AppendToMain(event)
    /\ reprocessing' = reprocessing \ {event}
    /\ UNCHANGED <<committed, step, deadLetters, rowVars, notified, disturbances>>

AbortReprocessing ==
    /\ reprocessing # {}
    /\ reprocessing' = {}
    /\ UNCHANGED <<topicVars, committed, step, deadLetters, rowVars, notified, disturbances>>

-----------------------------------------------------------------------------

Crash ==
    /\ reprocessing # {} \/ \E topic \in Topics : step[topic] # "received"
    /\ Disturb
    /\ step' = [topic \in Topics |-> "received"]
    /\ reprocessing' = {}
    /\ UNCHANGED <<topicVars, committed, deadLetters, rowVars, notified>>

ExpireReplay(replay) ==
    /\ replay \notin expiredReplays
    /\ expiredReplays' = expiredReplays \union {replay}
    /\ timesCounted' = [event \in Events |-> IF event.replay = replay THEN 0 ELSE timesCounted[event]]
    /\ UNCHANGED <<topicVars, committed, step, deadLetters, notified, reprocessing, disturbances>>

Idle ==
    /\ \A topic \in Topics : ~HasMessage(topic)
    /\ reprocessing = {}
    /\ UNCHANGED vars

Next ==
    \/ \E event \in Events : Publish(event) \/ PublishAgain(event) \/ ReprocessEvent(event)
    \/ \E topic \in Topics : Consume(topic)
    \/ \E replays \in ReprocessingScopes : StartReprocessing(replays)
    \/ \E replay \in Replays : ExpireReplay(replay)
    \/ AbortReprocessing
    \/ Crash
    \/ Idle

EnabledStepsEventuallyHappen ==
    /\ \A topic \in Topics : WF_vars(Consume(topic))
    /\ \A event \in Events : WF_vars(ReprocessEvent(event))

Spec == Init /\ [][Next]_vars /\ EnabledStepsEventuallyHappen

-----------------------------------------------------------------------------

TypeOK ==
    /\ publications \in [Events -> Nat]
    /\ DOMAIN uncommitted = Topics
    /\ \A topic \in Topics : \A offset \in DOMAIN uncommitted[topic] : uncommitted[topic][offset] \in Messages
    /\ committed \subseteq Messages
    /\ step \in [Topics -> Steps]
    /\ deadLetters \subseteq Messages
    /\ timesCounted \in [Events -> Nat]
    /\ notified \subseteq Messages
    /\ expiredReplays \subseteq Replays
    /\ reprocessing \subseteq Events
    /\ disturbances \in 0..MaxDisturbances

InRetry(event) ==
    \E topic \in RetryTopics :
        \E offset \in DOMAIN uncommitted[topic] : uncommitted[topic][offset].event = event

MessageInRetry(message) ==
    \E topic \in RetryTopics :
        \E offset \in DOMAIN uncommitted[topic] : uncommitted[topic][offset] = message

NoEventCountsTwice == \A event \in Events : timesCounted[event] <= 1

NoOffsetCommittedUnsettled ==
    \A message \in committed :
        \/ Stored(message.event)
        \/ MessageInRetry(message)
        \/ message \in deadLetters
        \/ Expired(message.event)

NoOffsetCommittedWithoutNotifying ==
    \A message \in committed :
        \/ message \in notified
        \/ MessageInRetry(message)
        \/ message \in deadLetters
        \/ Expired(message.event)

MalformedGoesStraightToDeadLetters ==
    \A event \in Events : ~WellFormed(event) => ~Stored(event) /\ ~InRetry(event)

NoRowOutlivesItsReplay == \A event \in Events : Expired(event) => ~Stored(event)

Advances(topic) ==
    \/ Len(uncommitted'[topic]) < Len(uncommitted[topic])
    \/ SubSeq(uncommitted'[topic], 1, Len(uncommitted[topic])) # uncommitted[topic]

EveryStepFollowsTheTable ==
    [][/\ \A topic \in Topics :
           LET message == CurrentMessage(topic)
               event == message.event
           IN  /\ step'[topic] # step[topic] /\ ~Crash =>
                   /\ HasMessage(topic)
                   /\ CASE step'[topic] = "stored" ->
                           step[topic] = "received" /\ WellFormed(event) /\ timesCounted'[event] > 0
                        [] step'[topic] = "failed" ->
                           step[topic] = "received" /\ WellFormed(event)
                        [] step'[topic] = "settled" /\ step[topic] = "received" ->
                           IF WellFormed(event) THEN Expired(event) ELSE message \in deadLetters'
                        [] step'[topic] = "settled" /\ step[topic] = "stored" ->
                           message \in notified'
                        [] step'[topic] = "settled" /\ step[topic] = "failed" ->
                           IF topic = RetryTopicCount
                           THEN message \in deadLetters'
                           ELSE uncommitted'[topic + 1] = Append(uncommitted[topic + 1], message)
                        [] step'[topic] = "received" ->
                           step[topic] = "settled" /\ uncommitted'[topic] = Tail(uncommitted[topic])
               /\ Advances(topic) =>
                   /\ step[topic] = "settled"
                   /\ step'[topic] = "received"
                   /\ uncommitted'[topic] = Tail(uncommitted[topic])
                   /\ committed' = committed \union {message}
                   /\ \A other \in Topics \ {topic} : ~Advances(other)
       /\ committed' # committed => \E topic \in Topics : Advances(topic)]_vars

CrashRestartsEveryLoop ==
    [][Crash =>
        /\ step' = [topic \in Topics |-> "received"]
        /\ reprocessing' = {}
        /\ UNCHANGED <<topicVars, committed, deadLetters, rowVars, notified>>]_vars

OnlyStoredEventsAreNotified ==
    [][\A message \in notified' \ notified :
        \E topic \in Topics : At(topic, "stored") /\ CurrentMessage(topic) = message]_vars

ReprocessingTakesExactlyTheDeadLettersInScope ==
    [][LET InScope(replays) == {event \in Events : event.replay \in replays /\ DeadLettered(event)}
       IN  /\ \A replays \in ReprocessingScopes :
                StartReprocessing(replays) => reprocessing' = InScope(replays)
           /\ reprocessing = {} /\ reprocessing' # {} =>
                \E replays \in ReprocessingScopes : reprocessing' = InScope(replays)]_vars

ProducerPublishes == \E event \in Events : Publish(event) \/ PublishAgain(event)

Republishes(event) ==
    /\ event \in reprocessing \ reprocessing'
    /\ publications' = [publications EXCEPT ![event] = @ + 1]
    /\ uncommitted' = [uncommitted EXCEPT ![MainTopic] =
        Append(@, [event |-> event, publication |-> publications[event] + 1])]

ReprocessingRepublishesEachEventOnce ==
    [][/\ reprocessing # {} => reprocessing' \subseteq reprocessing
       /\ uncommitted'[MainTopic] # uncommitted[MainTopic] =>
            Advances(MainTopic) \/ ProducerPublishes \/ \E event \in Events : Republishes(event)]_vars

ReprocessingRepublishesOnlyWhatIsMissing ==
    [][\A event \in reprocessing \ reprocessing' :
        IF Stored(event) \/ Expired(event)
        THEN UNCHANGED topicVars
        ELSE Republishes(event) \/ AbortReprocessing \/ Crash]_vars

FailedMessageMovesToTheNextRetryTopic ==
    [][\A topic \in RetryTopics :
        Len(uncommitted'[topic]) > Len(uncommitted[topic]) =>
            /\ At(topic - 1, "failed")
            /\ uncommitted'[topic] = Append(uncommitted[topic], CurrentMessage(topic - 1))]_vars

WellFormedEventIsDeadLetteredOnlyAfterTheLastRetry ==
    [][\A message \in deadLetters' \ deadLetters :
        WellFormed(message.event) =>
            At(RetryTopicCount, "failed") /\ CurrentMessage(RetryTopicCount) = message]_vars

EveryLiveEventIsStoredOrDeadLettered ==
    \A event \in {candidate \in Events : WellFormed(candidate)} :
        Published(event) ~> (Stored(event) \/ DeadLettered(event) \/ Expired(event))

EveryReprocessingEnds == []<>(reprocessing = {})

EveryTopicDrains == \A topic \in Topics : []<>~HasMessage(topic)

=============================================================================
