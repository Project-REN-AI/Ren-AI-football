// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

/**
 * Port that reads from a Data Provider, through its anti-corruption layer, the Competitions the
 * catalog syncs, each identified by its code in the configuration of the service, such as {@code
 * PL}.
 */
public interface DataProvider {

  /**
   * Returns the competition the Data Provider knows by {@code code}.
   *
   * @throws DataProviderFailure if the Data Provider cannot describe it: it does not know {@code
   *     code}, it cannot be reached, or what it answers does not fit the catalog
   * @throws DataProviderUnavailableError if the circuit of the Data Provider is open, so it is not
   *     asked
   */
  ProvidedCompetition competition(String code);

  /**
   * Returns whether the Data Provider would be asked now: {@code false} while its circuit is open,
   * when {@link #competition} throws {@link DataProviderUnavailableError}.
   */
  boolean acceptsCalls();
}
