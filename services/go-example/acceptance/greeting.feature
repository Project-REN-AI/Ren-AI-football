# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Feature: Greeting
  The service greets a name over HTTP and answers a blank name with a Problem.

  @issue-177
  Scenario: greets the name it is given
    When a client asks for a greeting for "Ren Football"
    Then the service answers 200 with the plain text "Hello, Ren Football!"

  @issue-177
  Scenario: greets a name with surrounding spaces without them
    When a client asks for a greeting for "  Ren Football  "
    Then the service answers 200 with the plain text "Hello, Ren Football!"

  @issue-177
  Scenario: rejects a blank name with a Problem
    When a client asks for a greeting for " "
    Then the service answers 422 with a Problem of code "example.blank-name"
