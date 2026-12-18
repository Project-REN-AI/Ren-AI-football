// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.ProvidedTeam;
import ai.renai.scout.catalog.domain.RawMatch;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * A matches file of the StatsBomb Open Data, as {@code
 * contracts/statsbomb-open-data/matches.schema.json} describes it, written by the test from the
 * {@link RawMatch} each match of the file should translate into.
 */
public final class StatsBombMatchesFile {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final DateTimeFormatter KICK_OFF = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

  private final long competition;
  private final long season;
  private final ArrayNode matches = MAPPER.createArrayNode();

  /** Creates the empty file of the StatsBomb competition and season with these ids. */
  public StatsBombMatchesFile(long competition, long season) {
    this.competition = competition;
    this.season = season;
  }

  /** Adds the match with the reference {@code reference} that translates into {@code match}. */
  public StatsBombMatchesFile with(ExternalReference reference, RawMatch match) {
    ObjectNode node =
        matches
            .addObject()
            .put("match_id", Long.parseLong(reference.id()))
            .put("match_date", match.date().toString())
            .put("kick_off", KICK_OFF.format(match.startsAt().atOffset(ZoneOffset.UTC)));
    node.putObject("competition")
        .put("competition_id", competition)
        .put("competition_name", "FIFA World Cup")
        .put("country_name", "International");
    node.putObject("season").put("season_id", season).put("season_name", "2022");
    node.set("home_team", team("home", match.homeTeam()));
    node.set("away_team", team("away", match.awayTeam()));
    node.put("home_score", 3)
        .put("away_score", 3)
        .put("match_status", "available")
        .put("last_updated", "2023-02-07T23:43:31.580")
        .put("match_week", 7);
    node.putObject("metadata").put("data_version", "1.1.0");
    node.putObject("competition_stage").put("id", 26).put("name", "Final");
    return this;
  }

  /** Removes {@code field} from the last match added, as a file that lacks it. */
  public StatsBombMatchesFile withoutLast(String field) {
    ((ObjectNode) matches.get(matches.size() - 1)).remove(field);
    return this;
  }

  /** Returns the file as the Open Data serves it. */
  public String content() {
    return MAPPER.writeValueAsString(matches);
  }

  private static ObjectNode team(String side, ProvidedTeam team) {
    ObjectNode node =
        MAPPER
            .createObjectNode()
            .put(side + "_team_id", Long.parseLong(team.reference().id()))
            .put(side + "_team_name", team.name())
            .put(side + "_team_gender", "male");
    node.putObject("country").put("id", 11).put("name", team.name());
    return node;
  }
}
