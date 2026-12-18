# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Feature: Reopening the Ingestion Batches
  The maintainer reopens, through the management port, an Ingestion Batch that FAILED or was REJECTED,
  or every batch in one of those states, once the cause is fixed. A reopened batch is PENDING again,
  without attempts, reason or next attempt, and the workers ingest it. A batch PENDING or INGESTED is
  not reopenable.

  Background:
    Given the service ingests competition 43 season 106
    And the Open Data at commit "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb" lists the Matches 3857256 and 3869685 for competition 43 season 106
    And the service reads the Open Data at commit "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb"

  @pending @issue-287
  Scenario: Reopening a batch that failed puts it back in the queue without attempts
    Given the Open Data at commit "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb" serves the files of the Matches 3869685
    And the maintainer planned competition 43 season 106
    And the workers ingested the batches due
    And the batch of the Match 3857256 FAILED with a reason after 1 attempt
    When the maintainer reopens the batch of the Match 3857256
    Then the reopening answers 200 with the batch of the Match 3857256 PENDING
    And the batches of the Matches 3857256 are PENDING without attempts, reason or next attempt
    And the batch of the Match 3869685 is INGESTED

  @pending @issue-287
  Scenario: A reopened batch is ingested once the Open Data serves its files
    Given the Open Data at commit "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb" serves the files of the Matches 3869685
    And the maintainer planned competition 43 season 106
    And the workers ingested the batches due
    And the Open Data at commit "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb" serves the files of the Matches 3857256
    And the maintainer reopened the batch of the Match 3857256
    When the workers ingest the batches due
    Then the batch of the Match 3857256 is INGESTED

  @pending @issue-287
  Scenario: Reopening every rejected batch puts each one back in the queue
    Given the Open Data at commit "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb" serves the files of the Matches 3857256 and 3869685
    And the Open Data at commit "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb" serves events of the Matches 3857256 and 3869685 without an index
    And the maintainer planned competition 43 season 106
    And the workers ingested the batches due
    When the maintainer reopens every REJECTED batch
    Then the reopening answers 200 with 2 REJECTED batches reopened
    And the batches of the Matches 3857256 and 3869685 are PENDING without attempts, reason or next attempt

  @pending @issue-287
  Scenario: An ingested batch is not reopenable
    Given the Open Data at commit "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb" serves the files of the Matches 3857256 and 3869685
    And the maintainer planned competition 43 season 106
    And the workers ingested the batches due
    When the maintainer reopens the batch of the Match 3857256
    Then the reopening answers 409 ingestion.batch-not-reopenable
    And the batch of the Match 3857256 is INGESTED

  @pending @issue-287
  Scenario: Pending batches are not reopenable
    Given the maintainer planned competition 43 season 106
    When the maintainer reopens every PENDING batch
    Then the reopening answers 409 ingestion.batch-not-reopenable
    And the batches of the Matches 3857256 and 3869685 are PENDING without attempts, reason or next attempt
