// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.IngestionBatchIngested;
import ai.renai.scout.catalog.domain.ProvidedPlayer;
import ai.renai.scout.catalog.domain.ProvidedSquadMembership;
import ai.renai.scout.catalog.domain.ProvidedTeam;
import ai.renai.scout.catalog.domain.RawMatch;
import ai.renai.scout.catalog.domain.RawRecordFailure;
import ai.renai.scout.catalog.domain.RawRecordSource;
import ai.renai.scout.catalog.domain.RawRecordVersion;
import ai.renai.scout.catalog.domain.SourceEdition;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Behaviour every {@link RawRecordSource} keeps. A concrete subclass runs it against one
 * implementation by returning a source that serves only what the test keeps.
 */
public abstract class RawRecordSourceContract {

  /** The Data Provider of the Raw Records of the contract. */
  protected static final String STATSBOMB = "statsbomb";

  /** The edition of the matches of the contract, the FIFA World Cup 2022. */
  protected static final SourceEdition WORLD_CUP_2022 =
      new SourceEdition(
          new ExternalReference(STATSBOMB, "43"), new ExternalReference(STATSBOMB, "106"));

  private static final ExternalReference FINAL = new ExternalReference(STATSBOMB, "3869685");
  private static final ExternalReference THIRD_PLACE = new ExternalReference(STATSBOMB, "3869684");
  private static final RawMatch FINAL_MATCH =
      new RawMatch(
          LocalDate.parse("2022-12-18"),
          Instant.parse("2022-12-18T15:00:00Z"),
          new ProvidedTeam(new ExternalReference(STATSBOMB, "779"), "Argentina"),
          new ProvidedTeam(new ExternalReference(STATSBOMB, "771"), "France"),
          LocalDate.parse("2022-12-17"),
          LocalDate.parse("2022-12-18"),
          List.of(
              new ProvidedSquadMembership(
                  new ProvidedPlayer(
                      new ExternalReference(STATSBOMB, "5503"),
                      "Lionel Andrés Messi Cuccittini",
                      null,
                      "Argentina"),
                  10,
                  "Right Wing")),
          List.of(
              new ProvidedSquadMembership(
                  new ProvidedPlayer(
                      new ExternalReference(STATSBOMB, "3009"), "Kylian Mbappé Lottin", null, null),
                  10,
                  null)));
  private static final RawMatch THIRD_PLACE_MATCH =
      new RawMatch(
          LocalDate.parse("2022-12-17"),
          Instant.parse("2022-12-17T15:00:00Z"),
          new ProvidedTeam(new ExternalReference(STATSBOMB, "785"), "Croatia"),
          new ProvidedTeam(new ExternalReference(STATSBOMB, "788"), "Morocco"),
          LocalDate.parse("2022-12-17"),
          LocalDate.parse("2022-12-18"),
          List.of(),
          List.of());

  /**
   * Returns a source whose Raw Records keep, as the only edition, {@code edition} with the matches
   * {@code first}, with the reference {@code firstReference}, and {@code second}, with {@code
   * secondReference}, both of the same edition dates, with the lineups of each at the version that
   * {@link #lineupsOf} returns for its reference.
   */
  protected abstract RawRecordSource keeping(
      SourceEdition edition,
      ExternalReference firstReference,
      RawMatch first,
      ExternalReference secondReference,
      RawMatch second);

  /** Returns a source whose Raw Records keep no edition. */
  protected abstract RawRecordSource keepingNothing();

  /** Returns a source whose Raw Records cannot be read. */
  protected abstract RawRecordSource unreadable();

  @Test
  void describesEachMatchTheRawRecordsOfItsEditionKeep() {
    RawRecordSource source =
        keeping(WORLD_CUP_2022, FINAL, FINAL_MATCH, THIRD_PLACE, THIRD_PLACE_MATCH);

    assertThat(
            List.of(
                source.match(batch(WORLD_CUP_2022, FINAL)),
                source.match(batch(WORLD_CUP_2022, THIRD_PLACE))))
        .containsExactly(FINAL_MATCH, THIRD_PLACE_MATCH);
  }

  @Test
  void failsForMatchItsEditionLacks() {
    RawRecordSource source =
        keeping(WORLD_CUP_2022, FINAL, FINAL_MATCH, THIRD_PLACE, THIRD_PLACE_MATCH);

    assertThatThrownBy(
            () -> source.match(batch(WORLD_CUP_2022, new ExternalReference(STATSBOMB, "1"))))
        .isInstanceOf(RawRecordFailure.class);
  }

  @Test
  void failsForAnEditionTheRawRecordsDoNotKeep() {
    RawRecordSource source = keepingNothing();

    assertThatThrownBy(() -> source.match(batch(WORLD_CUP_2022, FINAL)))
        .isInstanceOf(RawRecordFailure.class);
  }

  @Test
  void failsWhenTheRawRecordsCannotBeRead() {
    RawRecordSource source = unreadable();

    assertThatThrownBy(() -> source.match(batch(WORLD_CUP_2022, FINAL)))
        .isInstanceOf(RawRecordFailure.class);
  }

  /**
   * Returns the batch of the match with the reference {@code match} of {@code edition}, naming the
   * version that {@link #lineupsOf} returns for {@code match} as its lineups.
   */
  protected static IngestionBatchIngested batch(SourceEdition edition, ExternalReference match) {
    return new IngestionBatchIngested(
        UUID.fromString("0c1d2e3f-4a5b-4c6d-8e7f-9a0b1c2d3e4f"), match, edition, lineupsOf(match));
  }

  /** Returns the version of the Raw Record of the lineups of the match with {@code match}. */
  protected static RawRecordVersion lineupsOf(ExternalReference match) {
    return new RawRecordVersion(
        UUID.nameUUIDFromBytes(match.id().getBytes(StandardCharsets.UTF_8)), BigInteger.TWO);
  }
}
