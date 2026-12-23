# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Feature: Scoreboard
  The Scoreboard of a Replay comes from the events it has already shown, whatever happened on
  their way. The Penalty Shootout never adds to it.

  @pending @issue-355
  Scenario: an event delivered twice counts once
    Given a Match that ends 2-1 with an own goal of the away Team
    When a viewer asks for a Replay of the Match
    And every goal is delivered again before the last event
    And the Replay reaches the last event
    Then the Scoreboard at the last event is 2-1
    And the Scoreboard at the event 3 is 1-0
    And the Replay has each event once

  @pending @issue-355
  Scenario: the Penalty Shootout is apart
    Given a Match that ends 1-1 and 3-2 in the Penalty Shootout
    When a viewer asks for a Replay of the Match
    And the Replay reaches the last event
    Then the Scoreboard at the last event is 1-1
    And the Penalty Shootout at the last event is 3-2
    And the Scoreboard at the event 4 has no Penalty Shootout
