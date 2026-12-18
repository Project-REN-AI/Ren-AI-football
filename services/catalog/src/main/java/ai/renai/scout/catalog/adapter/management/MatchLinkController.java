// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.management;

import ai.renai.scout.catalog.adapter.http.PageResponse;
import ai.renai.scout.catalog.domain.CatalogChanged;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.IngestionBatchIngested;
import ai.renai.scout.catalog.domain.LinkedEntity;
import ai.renai.scout.catalog.domain.MatchLink;
import ai.renai.scout.catalog.domain.MatchLinkManagement;
import ai.renai.scout.catalog.domain.MatchLinkState;
import ai.renai.scout.catalog.domain.PageRequest;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.math.BigInteger;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves {@code GET /match-links}, {@code GET /match-links/{provider}/{match}} and {@code POST
 * /match-links/{provider}/{match}/relinking} on the management port only, as {@code
 * contracts/catalog/openapi.yaml} describes them.
 */
@RestController
@RequestMapping("/match-links")
public class MatchLinkController {

  private final MatchLinkManagement management;

  /** Creates the controller that reads and relinks with {@code management}. */
  public MatchLinkController(MatchLinkManagement management) {
    this.management = management;
  }

  /**
   * Returns the page that {@code offset} and {@code limit} ask for of the Match Links in force,
   * only those in {@code state} when it is given, the one linked last first.
   */
  @GetMapping
  public PageResponse<MatchLinkResponse> links(
      @RequestParam Optional<MatchLinkState> state,
      @RequestParam(defaultValue = "0") @Min(0) int offset,
      @RequestParam(defaultValue = "50") @Min(1) @Max(PageResponse.MAX_LIMIT) int limit) {
    return PageResponse.of(
        management.links(state, new PageRequest(offset, limit)), MatchLinkResponse::of);
  }

  /**
   * Returns the Match Link in force of the match {@code match} of the Data Provider {@code
   * provider}.
   */
  @GetMapping("/{provider}/{match}")
  public MatchLinkResponse link(@PathVariable String provider, @PathVariable String match) {
    return MatchLinkResponse.of(management.link(new ExternalReference(provider, match)));
  }

  /**
   * Links the match {@code match} of the Data Provider {@code provider} again from its current Raw
   * Records and returns the new Match Link.
   */
  @PostMapping("/{provider}/{match}/relinking")
  public MatchLinkResponse relink(@PathVariable String provider, @PathVariable String match) {
    return MatchLinkResponse.of(management.relink(new ExternalReference(provider, match)));
  }

  /**
   * Body of a Match Link: its id, the id of its batch, the match and edition of the batch, the
   * version of its lineups, its state, the reason of a link that is {@code UNLINKED} or {@code
   * FAILED}, what it linked and created, and when.
   */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record MatchLinkResponse(
      UUID id,
      UUID batch,
      ReferenceResponse match,
      EditionResponse edition,
      LineupsResponse lineups,
      MatchLinkState state,
      @Nullable String reason,
      List<EntityResponse> linked,
      List<EntityResponse> created,
      Instant linkedAt) {

    static MatchLinkResponse of(MatchLink link) {
      IngestionBatchIngested batch = link.batch();
      return new MatchLinkResponse(
          link.id(),
          batch.batch(),
          new ReferenceResponse(batch.match().dataProvider(), batch.match().id()),
          new EditionResponse(batch.edition().competition().id(), batch.edition().season().id()),
          new LineupsResponse(batch.lineups().id(), batch.lineups().version()),
          link.state(),
          link.reason(),
          link.linked().stream().map(EntityResponse::of).toList(),
          link.created().stream().map(EntityResponse::of).toList(),
          link.linkedAt());
    }
  }

  /** A match by the id its Data Provider gives it. */
  public record ReferenceResponse(String dataProvider, String id) {}

  /** An edition by the ids its Data Provider gives its competition and season. */
  public record EditionResponse(String competition, String season) {}

  /** The version of the lineups Raw Record. */
  public record LineupsResponse(UUID rawRecord, BigInteger version) {}

  /** An entity of the catalog by its kind and Ren Football id. */
  public record EntityResponse(CatalogChanged.Entity entity, UUID id) {

    static EntityResponse of(LinkedEntity entity) {
      return new EntityResponse(entity.entity(), entity.id());
    }
  }
}
