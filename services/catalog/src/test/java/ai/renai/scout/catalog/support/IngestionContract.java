// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import java.nio.file.Path;
import java.util.List;

/**
 * What the catalog consumes of the ingestion, as {@code contracts/ingestion} describes it: the
 * responses of its read API and the event of each Ingestion Batch it ingested, with the files of
 * the StatsBomb Open Data that {@code contracts/statsbomb-open-data} describes.
 */
public final class IngestionContract {

  private static final Path CONTRACTS = Path.of("..", "..", "contracts");
  private static final OpenApiContract API =
      new OpenApiContract(CONTRACTS.resolve("ingestion").resolve("openapi.yaml"));

  private IngestionContract() {}

  /**
   * Returns why a {@code 200} JSON response with {@code body} to {@code GET} on the path {@code
   * template} of the read API breaks the contract; empty when it keeps it.
   */
  public static List<String> responseViolations(String template, String body) {
    return API.violations("GET", template, 200, "application/json", body);
  }

  /** Returns why {@code value} breaks the schema of the event; empty when it keeps it. */
  public static List<String> eventViolations(String value) {
    return OpenApiContract.schemaViolations(
        CONTRACTS.resolve("ingestion").resolve("ingestion-batch-ingested.schema.json"), value);
  }

  /** Returns why {@code content} breaks the schema of a lineups file of the Open Data. */
  public static List<String> lineupsFileViolations(String content) {
    return OpenApiContract.schemaViolations(
        CONTRACTS.resolve("statsbomb-open-data").resolve("lineups.schema.json"), content);
  }

  /** Returns why {@code content} breaks the schema of a matches file of the Open Data. */
  public static List<String> matchesFileViolations(String content) {
    return OpenApiContract.schemaViolations(
        CONTRACTS.resolve("statsbomb-open-data").resolve("matches.schema.json"), content);
  }
}
