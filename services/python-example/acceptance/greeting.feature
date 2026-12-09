# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Feature: Greeting
  The service greets a visitor by name over HTTP.

  @issue-178
  Scenario: Greet a visitor by name
    When a visitor asks for a greeting for "Ren Football"
    Then the service answers with the greeting "Hello, Ren Football!"

  @issue-178
  Scenario: Greet a visitor whose name has surrounding spaces
    When a visitor asks for a greeting for "  Ren Football  "
    Then the service answers with the greeting "Hello, Ren Football!"
