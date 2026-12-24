# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Feature: Reprocessing the dead letters
  An event the service gave up on waits in the dead letters. Once the cause is fixed, the maintainer
  sends those events through the service again, by a command on the management port, and is told what
  became of each one. Running the command again does no harm.

  @pending @issue-358
  Scenario: brings the events of a Replay back, once
    Given a Match that ends 2-1 with an own goal of the away Team
    When a viewer asks for a Replay of the Match
    And every event of the Replay went twice to the dead letters
    And the maintainer reprocesses the dead letters of the Replay
    Then every event of the Replay is republished
    And the Replay gets each event back once
    And the Scoreboard at the last event is 2-1
    When the maintainer reprocesses the dead letters of the Replay
    Then every event of the Replay was already stored
    And the Scoreboard at the last event is 2-1

  @pending @issue-358
  Scenario: counts what cannot come back
    Given the maintainer reprocesses all the dead letters
    When an event of a Replay that no longer exists goes to the dead letters
    And a message without a Replay goes to the dead letters
    And the maintainer reprocesses all the dead letters
    Then 1 more event is counted as expired
    And 1 more message is counted as unreadable
