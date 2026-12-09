// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

/**
 * Port that reads from a Data Provider, through its anti-corruption layer, the Competitions the
 * catalog syncs, each identified by its code in the configuration of the service, such as {@code
 * PL}.
 */
@FunctionalInterface
public interface DataProvider {

  /**
   * Returns the competition the Data Provider knows by {@code code}.
   *
   * @throws DataProviderFailure if the Data Provider cannot describe it: it does not know {@code
   *     code}, it cannot be reached, or what it answers does not fit the catalog
   */
  ProvidedCompetition competition(String code);
}
