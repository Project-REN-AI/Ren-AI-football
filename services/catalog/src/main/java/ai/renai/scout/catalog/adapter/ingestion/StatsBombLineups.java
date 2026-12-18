// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.ingestion;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.ProvidedPlayer;
import ai.renai.scout.catalog.domain.ProvidedSquadMembership;
import ai.renai.scout.catalog.domain.RawMatch;
import ai.renai.scout.catalog.domain.RawRecordFailure;
import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

final class StatsBombLineups {

  private static final String MISSING_FIELD = "missing-field";
  private static final String SCHEMA = "/contracts/statsbomb-open-data/lineups.schema.json";
  private static final Schema LINEUPS_SCHEMA = readLineupsSchema();

  private StatsBombLineups() {}

  static RawMatch translate(JsonNode lineups, RawMatch match) {
    List<Error> violations = LINEUPS_SCHEMA.validate(lineups);
    if (!violations.isEmpty()) {
      throw new RawRecordFailure(
          MISSING_FIELD, "the lineups file breaks its schema: " + violations.getFirst());
    }
    ExternalReference homeTeam = match.homeTeam().reference();
    ExternalReference awayTeam = match.awayTeam().reference();
    Map<String, List<ProvidedSquadMembership>> squads = new HashMap<>();
    for (JsonNode lineup : lineups) {
      String team = id(lineup, "team_id");
      if (!team.equals(homeTeam.id()) && !team.equals(awayTeam.id())) {
        throw new RawRecordFailure(
            "team-not-in-match", "the lineups file has a lineup of the team " + team);
      }
      if (squads.put(team, squad(lineup.path("lineup"))) != null) {
        throw new RawRecordFailure(
            "duplicate-lineup", "the lineups file has more than one lineup of the team " + team);
      }
    }
    return new RawMatch(
        match.date(),
        match.startsAt(),
        match.homeTeam(),
        match.awayTeam(),
        match.seasonStart(),
        match.seasonEnd(),
        squad(squads, homeTeam),
        squad(squads, awayTeam));
  }

  private static List<ProvidedSquadMembership> squad(
      Map<String, List<ProvidedSquadMembership>> squads, ExternalReference team) {
    List<ProvidedSquadMembership> squad = squads.get(team.id());
    if (squad == null) {
      throw new RawRecordFailure(
          "lineup-missing", "the lineups file has no lineup of the team " + team.id());
    }
    return squad;
  }

  private static List<ProvidedSquadMembership> squad(JsonNode lineup) {
    List<ProvidedSquadMembership> squad = new ArrayList<>();
    for (JsonNode player : lineup) {
      squad.add(
          new ProvidedSquadMembership(
              new ProvidedPlayer(
                  new ExternalReference(StatsBombMatches.DATA_PROVIDER, id(player, "player_id")),
                  text(player, "player_name"),
                  null,
                  nationality(player.path("country"))),
              shirtNumber(player.path("jersey_number")),
              position(player.path("positions"))));
    }
    return squad;
  }

  private static int shirtNumber(JsonNode jerseyNumber) {
    if (!jerseyNumber.isInt()) {
      throw missing("jersey_number");
    }
    return jerseyNumber.intValue();
  }

  private static @Nullable String nationality(JsonNode country) {
    return country.isMissingNode() ? null : text(country, "name");
  }

  private static @Nullable String position(JsonNode positions) {
    return positions.isEmpty() ? null : text(positions.get(0), "position");
  }

  private static String id(JsonNode entity, String field) {
    JsonNode id = entity.path(field);
    if (!id.isIntegralNumber()) {
      throw missing(field);
    }
    return id.asString();
  }

  private static String text(JsonNode entity, String field) {
    String text = entity.path(field).stringValue();
    if (text.isBlank()) {
      throw missing(field);
    }
    return text;
  }

  private static RawRecordFailure missing(String field) {
    return new RawRecordFailure(
        MISSING_FIELD, "a lineup of the lineups file lacks " + field + " or carries another type");
  }

  private static Schema readLineupsSchema() {
    try (InputStream schema =
        Objects.requireNonNull(
            StatsBombLineups.class.getResourceAsStream(SCHEMA), "the classpath has no " + SCHEMA)) {
      return SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
          .getSchema(new String(schema.readAllBytes(), StandardCharsets.UTF_8), InputFormat.JSON);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
