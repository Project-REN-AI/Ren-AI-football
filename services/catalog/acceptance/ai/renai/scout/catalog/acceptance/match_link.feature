# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
@acceptance @integration
Feature: Match link
  The catalog links the StatsBomb Match of each Ingestion Batch the ingestion tells it ingested: the
  Match that football-data.org already brought stays the only one, and the Season, the Teams and the
  Match that the catalog lacks are created. The broker of the scenarios keeps the topic in a single
  partition, so the batches are linked in the order they are told.

  Background:
    Given football-data.org serves the competition "WC" whose season runs from "2022-11-20" to "2022-12-18" with the match "Argentina" against "France" at "2022-12-18T15:00:00Z"
    And the catalog synced the competition "WC"
    And the catalog maps the StatsBomb edition 43 106 to the season 2022 of the competition "WC"
    And the catalog maps the StatsBomb edition 43 51 to the season 1974 of the competition "WC"
    And the catalog maps the StatsBomb edition 43 270 to the season 1962 of the competition "WC"

  @pending @issue-289
  Scenario: links the Match football-data.org brought instead of creating another
    Given the ingestion keeps the matches of the StatsBomb edition 43 106:
      | match   | home      | away    | date       | kick off     |
      | 3869685 | Argentina | France  | 2022-12-18 | 16:00:00.000 |
      | 3869684 | Croatia   | Morocco | 2022-12-17 | 16:00:00.000 |
    When the ingestion tells, in order, that the batch of each of the StatsBomb matches "3869685, 3869684" was ingested
    Then the season 2022 of the competition "WC" lists only these matches:
      | home      | away    | starts at            |
      | Croatia   | Morocco | 2022-12-17T16:00:00Z |
      | Argentina | France  | 2022-12-18T15:00:00Z |

  @pending @issue-289
  Scenario: creates the historical Match football-data.org lacks, with its Season and Teams, and gives it a page
    Given the ingestion keeps the matches of the StatsBomb edition 43 51:
      | match   | home         | away        | date       | kick off     |
      | 3888702 | West Germany | Netherlands | 1974-07-07 | 16:00:00.000 |
    When the ingestion tells, in order, that the batch of each of the StatsBomb matches "3888702" was ingested
    Then the competition "WC" lists the season 1974
    And the season 1974 of the competition "WC" lists only these matches:
      | home         | away        | starts at            |
      | West Germany | Netherlands | 1974-07-07T16:00:00Z |
    And the season 1974 of the competition "WC" has only the teams "Netherlands, West Germany"
    And the page of the match "West Germany" against "Netherlands" of the season 1974 of the competition "WC" shows it "FINISHED"

  @pending @issue-289
  Scenario: linking the same batch twice leaves the same catalog
    Given the ingestion keeps the matches of the StatsBomb edition 43 270:
      | match   | home   | away           | date       | kick off     |
      | 3888718 | Brazil | Czechoslovakia | 1962-06-17 | 14:30:00.000 |
      | 3888717 | Chile  | Yugoslavia     | 1962-06-16 | 14:30:00.000 |
    When the ingestion tells, in order, that the batch of each of the StatsBomb matches "3888718, 3888718, 3888717" was ingested
    Then the season 1962 of the competition "WC" lists only these matches:
      | home   | away           | starts at            |
      | Chile  | Yugoslavia     | 1962-06-16T14:30:00Z |
      | Brazil | Czechoslovakia | 1962-06-17T14:30:00Z |
    And the season 1962 of the competition "WC" has only the teams "Brazil, Chile, Czechoslovakia, Yugoslavia"
