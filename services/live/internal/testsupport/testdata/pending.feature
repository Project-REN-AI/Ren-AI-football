Feature: Pending scenarios

  @issue-3
  Scenario: a scenario that runs
    Given a step that passes

  @pending @issue-1
  Scenario: a pending scenario
    Given a step that fails

  @issue-2 @pending
  Scenario: another pending scenario
    Given a step that fails
