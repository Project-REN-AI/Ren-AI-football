// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.IngestionBatchIngested;
import ai.renai.scout.catalog.domain.ProvidedPlayer;
import ai.renai.scout.catalog.domain.ProvidedSquadMembership;
import ai.renai.scout.catalog.domain.ProvidedTeam;
import ai.renai.scout.catalog.domain.RawMatch;
import ai.renai.scout.catalog.domain.RawRecordFailure;
import ai.renai.scout.catalog.domain.RawRecordVersion;
import ai.renai.scout.catalog.domain.SourceEdition;
import ai.renai.scout.catalog.support.IngestionWireMock;
import ai.renai.scout.catalog.support.StatsBombLineupsFile;
import ai.renai.scout.catalog.support.StatsBombMatchesFile;
import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Tag("integration")
@Testcontainers
@Execution(ExecutionMode.SAME_THREAD)
class IngestionRawRecordSourceTest {

  private static final IngestionWireMock INGESTION = new IngestionWireMock();
  private static final String STATSBOMB = "statsbomb";
  private static final ExternalReference FINAL = new ExternalReference(STATSBOMB, "3869685");
  private static final RawRecordVersion LINEUPS =
      new RawRecordVersion(UUID.fromString("3f8c1a4e-6b3d-5e7f-9a1b-3c5d7e9f1a2b"), BigInteger.TWO);
  private static final IngestionBatchIngested BATCH = batchNaming(LINEUPS);
  private static final String RIGHT_WING = "Right Wing";
  private static final ProvidedPlayer MESSI =
      new ProvidedPlayer(
          new ExternalReference(STATSBOMB, "5503"),
          "Lionel Andrés Messi Cuccittini",
          null,
          "Argentina");
  private static final ProvidedPlayer MBAPPE =
      new ProvidedPlayer(
          new ExternalReference(STATSBOMB, "3009"), "Kylian Mbappé Lottin", null, "France");
  private static final RawMatch FINAL_MATCH =
      finalWith(
          List.of(new ProvidedSquadMembership(MESSI, 10, RIGHT_WING)),
          List.of(new ProvidedSquadMembership(MBAPPE, 10, "Center Forward")));

  @Container static final GenericContainer<?> CONTAINER = INGESTION.container();

  @BeforeEach
  void forgetEveryAnswer() {
    INGESTION.reset();
  }

  @Test
  void takesTheKickOffOfTheMatchDateInUtc() {
    keep(new StatsBombMatchesFile(43, 106).with(FINAL, FINAL_MATCH));

    assertThat(source().match(BATCH).startsAt()).isEqualTo(Instant.parse("2022-12-18T15:00:00Z"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"kick_off", "home_team", "away_team", "match_date"})
  void failsWithMissingFieldForMatchThatLacksFieldTheCatalogNeeds(String field) {
    keepOutsideTheSchema(
        new StatsBombMatchesFile(43, 106).with(FINAL, FINAL_MATCH).withoutLast(field));

    assertThatThrownBy(() -> source().match(BATCH))
        .isInstanceOfSatisfying(
            RawRecordFailure.class,
            failure -> assertThat(failure.failure()).isEqualTo("missing-field"));
  }

  @Test
  void translatesTheSquadOfEachTeamWithTheFirstPositionOfEachPlayer() {
    keep(new StatsBombMatchesFile(43, 106).with(FINAL, FINAL_MATCH));
    INGESTION.keepLineups(
        LINEUPS,
        new StatsBombLineupsFile(FINAL_MATCH)
            .without("/0/lineup/0/country")
            .changed(
                "/0/lineup/0/positions/1",
                """
                {"position_id": 23, "position": "Center Forward", "from": "64:00", "to": null,
                 "from_period": 2, "to_period": null, "start_reason": "Tactical Shift",
                 "end_reason": "Final Whistle"}\
                """)
            .without("/1/lineup/0/country")
            .changed("/1/lineup/0/positions", "[]")
            .content());

    RawMatch match = source().match(BATCH);

    assertThat(List.of(match.homeSquad(), match.awaySquad()))
        .containsExactly(
            List.of(
                new ProvidedSquadMembership(
                    new ProvidedPlayer(MESSI.reference(), MESSI.name(), null, null),
                    10,
                    RIGHT_WING)),
            List.of(
                new ProvidedSquadMembership(
                    new ProvidedPlayer(MBAPPE.reference(), MBAPPE.name(), null, null), 10, null)));
  }

  @Test
  void readsTheVersionOfTheLineupsTheBatchNamesEvenBeyondTheLongRange() {
    RawRecordVersion beyondLong =
        new RawRecordVersion(LINEUPS.id(), new BigInteger("10000000000000000000"));
    keep(new StatsBombMatchesFile(43, 106).with(FINAL, FINAL_MATCH));
    INGESTION.keepLineups(
        new RawRecordVersion(LINEUPS.id(), BigInteger.ONE),
        new StatsBombLineupsFile(finalWith(List.of(), List.of())).content());
    INGESTION.keepLineups(beyondLong, new StatsBombLineupsFile(FINAL_MATCH).content());

    assertThat(source().match(batchNaming(beyondLong))).isEqualTo(FINAL_MATCH);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "/0/team_id | missing-field",
        "/0/team_id=\"779\" | missing-field",
        "/0/lineup | missing-field",
        "/0/lineup={} | missing-field",
        "/0/team_id=1 | team-not-in-match",
        "/1 | lineup-missing",
        "/0/lineup/0=1 | missing-field",
        "/0/lineup/0/player_id | missing-field",
        "/0/lineup/0/player_id=5503.5 | missing-field",
        "/0/lineup/0/player_id=5503.0 | missing-field",
        "/0/lineup/0/player_id=-5 | missing-field",
        "/0/team_id=-779 | missing-field",
        "/1/team_id=779 | duplicate-lineup",
        "/0/lineup/0/jersey_number | missing-field",
        "/0/lineup/0/jersey_number=null | missing-field",
        "/0/lineup/0/jersey_number=2147483648 | missing-field",
        "/0/lineup/0/positions | missing-field",
        "/0/lineup/0/country=null | missing-field",
        "/0/lineup/0/player_name | missing-field",
        "/0/lineup/0/player_name=\" \" | missing-field",
        "/0/lineup/0/jersey_number=-1 | missing-field",
        "/0/lineup/0/jersey_number=\"10\" | missing-field",
        "/0/lineup/0/country=\"Argentina\" | missing-field",
        "/0/lineup/0/country/name | missing-field",
        "/0/lineup/0/country/name=\"\" | missing-field",
        "/0/lineup/0/positions=\"Right Wing\" | missing-field",
        "/0/lineup/0/positions/0/position | missing-field",
        "/0/lineup/0/positions/0/position=17 | missing-field"
      })
  void failsForLineupsTheCatalogCannotTranslate(String change, String failure) {
    keep(new StatsBombMatchesFile(43, 106).with(FINAL, FINAL_MATCH));
    INGESTION.keepLineupsOutsideTheSchema(
        LINEUPS, new StatsBombLineupsFile(FINAL_MATCH).changedBy(change).content());

    assertThatThrownBy(() -> source().match(BATCH))
        .isInstanceOfSatisfying(
            RawRecordFailure.class, thrown -> assertThat(thrown.failure()).isEqualTo(failure));
  }

  @Test
  void failsWithMissingFieldForLineupsFileThatIsNoList() {
    keep(new StatsBombMatchesFile(43, 106).with(FINAL, FINAL_MATCH));
    INGESTION.keepLineupsOutsideTheSchema(LINEUPS, "{}");

    assertThatThrownBy(() -> source().match(BATCH))
        .isInstanceOfSatisfying(
            RawRecordFailure.class,
            failure -> assertThat(failure.failure()).isEqualTo("missing-field"));
  }

  @Test
  void failsWithUnexpectedStatusWhenTheIngestionAnswersAnError() {
    INGESTION.answerEverything(503, "{}");

    assertThatThrownBy(() -> source().match(BATCH))
        .isInstanceOfSatisfying(
            RawRecordFailure.class,
            failure -> assertThat(failure.failure()).isEqualTo("unexpected-status"));
  }

  @Test
  void failsWithInvalidResponseWhenTheIngestionAnswersWithoutJson() {
    INGESTION.answerEverything(200, "not json");

    assertThatThrownBy(() -> source().match(BATCH))
        .isInstanceOfSatisfying(
            RawRecordFailure.class,
            failure -> assertThat(failure.failure()).isEqualTo("invalid-response"));
  }

  private static void keep(StatsBombMatchesFile file) {
    INGESTION.keepMatches(List.of(43L), List.of(106L), 1, List.of(file.content()));
    INGESTION.keepLineups(LINEUPS, new StatsBombLineupsFile(FINAL_MATCH).content());
  }

  private static void keepOutsideTheSchema(StatsBombMatchesFile file) {
    INGESTION.keepMatchesOutsideTheSchema(43, 106, 1, file.content());
  }

  private static IngestionBatchIngested batchNaming(RawRecordVersion lineups) {
    return new IngestionBatchIngested(
        UUID.fromString("0c1d2e3f-4a5b-4c6d-8e7f-9a0b1c2d3e4f"),
        FINAL,
        new SourceEdition(
            new ExternalReference(STATSBOMB, "43"), new ExternalReference(STATSBOMB, "106")),
        lineups);
  }

  private static RawMatch finalWith(
      List<ProvidedSquadMembership> homeSquad, List<ProvidedSquadMembership> awaySquad) {
    return new RawMatch(
        LocalDate.parse("2022-12-18"),
        Instant.parse("2022-12-18T15:00:00Z"),
        new ProvidedTeam(new ExternalReference(STATSBOMB, "779"), "Argentina"),
        new ProvidedTeam(new ExternalReference(STATSBOMB, "771"), "France"),
        LocalDate.parse("2022-12-18"),
        LocalDate.parse("2022-12-18"),
        homeSquad,
        awaySquad);
  }

  private static IngestionRawRecordSource source() {
    return IngestionRawRecordSourceContractTest.source(INGESTION.baseUrl());
  }
}
