# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Feature: Planning an edition
  The maintainer plans, through the management port, the Ingestion Batches of an edition of the
  StatsBomb Open Data: one PENDING Ingestion Batch per Match and per commit of the Open Data.

  Background:
    Given the service ingests competition 43 season 106 and competition 55 season 282
    And the Open Data at commit "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb" lists the Matches 3857256 and 3869685 for competition 43 season 106
    And the Open Data at commit "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb" lists the Matches 3943043 for competition 55 season 282
    And the service reads the Open Data at commit "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb"

  @pending @issue-283
  Scenario: Planning an edition creates one pending batch per Match
    When the maintainer plans competition 43 season 106
    Then the planning answers 202 with 2 batches created and 0 already existing
    And the batches at commit "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb" are the pending Matches 3857256 and 3869685
    And the service holds 2 batches

  @pending @issue-283
  Scenario: Planning every edition creates the batches of each one
    When the maintainer plans every edition
    Then the planning answers 202 with 3 batches created and 0 already existing
    And the batches at commit "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb" are the pending Matches 3857256, 3869685 and 3943043
    And the service holds 3 batches

  @pending @issue-283
  Scenario: Replanning at the same commit creates no batch
    Given the maintainer planned competition 43 season 106
    When the maintainer plans competition 43 season 106
    Then the planning answers 202 with 0 batches created and 2 already existing
    And the service holds 2 batches

  @pending @issue-283
  Scenario: Replanning at a new commit creates the batches of the new commit
    Given the maintainer planned competition 43 season 106
    And the Open Data at commit "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa" lists the Matches 3857256 and 3869685 for competition 43 season 106
    And the service reads the Open Data at commit "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
    When the maintainer plans competition 43 season 106
    Then the planning answers 202 with 2 batches created and 0 already existing
    And the batches at commit "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa" are the pending Matches 3857256 and 3869685
    And the service holds 4 batches

  @pending @issue-283
  Scenario: Planning an edition the service does not ingest
    When the maintainer plans competition 11 season 90
    Then the planning answers 422 with the Problem "ingestion.unknown-edition"
    And the service holds 0 batches
