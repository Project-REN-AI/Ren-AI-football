// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.management;

import ai.renai.scout.catalog.adapter.http.CanonicalUuidEditor;
import ai.renai.scout.catalog.domain.EntityReference;
import ai.renai.scout.catalog.domain.MatchLinkManagement;
import ai.renai.scout.catalog.domain.MatchReferences;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves {@code GET /matches/{id}/references/{provider}} on the management port only, as {@code
 * contracts/catalog/openapi.yaml} describes it.
 */
@RestController
public class MatchReferencesController {

  private final MatchLinkManagement management;

  /** Creates the controller that reads the references with {@code management}. */
  public MatchReferencesController(MatchLinkManagement management) {
    this.management = management;
  }

  @InitBinder
  void bindCanonicalUuids(WebDataBinder binder) {
    CanonicalUuidEditor.registerOn(binder);
  }

  /**
   * Returns the ids that the Data Provider {@code provider} gives the match with {@code id}, its
   * teams and the players of its lineups.
   */
  @GetMapping("/matches/{id}/references/{provider}")
  public MatchReferencesResponse references(@PathVariable UUID id, @PathVariable String provider) {
    return MatchReferencesResponse.of(management.references(id, provider));
  }

  /** Body of the references of a match: those of the match, of its teams and of its players. */
  public record MatchReferencesResponse(
      String dataProvider,
      ReferenceResponse match,
      ReferenceResponse homeTeam,
      ReferenceResponse awayTeam,
      List<ReferenceResponse> players) {

    static MatchReferencesResponse of(MatchReferences references) {
      return new MatchReferencesResponse(
          references.match().reference().dataProvider(),
          ReferenceResponse.of(references.match()),
          ReferenceResponse.of(references.homeTeam()),
          ReferenceResponse.of(references.awayTeam()),
          references.players().stream().map(ReferenceResponse::of).toList());
    }
  }

  /** An entity by its Ren Football id and the id the Data Provider gives it. */
  public record ReferenceResponse(UUID id, String externalId) {

    static ReferenceResponse of(EntityReference entity) {
      return new ReferenceResponse(entity.id(), entity.reference().id());
    }
  }
}
