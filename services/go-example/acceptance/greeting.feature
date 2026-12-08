Feature: Greeting
  The service greets a name over HTTP and answers a blank name with a Problem.

  @pending @issue-177
  Scenario: greets the name it is given
    When a client asks for a greeting for "Scout"
    Then the service answers 200 with the text "Hello, Scout!"

  @pending @issue-177
  Scenario: rejects a blank name with a Problem
    When a client asks for a greeting for " "
    Then the service answers 422 with the Problem code "example.blank-name"
