# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Feature: Validating the Open Data files against their schemas
  Every file of the StatsBomb Open Data is validated against the JSON Schema of its kind in
  contracts/statsbomb-open-data. A file outside its schema is kept all the same, as a Raw Record whose
  validation failed, and the Ingestion Batch of its Match is REJECTED with the file and the first error.

  Background:
    Given the service ingests competition 43 season 106
    And the Open Data at commit "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb" lists the Matches 3857256 and 3869685 for competition 43 season 106
    And the Open Data at commit "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb" serves the files of the Matches 3857256 and 3869685
    And the service reads the Open Data at commit "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb"

  @pending @issue-286
  Scenario: Files in the shape of their schemas ingest the batch
    Given the maintainer planned competition 43 season 106
    When the workers ingest the batches due
    Then the batch of the Match 3857256 is INGESTED
    And every Raw Record of the Match 3857256 passed its schema

  @pending @issue-286
  Scenario: An events file outside its schema rejects the batch of its Match
    Given the Open Data at commit "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb" serves events of the Match 3857256 without an index
    And the maintainer planned competition 43 season 106
    When the workers ingest the batches due
    Then the batch of the Match 3857256 is REJECTED for its events file at "/0: 'index' is a required property"
    And the batch of the Match 3869685 is INGESTED
    And the events of the Match 3857256 are kept as they came, with the validation failed at "/0: 'index' is a required property"
