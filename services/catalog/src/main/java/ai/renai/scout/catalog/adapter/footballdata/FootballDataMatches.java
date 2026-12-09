// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import static ai.renai.scout.catalog.adapter.footballdata.FootballDataJson.count;
import static ai.renai.scout.catalog.adapter.footballdata.FootballDataJson.id;
import static ai.renai.scout.catalog.adapter.footballdata.FootballDataJson.instant;
import static ai.renai.scout.catalog.adapter.footballdata.FootballDataJson.invalidResponse;
import static ai.renai.scout.catalog.adapter.footballdata.FootballDataJson.text;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.MatchResult;
import ai.renai.scout.catalog.domain.MatchStatus;
import ai.renai.scout.catalog.domain.ProvidedMatch;
import ai.renai.scout.catalog.domain.ProvidedTeam;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

final class FootballDataMatches {

  private static final String EXTRA_TIME = "extraTime";

  private FootballDataMatches() {}

  static ProvidedMatch translate(JsonNode match) {
    MatchStatus status = status(text(match, "status"));
    return new ProvidedMatch(
        reference(match),
        reference(match.path("season")),
        team(match.path("homeTeam")),
        team(match.path("awayTeam")),
        instant(match, "utcDate"),
        status,
        status == MatchStatus.FINISHED ? result(match.path("score")) : null);
  }

  private static ExternalReference reference(JsonNode entity) {
    return new ExternalReference(FootballDataOrgDataProvider.DATA_PROVIDER, id(entity));
  }

  private static ProvidedTeam team(JsonNode team) {
    return new ProvidedTeam(reference(team), text(team, "name"));
  }

  private static MatchStatus status(String status) {
    return switch (status) {
      case "SCHEDULED", "TIMED" -> MatchStatus.SCHEDULED;
      case "IN_PLAY", "PAUSED", "LIVE", "EXTRA_TIME", "PENALTY_SHOOTOUT" -> MatchStatus.IN_PLAY;
      case "FINISHED", "AWARDED" -> MatchStatus.FINISHED;
      case "POSTPONED", "SUSPENDED" -> MatchStatus.POSTPONED;
      case "CANCELLED" -> MatchStatus.CANCELLED;
      default -> throw invalidResponse("the unknown match status " + status);
    };
  }

  private static MatchResult result(JsonNode score) {
    String duration = text(score, "duration");
    return switch (duration) {
      case "REGULAR" -> new MatchResult(goals(score, "fullTime"), null, null);
      case "EXTRA_TIME" ->
          new MatchResult(goals(score, "regularTime"), goals(score, EXTRA_TIME), null);
      case "PENALTY_SHOOTOUT" ->
          new MatchResult(
              goals(score, "regularTime"),
              optionalGoals(score, EXTRA_TIME),
              goals(score, "penalties"));
      default -> throw invalidResponse("the unknown score duration " + duration);
    };
  }

  private static MatchResult.Goals goals(JsonNode score, String part) {
    JsonNode goals = score.path(part);
    return new MatchResult.Goals(count(goals, "home"), count(goals, "away"));
  }

  private static MatchResult.@Nullable Goals optionalGoals(JsonNode score, String part) {
    JsonNode goals = score.path(part);
    boolean absent =
        goals.isMissingNode()
            || goals.isNull()
            || (goals.path("home").isNull() && goals.path("away").isNull());
    return absent ? null : goals(score, part);
  }
}
