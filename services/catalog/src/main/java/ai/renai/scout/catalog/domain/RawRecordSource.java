// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

/**
 * Port that reads, through the anti-corruption layer of its Data Provider, the Raw Records an
 * Ingestion Batch kept of a Match.
 */
@FunctionalInterface
public interface RawRecordSource {

  /**
   * Returns the match of {@code batch} as its Raw Records describe it.
   *
   * @throws RawRecordFailure if the Raw Records cannot describe it: they cannot be read, lack the
   *     match or a field the catalog needs, or carry a field of another type
   */
  RawMatch match(IngestionBatchIngested batch);
}
