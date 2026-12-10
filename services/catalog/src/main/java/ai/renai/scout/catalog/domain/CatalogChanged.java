// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Domain event of a change to the {@code entity} with {@code id}, committed to the catalog, with
 * the {@link Season} and the {@link Competition} it belongs to, when it belongs to one. It carries
 * every id its handler needs, so that it can be handled after the entity is gone. It stays inside
 * the service. See ADR-0025.
 */
public record CatalogChanged(
    Entity entity, UUID id, @Nullable UUID season, @Nullable UUID competition) {

  /** The kinds of entity of the catalog whose changes are told. */
  public enum Entity {
    COMPETITION,
    SEASON,
    MATCH,
    TEAM,
    PLAYER
  }

  /** Returns the change of the competition with {@code id}. */
  public static CatalogChanged competition(UUID id) {
    return new CatalogChanged(Entity.COMPETITION, id, null, null);
  }

  /** Returns the change of the season with {@code id} of the competition {@code competition}. */
  public static CatalogChanged season(UUID id, UUID competition) {
    return new CatalogChanged(Entity.SEASON, id, null, competition);
  }

  /**
   * Returns the change of the match with {@code id} of the season {@code season} of the competition
   * {@code competition}.
   */
  public static CatalogChanged match(UUID id, UUID season, UUID competition) {
    return new CatalogChanged(Entity.MATCH, id, season, competition);
  }

  /** Returns the change of the player with {@code id}. */
  public static CatalogChanged player(UUID id) {
    return new CatalogChanged(Entity.PLAYER, id, null, null);
  }

  /**
   * Returns the change of the team with {@code id} that plays in the season {@code season} of the
   * competition {@code competition}.
   */
  public static CatalogChanged team(UUID id, UUID season, UUID competition) {
    return new CatalogChanged(Entity.TEAM, id, season, competition);
  }

  /** Returns the change of the team with {@code id}, apart from any season it plays in. */
  public static CatalogChanged team(UUID id) {
    return new CatalogChanged(Entity.TEAM, id, null, null);
  }
}
