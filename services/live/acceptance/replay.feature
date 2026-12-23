# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Feature: Replay
  A viewer asks for a Replay of a Match of the catalog. Only a Match linked to the Data Provider,
  with its events ingested, can be replayed.

  @pending @issue-353
  Scenario: creates a Replay of a linked Match
    Given a Match linked to the Data Provider, with its events ingested
    When a viewer asks for a Replay of the Match
    Then the Replay is created
    And the viewer reads the state of the Replay by its id

  @pending @issue-353
  Scenario: refuses a Match that is not linked
    Given a Match that is not linked to the Data Provider
    When a viewer asks for a Replay of the Match
    Then the service refuses with 422 and a Problem of code "live.match-not-replayable"
