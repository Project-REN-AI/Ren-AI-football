// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.IngestionBatchIngested;
import ai.renai.scout.catalog.domain.ProvidedTeam;
import ai.renai.scout.catalog.domain.RawMatch;
import ai.renai.scout.catalog.domain.RawRecordFailure;
import ai.renai.scout.catalog.domain.SourceEdition;
import ai.renai.scout.catalog.support.IngestionWireMock;
import ai.renai.scout.catalog.support.StatsBombMatchesFile;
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
  private static final IngestionBatchIngested BATCH =
      new IngestionBatchIngested(
          UUID.fromString("0c1d2e3f-4a5b-4c6d-8e7f-9a0b1c2d3e4f"),
          FINAL,
          new SourceEdition(
              new ExternalReference(STATSBOMB, "43"), new ExternalReference(STATSBOMB, "106")));
  private static final RawMatch FINAL_MATCH =
      new RawMatch(
          LocalDate.parse("2022-12-18"),
          Instant.parse("2022-12-18T15:00:00Z"),
          new ProvidedTeam(new ExternalReference(STATSBOMB, "779"), "Argentina"),
          new ProvidedTeam(new ExternalReference(STATSBOMB, "771"), "France"),
          LocalDate.parse("2022-12-18"),
          LocalDate.parse("2022-12-18"));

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
  }

  private static void keepOutsideTheSchema(StatsBombMatchesFile file) {
    INGESTION.keepMatchesOutsideTheSchema(43, 106, 1, file.content());
  }

  private static IngestionRawRecordSource source() {
    return IngestionRawRecordSourceContractTest.source(INGESTION.baseUrl());
  }
}
