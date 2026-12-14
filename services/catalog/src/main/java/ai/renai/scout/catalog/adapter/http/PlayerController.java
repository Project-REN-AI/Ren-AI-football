// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.http;

import ai.renai.scout.catalog.domain.CompetitionCatalog;
import ai.renai.scout.catalog.domain.PageRequest;
import ai.renai.scout.catalog.domain.Player;
import ai.renai.scout.catalog.domain.PlayerSquadMembership;
import ai.renai.scout.catalog.domain.SquadMembership;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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
 * Serves {@code GET /players/{id}}, {@code GET /players/{id}/squads} and {@code GET
 * /teams/{id}/squad}, as {@code contracts/catalog/openapi.yaml} describes them.
 */
@RestController
public class PlayerController {

  private final CompetitionCatalog catalog;

  /** Creates the controller that reads the players and the squads from {@code catalog}. */
  public PlayerController(CompetitionCatalog catalog) {
    this.catalog = catalog;
  }

  @InitBinder
  void bindCanonicalUuids(WebDataBinder binder) {
    CanonicalUuidEditor.registerOn(binder);
  }

  /** Returns the player with {@code id}. */
  @GetMapping("/players/{id}")
  public PlayerResponse player(@PathVariable UUID id) {
    Player player = catalog.player(id);
    return new PlayerResponse(
        player.id(), player.name(), player.dateOfBirth(), player.nationality());
  }

  /**
   * Returns the page of the squad memberships of the player with {@code id}, the season that starts
   * last first, that {@code offset} and {@code limit} ask for.
   */
  @GetMapping("/players/{id}/squads")
  public PageResponse<PlayerSquadMembershipResponse> playerSquads(
      @PathVariable UUID id,
      @RequestParam(defaultValue = "0") @Min(0) int offset,
      @RequestParam(defaultValue = "50") @Min(1) @Max(PageResponse.MAX_LIMIT) int limit) {
    return PageResponse.of(
        catalog.playerSquads(id, new PageRequest(offset, limit)),
        PlayerSquadMembershipResponse::of);
  }

  /**
   * Returns the page of the squad of the team with {@code id} in {@code season}, by the name of the
   * player, that {@code offset} and {@code limit} ask for.
   */
  @GetMapping("/teams/{id}/squad")
  public PageResponse<SquadMembershipResponse> squad(
      @PathVariable UUID id,
      @RequestParam UUID season,
      @RequestParam(defaultValue = "0") @Min(0) int offset,
      @RequestParam(defaultValue = "50") @Min(1) @Max(PageResponse.MAX_LIMIT) int limit) {
    return PageResponse.of(
        catalog.squad(id, season, new PageRequest(offset, limit)), SquadMembershipResponse::of);
  }

  /**
   * Body of a player: its Ren Football id, its name and, when known, its date of birth and its
   * nationality; never an External Reference nor an image.
   */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record PlayerResponse(
      UUID id, String name, @Nullable LocalDate dateOfBirth, @Nullable String nationality) {}

  /**
   * Body of a squad membership: the player, by its Ren Football id and name, and, when known, the
   * shirt number and the position.
   */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record SquadMembershipResponse(
      SquadPlayerResponse player, @Nullable Integer shirtNumber, @Nullable String position) {

    static SquadMembershipResponse of(SquadMembership membership) {
      return new SquadMembershipResponse(
          new SquadPlayerResponse(membership.player().id(), membership.player().name()),
          membership.shirtNumber(),
          membership.position());
    }
  }

  /** Body of the player of a squad membership: its Ren Football id and its name. */
  public record SquadPlayerResponse(UUID id, String name) {}

  /**
   * Body of a squad membership of a player: the team, by its Ren Football id and current name, the
   * season, by its id, the id of its competition and its label, and, when known, the shirt number
   * and the position.
   */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record PlayerSquadMembershipResponse(
      TeamController.TeamSummaryResponse team,
      TeamController.TeamSeasonResponse season,
      @Nullable Integer shirtNumber,
      @Nullable String position) {

    static PlayerSquadMembershipResponse of(PlayerSquadMembership membership) {
      return new PlayerSquadMembershipResponse(
          new TeamController.TeamSummaryResponse(membership.team(), membership.teamName()),
          TeamController.TeamSeasonResponse.of(membership.season()),
          membership.shirtNumber(),
          membership.position());
    }
  }
}
