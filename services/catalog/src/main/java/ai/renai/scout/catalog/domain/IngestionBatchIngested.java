// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.UUID;

/**
 * An Ingestion Batch kept every file of a Match as Raw Records: the {@code batch} by its id, the
 * {@code match} by its reference in the Data Provider of the files, the {@link SourceEdition} of
 * the match and the version of the Raw Record of its {@code lineups}. Told at least once, in no
 * guaranteed order.
 */
public record IngestionBatchIngested(
    UUID batch, ExternalReference match, SourceEdition edition, RawRecordVersion lineups) {

  /**
   * Accepts only a {@code match} of the Data Provider of its {@code edition}.
   *
   * @throws IllegalArgumentException if {@code match} and {@code edition} are of different Data
   *     Providers
   */
  public IngestionBatchIngested {
    if (!match.dataProvider().equals(edition.season().dataProvider())) {
      throw new IllegalArgumentException(
          "batch " + batch + " tells " + match + " of an edition of another data provider");
    }
  }
}
