// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import ai.renai.scout.catalog.domain.DataProvider;
import ai.renai.scout.catalog.domain.DataProviderFailure;
import ai.renai.scout.catalog.domain.DataProviderUnavailableError;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import org.junit.jupiter.api.Test;

/**
 * Behaviour every {@link DataProvider} keeps. A concrete subclass runs it against one
 * implementation: {@link #givenCompetition} makes the Data Provider describe a competition, as its
 * source would, {@link #newDataProvider()} returns the Data Provider that reads that source, and
 * {@link #openCircuit} makes the circuit of a Data Provider open, as its source would by failing.
 */
public abstract class DataProviderContract {

  /** The competition the contract makes the Data Provider describe by the code {@code PL}. */
  protected static final ProvidedCompetition PREMIER_LEAGUE =
      new ProvidedCompetition(
          new ExternalReference("football-data", "2021"), "Premier League", "England");

  /** Makes the source of the Data Provider describe {@code competition} by {@code code}. */
  protected abstract void givenCompetition(String code, ProvidedCompetition competition);

  /** Returns the Data Provider that reads the source the test fed. */
  protected abstract DataProvider newDataProvider();

  /** Opens the circuit of {@code dataProvider}, leaving what its source describes as it was. */
  protected abstract void openCircuit(DataProvider dataProvider);

  @Test
  void describesTheCompetitionItKnowsByItsCode() {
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
  void refusesWithUnavailableWithoutAskingTheSourceWhileItsCircuitIsOpen() {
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
