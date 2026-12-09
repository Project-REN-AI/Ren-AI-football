// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.http;

import ai.renai.scout.catalog.domain.CompetitionCatalog;
import ai.renai.scout.catalog.domain.PageRequest;
import ai.renai.scout.catalog.domain.Season;
import ai.renai.scout.catalog.domain.Team;
import ai.renai.scout.catalog.domain.TeamName;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves {@code GET /seasons/{id}/teams} and {@code GET /teams/{id}}, as {@code
 * contracts/catalog/openapi.yaml} describes them.
 */
@RestController
public class TeamController {

  private final CompetitionCatalog catalog;

  /** Creates the controller that reads the teams from {@code catalog}. */
  public TeamController(CompetitionCatalog catalog) {
    this.catalog = catalog;
  }

  @InitBinder
  void bindCanonicalUuids(WebDataBinder binder) {
    CanonicalUuidEditor.registerOn(binder);
  }

  /**
   * Returns the page of the teams that play in the season with {@code id}, by their current name,
   * that {@code offset} and {@code limit} ask for.
   */
  @GetMapping("/seasons/{id}/teams")
  public PageResponse<TeamSummaryResponse> teams(
      @PathVariable UUID id,
      @RequestParam(defaultValue = "0") @Min(0) int offset,
      @RequestParam(defaultValue = "50") @Min(1) @Max(PageResponse.MAX_LIMIT) int limit) {
    return PageResponse.of(
        catalog.teams(id, new PageRequest(offset, limit)), TeamSummaryResponse::of);
  }

  /** Returns the team with {@code id}, with its current name, its former names and its seasons. */
  @GetMapping("/teams/{id}")
  public TeamResponse team(@PathVariable UUID id) {
    Team team = catalog.team(id);
    return new TeamResponse(
        team.id(),
        TeamNameResponse.of(team.currentName()),
        team.formerNames().stream().map(TeamNameResponse::of).toList(),
        catalog.seasonsOf(id).stream().map(TeamSeasonResponse::of).toList());
  }

  /** Body of a team in a listing: its Ren Football id and its current name. */
  public record TeamSummaryResponse(UUID id, String name) {

    static TeamSummaryResponse of(Team team) {
      return new TeamSummaryResponse(team.id(), team.currentName().name());
    }
  }

  /**
   * Body of a team: its Ren Football id, its current name, its former names, the latest first, and
   * the seasons it plays in, the one that starts last first; never an External Reference nor an
   * image.
   */
  public record TeamResponse(
      UUID id,
      TeamNameResponse name,
      List<TeamNameResponse> formerNames,
      List<TeamSeasonResponse> seasons) {}

  /** Body of a name of a team, from when it is in force and, unless it is current, until when. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record TeamNameResponse(String name, Instant since, @Nullable Instant until) {

    static TeamNameResponse of(TeamName name) {
      return new TeamNameResponse(name.name(), name.since(), name.until());
    }
  }

  /** Body of a season a team plays in: its id, the id of its competition and its label. */
  public record TeamSeasonResponse(UUID id, UUID competition, String label) {

    static TeamSeasonResponse of(Season season) {
      return new TeamSeasonResponse(season.id(), season.competition(), season.label());
    }
  }
}
