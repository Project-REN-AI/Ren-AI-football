# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Feature: Limit of active Replays
  The service keeps no more than 10 active Replays, playing or paused, unless it is set up with
  another number. A Replay that ends makes room for another one.

  @pending @issue-359
  Scenario: refuses a Replay above the limit until one ends
    Given a Match linked to the Data Provider, with its events ingested
    And 10 viewers who paused their own Replay of the Match
    When a viewer asks for a Replay of the Match
    Then the service refuses with 429 and a Problem of code "live.too-many-replays"
    When one of the 10 viewers ends their Replay
    And a viewer asks for a Replay of the Match
    Then the Replay is created
