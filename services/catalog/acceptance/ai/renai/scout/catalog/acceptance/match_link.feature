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

  @issue-289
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

  @issue-289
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

  @issue-289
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

  @issue-290
  Scenario: links the Team that StatsBomb names otherwise through the alias of the configuration
    Given football-data.org also serves these matches of the competition "WC":
      | home           | away     | starts at            |
      | Korea Republic | Portugal | 2022-12-02T15:00:00Z |
    And the catalog synced the competition "WC"
    And the catalog aliases the StatsBomb team "South Korea" to the team "Korea Republic"
    And the ingestion keeps the matches of the StatsBomb edition 43 106:
      | match   | home        | away     | date       | kick off     |
      | 3857258 | South Korea | Portugal | 2022-12-02 | 16:00:00.000 |
      | 3857259 | Ghana       | Uruguay  | 2022-12-02 | 16:00:00.000 |
    When the ingestion tells, in order, that the batch of each of the StatsBomb matches "3857258, 3857259" was ingested
    Then the season 2022 of the competition "WC" lists only these matches between the teams "Ghana, Korea Republic, Portugal, South Korea, Uruguay":
      | home           | away     | starts at            |
      | Korea Republic | Portugal | 2022-12-02T15:00:00Z |
      | Ghana          | Uruguay  | 2022-12-02T16:00:00Z |
    And the season 2022 of the competition "WC" has no team "South Korea"

  @issue-290
  Scenario: neither creates nor links the Match that two Matches of the catalog could be
    Given football-data.org also serves these matches of the competition "WC":
      | home    | away    | starts at            |
      | England | Senegal | 2022-12-04T19:00:00Z |
      | England | Senegal | 2022-12-04T21:00:00Z |
    And the catalog synced the competition "WC"
    And the ingestion keeps the matches of the StatsBomb edition 43 106:
      | match   | home    | away       | date       | kick off     |
      | 3869519 | England | Senegal    | 2022-12-04 | 20:00:00.000 |
      | 3857264 | Japan   | Costa Rica | 2022-11-27 | 11:00:00.000 |
    When the ingestion tells, in order, that the batch of each of the StatsBomb matches "3869519, 3857264" was ingested
    Then the season 2022 of the competition "WC" lists only these matches between the teams "Costa Rica, England, Japan, Senegal":
      | home    | away       | starts at            |
      | Japan   | Costa Rica | 2022-11-27T11:00:00Z |
      | England | Senegal    | 2022-12-04T19:00:00Z |
      | England | Senegal    | 2022-12-04T21:00:00Z |

  @pending @issue-350
  Scenario: gives the ids StatsBomb uses for the linked Match, its Teams and its Players
    Given football-data.org also serves these matches of the competition "WC":
      | home    | away   | starts at            |
      | Belgium | Canada | 2022-11-23T19:00:00Z |
    And the catalog synced the competition "WC"
    And the ingestion keeps the matches of the StatsBomb edition 43 106:
      | match   | home    | away   | date       | kick off     |
      | 3857289 | Belgium | Canada | 2022-11-23 | 20:00:00.000 |
    And the lineups of the StatsBomb match 3857289 bring these players:
      | team    | id    | name             |
      | Belgium | 3089  | Kevin De Bruyne  |
      | Belgium | 3509  | Thibaut Courtois |
      | Canada  | 16532 | Alphonso Davies  |
    When the ingestion tells, in order, that the batch of each of the StatsBomb matches "3857289" was ingested
    Then the management gives, for the match "Belgium" against "Canada" of the season 2022 of the competition "WC", the StatsBomb match 3857289, the StatsBomb ids of both teams and these players:
      | id    | name             |
      | 3089  | Kevin De Bruyne  |
      | 3509  | Thibaut Courtois |
      | 16532 | Alphonso Davies  |

  @pending @issue-350
  Scenario: gives no StatsBomb id for the Match that no batch linked
    Given football-data.org also serves these matches of the competition "WC":
      | home  | away    | starts at            |
      | Spain | Germany | 2022-11-27T19:00:00Z |
    When the catalog synced the competition "WC"
    Then the management answers the problem "catalog.match-link-not-found" for the StatsBomb ids of the match "Spain" against "Germany" of the season 2022 of the competition "WC"
