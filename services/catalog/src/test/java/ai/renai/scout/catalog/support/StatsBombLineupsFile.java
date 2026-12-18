// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.ProvidedSquadMembership;
import ai.renai.scout.catalog.domain.ProvidedTeam;
import ai.renai.scout.catalog.domain.RawMatch;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * A lineups file of the StatsBomb Open Data, as {@code
 * contracts/statsbomb-open-data/lineups.schema.json} describes it, written by the test from the
 * squads of the {@link RawMatch} it should translate into: each player with one position, or none
 * when its membership has no position, and a country only when it has a nationality.
 */
public final class StatsBombLineupsFile {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private final ArrayNode lineups = MAPPER.createArrayNode();

  /** Creates the file of the lineups of the home and the away teams of {@code match}. */
  public StatsBombLineupsFile(RawMatch match) {
    lineup(match.homeTeam(), match.homeSquad());
    lineup(match.awayTeam(), match.awaySquad());
  }

  /**
   * Sets the node at the JSON Pointer {@code pointer} to the JSON {@code value}; an index one past
   * the end of a list adds to it.
   */
  public StatsBombLineupsFile changed(String pointer, String value) {
    String parentPointer = pointer.substring(0, pointer.lastIndexOf('/'));
    String field = pointer.substring(pointer.lastIndexOf('/') + 1);
    JsonNode parent = lineups.at(parentPointer);
    JsonNode node = MAPPER.readTree(value);
    if (parent instanceof ArrayNode array) {
      int index = Integer.parseInt(field);
      if (index == array.size()) {
        array.add(node);
      } else {
        array.set(index, node);
      }
    } else {
      ((ObjectNode) parent).set(field, node);
    }
    return this;
  }

  /** Removes the node at the JSON Pointer {@code pointer}. */
  public StatsBombLineupsFile without(String pointer) {
    String parentPointer = pointer.substring(0, pointer.lastIndexOf('/'));
    String field = pointer.substring(pointer.lastIndexOf('/') + 1);
    JsonNode parent = lineups.at(parentPointer);
    if (parent instanceof ArrayNode array) {
      array.remove(Integer.parseInt(field));
    } else {
      ((ObjectNode) parent).remove(field);
    }
    return this;
  }

  /**
   * Applies {@code change}: {@code pointer=value} sets the node at the JSON Pointer to the JSON
   * value, as {@link #changed}, and a bare {@code pointer} removes it, as {@link #without}.
   */
  public StatsBombLineupsFile changedBy(String change) {
    String[] pointerAndValue = change.split("=", 2);
    return pointerAndValue.length == 2
        ? changed(pointerAndValue[0], pointerAndValue[1])
        : without(pointerAndValue[0]);
  }

  /** Returns the file as the Open Data serves it. */
  public String content() {
    return MAPPER.writeValueAsString(lineups);
  }

  private void lineup(ProvidedTeam team, List<ProvidedSquadMembership> squad) {
    ObjectNode lineup =
        lineups
            .addObject()
            .put("team_id", Long.parseLong(team.reference().id()))
            .put("team_name", team.name());
    ArrayNode players = lineup.putArray("lineup");
    for (ProvidedSquadMembership membership : squad) {
      ObjectNode player =
          players
              .addObject()
              .put("player_id", Long.parseLong(membership.player().reference().id()))
              .put("player_name", membership.player().name())
              .putNull("player_nickname")
              .put("jersey_number", membership.shirtNumber());
      if (membership.player().nationality() != null) {
        player.putObject("country").put("id", 11).put("name", membership.player().nationality());
      }
      player.putArray("cards");
      ArrayNode positions = player.putArray("positions");
      if (membership.position() != null) {
        positions
            .addObject()
            .put("position_id", 17)
            .put("position", membership.position())
            .put("from", "00:00")
            .putNull("to")
            .put("from_period", 1)
            .putNull("to_period")
            .put("start_reason", "Starting XI")
            .put("end_reason", "Final Whistle");
      }
    }
  }
}
