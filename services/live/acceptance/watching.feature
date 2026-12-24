# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Feature: Watching a Replay
  A viewer watches a Replay as its events happen, with the Scoreboard up to each one. The Replay
  plays only while someone watches it, and ends once nobody has for some time.

  @pending @issue-356
  Scenario: a viewer watches a Replay to its end
    Given a Match that ends 2-1 with an own goal of the away Team
    When a viewer asks for a Replay of the Match
    And the viewer watches the Replay
    Then the viewer first receives the state of the Replay and its Scoreboard
    And the viewer receives every event of the Match
    And the Scoreboard received with the event 3 is 1-0
    And the Scoreboard received with the last event is 2-1
    And the viewer is told that the Replay is "COMPLETED"

  @pending @issue-356
  Scenario: a Replay that nobody watches any more ends
    Given a Match linked to the Data Provider, with its events ingested
    When a viewer asks for a Replay of the Match
    And the viewer watches the Replay
    And the viewer leaves after the event 3
    Then the Replay becomes "ENDED"
    And the Replay still has the event 3
