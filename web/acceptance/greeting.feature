Feature: Greeting
  The home page greets every visitor with the product name and the scoreboard.

  @pending @issue-222
  Scenario: The home page greets the visitor
    When a visitor opens the home page
    Then the page shows the heading "Ren Football"
    And the page shows the scoreboard "0 x 0"
