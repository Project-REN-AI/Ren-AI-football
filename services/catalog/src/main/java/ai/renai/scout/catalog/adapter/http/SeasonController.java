// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.http;

import ai.renai.scout.catalog.domain.CompetitionCatalog;
import ai.renai.scout.catalog.domain.Page;
import ai.renai.scout.catalog.domain.PageRequest;
import ai.renai.scout.catalog.domain.Season;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves {@code GET /competitions/{id}/seasons} and {@code GET /seasons/{id}}, as {@code
 * contracts/catalog/openapi.yaml} describes them.
 */
@RestController
public class SeasonController {

  private final CompetitionCatalog catalog;

  /** Creates the controller that reads the seasons from {@code catalog}. */
  public SeasonController(CompetitionCatalog catalog) {
    this.catalog = catalog;
  }

  @InitBinder
  void bindCanonicalUuids(WebDataBinder binder) {
    CanonicalUuidEditor.registerOn(binder);
  }

  /**
   * Returns the page of the seasons of the competition with {@code id}, the one that starts last
   * first, that {@code offset} and {@code limit} ask for.
   */
  @GetMapping("/competitions/{id}/seasons")
  public PageResponse<SeasonResponse> seasons(
      @PathVariable UUID id,
      @RequestParam(defaultValue = "0") @Min(0) int offset,
      @RequestParam(defaultValue = "50") @Min(1) @Max(PageResponse.MAX_LIMIT) int limit) {
    Page<Season> page = catalog.seasons(id, new PageRequest(offset, limit));
    @Nullable Instant updatedAt =
        page.items().isEmpty() ? null : catalog.updatedAt(page.items().getFirst()).orElse(null);
    return PageResponse.of(page, season -> SeasonResponse.of(season, updatedAt));
  }

  /** Returns the season with {@code id}, with when it was last updated. */
  @GetMapping("/seasons/{id}")
  public SeasonResponse season(@PathVariable UUID id) {
    Season season = catalog.season(id);
    return SeasonResponse.of(season, catalog.updatedAt(season).orElse(null));
  }

  /**
   * Body of a season: its Ren Football id, the id of its competition, its label, the dates it
   * starts and ends and, once a Catalog Sync has synced it, when it was last updated.
   */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record SeasonResponse(
      UUID id,
      UUID competition,
      String label,
      LocalDate startDate,
      LocalDate endDate,
      @Nullable Instant updatedAt) {

    static SeasonResponse of(Season season, @Nullable Instant updatedAt) {
      return new SeasonResponse(
          season.id(),
          season.competition(),
          season.label(),
          season.startDate(),
          season.endDate(),
          updatedAt);
    }
  }
}
