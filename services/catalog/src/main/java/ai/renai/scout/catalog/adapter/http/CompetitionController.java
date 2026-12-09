// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.http;

import ai.renai.scout.catalog.domain.Competition;
import ai.renai.scout.catalog.domain.CompetitionCatalog;
import ai.renai.scout.catalog.domain.PageRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves {@code GET /competitions} and {@code GET /competitions/{id}}, as {@code
 * contracts/catalog/openapi.yaml} describes them.
 */
@RestController
@RequestMapping("/competitions")
public class CompetitionController {

  private static final int MAX_LIMIT = 200;

  private final CompetitionCatalog catalog;

  /** Creates the controller that reads the competitions from {@code catalog}. */
  public CompetitionController(CompetitionCatalog catalog) {
    this.catalog = catalog;
  }

  @InitBinder
  void bindCanonicalUuids(WebDataBinder binder) {
    CanonicalUuidEditor.registerOn(binder);
  }

  /** Returns the page of competitions, by name, that {@code offset} and {@code limit} ask for. */
  @GetMapping
  public PageResponse<CompetitionResponse> competitions(
      @RequestParam(defaultValue = "0") @Min(0) int offset,
      @RequestParam(defaultValue = "50") @Min(1) @Max(MAX_LIMIT) int limit) {
    return PageResponse.of(
        catalog.competitions(new PageRequest(offset, limit)), CompetitionResponse::of);
  }

  /** Returns the competition with {@code id}. */
  @GetMapping("/{id}")
  public CompetitionResponse competition(@PathVariable UUID id) {
    return CompetitionResponse.of(catalog.competition(id));
  }

  /** Body of a competition: its Ren Football id, name and area, without External References. */
  public record CompetitionResponse(UUID id, String name, String area) {

    static CompetitionResponse of(Competition competition) {
      return new CompetitionResponse(competition.id(), competition.name(), competition.area());
    }
  }
}
