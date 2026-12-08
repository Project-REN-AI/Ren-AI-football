# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
@acceptance
Feature: Greeting
  The service greets a name over HTTP and answers a blank name with a Problem.

  @pending @issue-179
  Scenario Outline: greets the name it is given
    When a client asks for a greeting to "<name>"
    Then the service answers with the greeting "<greeting>"

    Examples:
      | name  | greeting      |
      | Scout | Hello, Scout! |
      | Ada   | Hello, Ada!   |

  @pending @issue-179
  Scenario: greets a name with surrounding spaces without them
    When a client asks for a greeting to "  Ana Maria  "
    Then the service answers with the greeting "Hello, Ana Maria!"

  @pending @issue-179
  Scenario: answers a blank name with the blank-name Problem
    When a client asks for a greeting to "   "
    Then the service answers with the Problem "example.blank-name" and status 422
