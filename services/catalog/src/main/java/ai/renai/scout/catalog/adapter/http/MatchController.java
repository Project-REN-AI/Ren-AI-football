// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.http;

import ai.renai.scout.catalog.domain.CompetitionCatalog;
import ai.renai.scout.catalog.domain.Match;
import ai.renai.scout.catalog.domain.MatchResult;
import ai.renai.scout.catalog.domain.MatchStatus;
import ai.renai.scout.catalog.domain.PageRequest;
import ai.renai.scout.catalog.domain.Team;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves {@code GET /seasons/{id}/matches} and {@code GET /matches/{id}}, as {@code
 * contracts/catalog/openapi.yaml} describes them.
 */
@RestController
public class MatchController {

  private final CompetitionCatalog catalog;

  /** Creates the controller that reads the matches from {@code catalog}. */
  public MatchController(CompetitionCatalog catalog) {
    this.catalog = catalog;
  }

  @InitBinder
  void bindCanonicalUuids(WebDataBinder binder) {
    CanonicalUuidEditor.registerOn(binder);
  }

  /**
   * Returns the page of the matches of the season with {@code id}, by the instant they start, that
   * {@code offset} and {@code limit} ask for.
   */
  @GetMapping("/seasons/{id}/matches")
  public PageResponse<MatchResponse> matches(
      @PathVariable UUID id,
      @RequestParam(defaultValue = "0") @Min(0) int offset,
      @RequestParam(defaultValue = "50") @Min(1) @Max(PageResponse.MAX_LIMIT) int limit) {
    Map<UUID, Team> teams = new HashMap<>();
    return PageResponse.of(
        catalog.matches(id, new PageRequest(offset, limit)),
        match -> MatchResponse.of(match, team -> teams.computeIfAbsent(team, catalog::team)));
  }

  /** Returns the match with {@code id}, with the name each team had when it starts. */
  @GetMapping("/matches/{id}")
  public MatchResponse match(@PathVariable UUID id) {
    return MatchResponse.of(catalog.match(id), catalog::team);
  }

  /**
   * Body of a match: its Ren Football id, the id of its season, its home and away teams, the
   * instant it starts, its status and, once it is finished, its result; never the External
   * References of its teams.
   */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record MatchResponse(
      UUID id,
      UUID season,
      MatchTeamResponse homeTeam,
      MatchTeamResponse awayTeam,
      Instant startsAt,
      MatchStatus status,
      @Nullable ResultResponse result) {

    static MatchResponse of(Match match, Function<UUID, Team> teams) {
      MatchResult result = match.result();
      return new MatchResponse(
          match.id(),
          match.season(),
          MatchTeamResponse.of(teams.apply(match.homeTeam()), match.startsAt()),
          MatchTeamResponse.of(teams.apply(match.awayTeam()), match.startsAt()),
          match.startsAt(),
          match.status(),
          result == null ? null : ResultResponse.of(result));
    }
  }

  /** Body of a team of a match: its Ren Football id and the name it had when the match starts. */
  public record MatchTeamResponse(UUID id, String name) {

    static MatchTeamResponse of(Team team, Instant startsAt) {
      return new MatchTeamResponse(team.id(), team.nameAt(startsAt));
    }
  }

  /**
   * Body of the result of a match: the goals of regular time and, when the match had them, those of
   * extra time and of the penalty shoot-out.
   */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record ResultResponse(
      GoalsResponse regularTime,
      @Nullable GoalsResponse extraTime,
      @Nullable GoalsResponse penalties) {

    static ResultResponse of(MatchResult result) {
      return new ResultResponse(
          GoalsResponse.of(result.regularTime()),
          GoalsResponse.ofNullable(result.extraTime()),
          GoalsResponse.ofNullable(result.penalties()));
    }
  }

  /** Body of the goals of the home and the away team in one part of a match. */
  public record GoalsResponse(int home, int away) {

    static GoalsResponse of(MatchResult.Goals goals) {
      return new GoalsResponse(goals.home(), goals.away());
    }

    static @Nullable GoalsResponse ofNullable(MatchResult.@Nullable Goals goals) {
      return goals == null ? null : of(goals);
    }
  }
}
