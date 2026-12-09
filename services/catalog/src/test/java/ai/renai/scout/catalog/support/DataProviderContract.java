// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import ai.renai.scout.catalog.domain.DataProvider;
import ai.renai.scout.catalog.domain.DataProviderFailure;
import ai.renai.scout.catalog.domain.DataProviderUnavailableError;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.MatchResult;
import ai.renai.scout.catalog.domain.MatchStatus;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import ai.renai.scout.catalog.domain.ProvidedMatch;
import ai.renai.scout.catalog.domain.ProvidedSeason;
import ai.renai.scout.catalog.domain.ProvidedTeam;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Behaviour every {@link DataProvider} keeps. A concrete subclass runs it against one
 * implementation: {@link #givenCompetition} makes the Data Provider describe a competition, as its
 * source would, {@link #newDataProvider()} returns the Data Provider that reads that source, and
 * {@link #openCircuit} makes the circuit of a Data Provider open, as its source would by failing.
 */
public abstract class DataProviderContract {

  private static final String FOOTBALL_DATA = "football-data";
  private static final ExternalReference CURRENT_SEASON =
      new ExternalReference(FOOTBALL_DATA, "2403");
  private static final ProvidedTeam ARSENAL =
      new ProvidedTeam(new ExternalReference(FOOTBALL_DATA, "57"), "Arsenal FC");
  private static final ProvidedTeam CHELSEA =
      new ProvidedTeam(new ExternalReference(FOOTBALL_DATA, "61"), "Chelsea FC");

  /**
   * The competition the contract makes the Data Provider describe by the code {@code PL}: two
   * seasons and a match of the current one in each {@link MatchStatus}, finished in regular time,
   * after extra time and on penalties.
   */
  protected static final ProvidedCompetition PREMIER_LEAGUE =
      new ProvidedCompetition(
          new ExternalReference(FOOTBALL_DATA, "2021"),
          "Premier League",
          "England",
          List.of(
              new ProvidedSeason(
                  CURRENT_SEASON, LocalDate.parse("2025-08-15"), LocalDate.parse("2026-05-24")),
              new ProvidedSeason(
                  new ExternalReference(FOOTBALL_DATA, "2287"),
                  LocalDate.parse("2024-08-16"),
                  LocalDate.parse("2025-05-25"))),
          List.of(
              match("537785", "2025-08-15T19:00:00Z", MatchStatus.FINISHED, regularTime()),
              match("537786", "2025-08-16T11:30:00Z", MatchStatus.FINISHED, extraTime()),
              match("537787", "2025-08-16T14:00:00Z", MatchStatus.FINISHED, penalties()),
              match("537788", "2026-05-24T15:00:00Z", MatchStatus.SCHEDULED, null),
              match("537789", "2026-01-04T16:30:00Z", MatchStatus.IN_PLAY, null),
              match("537790", "2025-12-20T15:00:00Z", MatchStatus.POSTPONED, null),
              match("537791", "2025-12-21T15:00:00Z", MatchStatus.CANCELLED, null)));

  private static ProvidedMatch match(
      String id, String startsAt, MatchStatus status, @Nullable MatchResult result) {
    return new ProvidedMatch(
        new ExternalReference(FOOTBALL_DATA, id),
        CURRENT_SEASON,
        ARSENAL,
        CHELSEA,
        Instant.parse(startsAt),
        status,
        result);
  }

  private static MatchResult regularTime() {
    return new MatchResult(new MatchResult.Goals(4, 2), null, null);
  }

  private static MatchResult extraTime() {
    return new MatchResult(new MatchResult.Goals(1, 1), new MatchResult.Goals(1, 0), null);
  }

  private static MatchResult penalties() {
    return new MatchResult(
        new MatchResult.Goals(0, 0), new MatchResult.Goals(0, 0), new MatchResult.Goals(5, 4));
  }

  /** Makes the source of the Data Provider describe {@code competition} by {@code code}. */
  protected abstract void givenCompetition(String code, ProvidedCompetition competition);

  /** Returns the Data Provider that reads the source the test fed. */
  protected abstract DataProvider newDataProvider();

  /** Opens the circuit of {@code dataProvider}, leaving what its source describes as it was. */
  protected abstract void openCircuit(DataProvider dataProvider);

  @Test
  void describesTheCompetitionItKnowsByItsCodeWithItsSeasonsAndMatches() {
    givenCompetition("PL", PREMIER_LEAGUE);

    assertThat(newDataProvider().competition("PL")).isEqualTo(PREMIER_LEAGUE);
  }

  @Test
  void failsWithFailureCodeForCompetitionItDoesNotKnow() {
    givenCompetition("PL", PREMIER_LEAGUE);

    DataProviderFailure failure =
        catchThrowableOfType(DataProviderFailure.class, () -> newDataProvider().competition("XYZ"));

    assertThat(failure.failure()).isNotBlank();
  }

  @Test
  void acceptsCallsWhileItsCircuitIsClosed() {
    assertThat(newDataProvider().acceptsCalls()).isTrue();
  }

  @Test
  void refusesWithUnavailableEvenTheCompetitionItKnowsWhileItsCircuitIsOpen() {
    givenCompetition("PL", PREMIER_LEAGUE);
    DataProvider dataProvider = newDataProvider();
    openCircuit(dataProvider);

    assertThat(
            catchThrowableOfType(
                DataProviderUnavailableError.class, () -> dataProvider.competition("PL")))
        .isNotNull();
  }

  @Test
  void doesNotAcceptCallsWhileItsCircuitIsOpen() {
    DataProvider dataProvider = newDataProvider();
    openCircuit(dataProvider);

    assertThat(dataProvider.acceptsCalls()).isFalse();
  }
}
