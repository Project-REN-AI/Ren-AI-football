// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.management;

import ai.renai.scout.catalog.domain.CatalogChanged.Entity;
import ai.renai.scout.catalog.domain.DataProviderPurge;
import ai.renai.scout.catalog.domain.PurgeOutcome;
import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves {@code POST /data-providers/{provider}/purge} on the management port only, as {@code
 * contracts/catalog/openapi.yaml} describes it.
 */
@RestController
public class DataProviderPurgeController {

  private final DataProviderPurge dataProviderPurge;

  /** Creates the controller that purges with {@code dataProviderPurge}. */
  public DataProviderPurgeController(DataProviderPurge dataProviderPurge) {
    this.dataProviderPurge = dataProviderPurge;
  }

  /**
   * Purges what came from the Data Provider {@code provider} and answers how many entities of each
   * kind it deleted and unlinked.
   */
  @PostMapping("/data-providers/{provider}/purge")
  public PurgeResponse purge(@PathVariable String provider) {
    return PurgeResponse.of(dataProviderPurge.purge(provider));
  }

  /** Body of a purge: its Data Provider, and the counts of what it deleted and unlinked. */
  public record PurgeResponse(String dataProvider, Counts deleted, Counts unlinked) {

    static PurgeResponse of(PurgeOutcome outcome) {
      return new PurgeResponse(
          outcome.dataProvider(), Counts.of(outcome.deleted()), Counts.of(outcome.unlinked()));
    }
  }

  /** How many entities of each kind. */
  public record Counts(int competitions, int seasons, int teams, int players, int matches) {

    static Counts of(Map<Entity, Integer> counts) {
      return new Counts(
          count(counts, Entity.COMPETITION),
          count(counts, Entity.SEASON),
          count(counts, Entity.TEAM),
          count(counts, Entity.PLAYER),
          count(counts, Entity.MATCH));
    }

    private static int count(Map<Entity, Integer> counts, Entity entity) {
      Integer count = counts.get(entity);
      return count == null ? 0 : count;
    }
  }
}
