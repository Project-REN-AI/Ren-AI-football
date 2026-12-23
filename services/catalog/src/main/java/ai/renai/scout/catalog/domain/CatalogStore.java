// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Port that keeps the catalog: each {@link Competition}, {@link Season}, {@link Team}, {@link
 * Player} and {@link Match} with one {@link ExternalReference} per Data Provider that knows it, and
 * each {@link SquadMembership}.
 */
public interface CatalogStore {

  /**
   * Runs {@code changes} so that either every change it makes to this store is kept or, when it
   * throws, none is, and returns what it returns.
   *
   * @throws CatalogWriteConflict if the store gave up the changes because they conflicted with
   *     changes running at the same time; none is kept then
   */
  <T> T atomically(Supplier<T> changes);

  /**
   * Runs {@code reads} so that everything it reads from this store, and from the {@link
   * MatchLinkStore} of the same catalog, is as it was at one instant, whatever is committed
   * meanwhile, and returns what it returns. {@code reads} changes nothing.
   */
  <T> T snapshot(Supplier<T> reads);

  /**
   * Keeps {@code competition}, replacing the name and area saved before under its id, and links
   * {@code reference} to it. Either both changes are kept or neither is.
   *
   * @throws IllegalStateException if {@code reference} is linked to another competition, or the
   *     competition already has another reference in the same Data Provider
   */
  void saveCompetition(Competition competition, ExternalReference reference);

  /** Returns the competition saved under {@code id}, or empty when there is none. */
  Optional<Competition> competition(UUID id);

  /** Returns the competition {@code reference} is linked to, or empty when there is none. */
  Optional<Competition> competitionReferencedBy(ExternalReference reference);

  /** Returns the page {@code request} asks for of every competition, by name and then by id. */
  Page<Competition> competitions(PageRequest request);

  /**
   * Keeps {@code season}, of a competition already saved, replacing what was saved before under its
   * id, and links {@code reference} to it. Either both changes are kept or neither is.
   *
   * @throws IllegalStateException if {@code reference} is linked to another season, or the season
   *     already has another reference in the same Data Provider
   */
  void saveSeason(Season season, ExternalReference reference);

  /** Returns the season saved under {@code id}, or empty when there is none. */
  Optional<Season> season(UUID id);

  /** Returns the season {@code reference} is linked to, or empty when there is none. */
  Optional<Season> seasonReferencedBy(ExternalReference reference);

  /**
   * Returns the page {@code request} asks for of the seasons of the competition with the id {@code
   * competition}, the one that starts last first, and then by id.
   */
  Page<Season> seasons(UUID competition, PageRequest request);

  /**
   * Keeps {@code team}, replacing the names saved before under its id, and links {@code reference}
   * to it. Either both changes are kept or neither is.
   *
   * @throws IllegalStateException if {@code reference} is linked to another team, or the team
   *     already has another reference in the same Data Provider
   */
  void saveTeam(Team team, ExternalReference reference);

  /** Returns the team saved under {@code id}, or empty when there is none. */
  Optional<Team> team(UUID id);

  /** Returns the team {@code reference} is linked to, or empty when there is none. */
  Optional<Team> teamReferencedBy(ExternalReference reference);

  /**
   * Keeps that the team with the id {@code team} plays in the season with the id {@code season},
   * both already saved; adding it again changes nothing.
   */
  void addTeamToSeason(UUID season, UUID team);

  /**
   * Returns the page {@code request} asks for of the teams that play in the season with the id
   * {@code season}, by their current name and then by id.
   */
  Page<Team> teams(UUID season, PageRequest request);

  /**
   * Returns every season the team with the id {@code team} plays in, the one that starts last
   * first, and then by id.
   */
  List<Season> seasonsOf(UUID team);

  /**
   * Keeps {@code player}, replacing the name, date of birth and nationality saved before under its
   * id, and links {@code reference} to it. Either both changes are kept or neither is.
   *
   * @throws IllegalStateException if {@code reference} is linked to another player, or the player
   *     already has another reference in the same Data Provider
   */
  void savePlayer(Player player, ExternalReference reference);

  /** Returns the player saved under {@code id}, or empty when there is none. */
  Optional<Player> player(UUID id);

  /** Returns the player {@code reference} is linked to, or empty when there is none. */
  Optional<Player> playerReferencedBy(ExternalReference reference);

  /**
   * Keeps {@code membership}, of a player, a team and a season already saved, replacing the shirt
   * number and position saved before for the same player, team and season.
   */
  void saveSquadMembership(SquadMembership membership);

  /**
   * Keeps {@code squad}, memberships of players, teams and seasons already saved, each with its
   * player as {@code match} describes it, as the squad memberships {@code match} brings, in place
   * of those it brought before, then removes each membership the match brought before, does not
   * bring now and no other match brings. A membership not saved before is saved as {@code match}
   * brings it. Then, of each player and each membership that {@code match} brings or brought
   * before, each of the name, the date of birth and the nationality of the player, and of the shirt
   * number and the position of the membership, is the one of the most recent match that brings the
   * player, or the membership, and gives it, or, when none does, the one saved. Returns each
   * membership {@code match} brought before and does not bring now, with its player as saved: first
   * those it removed, as they were, then those another match still brings, as they are now. Either
   * every change is kept or none is.
   */
  List<SquadMembership> replaceMatchSquads(DatedMatch match, List<SquadMembership> squad);

  /**
   * Takes out the squad memberships the match with the reference {@code match} brought, as {@link
   * #replaceMatchSquads(DatedMatch, List)} does when the match brings none, and returns what it
   * returns.
   */
  List<SquadMembership> removeMatchSquads(ExternalReference match);

  /**
   * Returns the page {@code request} asks for of the squad memberships of the team with the id
   * {@code team} in the season with the id {@code season}, each with its player as saved, by the
   * name of the player and then by its id.
   */
  Page<SquadMembership> squad(UUID team, UUID season, PageRequest request);

  /**
   * Returns the page {@code request} asks for of the squad memberships of the player with the id
   * {@code player}, each with its team, by its current name, and its season, as saved: the season
   * that starts last first, then by the current name of the team, by the id of the team and by the
   * id of the season.
   */
  Page<PlayerSquadMembership> playerSquads(UUID player, PageRequest request);

  /**
   * Keeps {@code match}, of a season and between teams already saved, replacing what was saved
   * before under its id, and links {@code reference} to it. Either both changes are kept or neither
   * is.
   *
   * @throws IllegalStateException if {@code reference} is linked to another match, or the match
   *     already has another reference in the same Data Provider
   */
  void saveMatch(Match match, ExternalReference reference);

  /** Returns the match saved under {@code id}, or empty when there is none. */
  Optional<Match> match(UUID id);

  /** Returns the match {@code reference} is linked to, or empty when there is none. */
  Optional<Match> matchReferencedBy(ExternalReference reference);

  /**
   * Returns the page {@code request} asks for of the matches of the season with the id {@code
   * season}, by the instant they start and then by id.
   */
  Page<Match> matches(UUID season, PageRequest request);

  /**
   * Returns the reference in {@code dataProvider} of the {@code entity} with {@code id}, or empty
   * when it has none.
   */
  Optional<ExternalReference> referenceOf(
      CatalogChanged.Entity entity, UUID id, String dataProvider);

  /**
   * Returns each entity that has a reference in {@code dataProvider}, with whether another Data
   * Provider has a reference of it too.
   */
  List<ReferencedEntity> referencedIn(String dataProvider);

  /**
   * Removes the {@code entity} with {@code id} with every reference of it, and with the squad
   * memberships and the teams of a season of a removed team or season and the squad memberships of
   * a removed player, together with what each match brought of those memberships, and returns
   * {@code true}. Removes nothing and returns {@code false} when nothing is saved under {@code id},
   * while a match is of the season or between the team, or while a season is of the competition.
   */
  boolean delete(CatalogChanged.Entity entity, UUID id);

  /**
   * Removes the reference in {@code dataProvider} of the {@code entity} with {@code id}, and keeps
   * the entity with its other references.
   */
  void unlink(CatalogChanged.Entity entity, UUID id, String dataProvider);

  /** Returns every squad membership of the player with the id {@code player}, as saved. */
  List<SquadMembership> squadMembershipsOf(UUID player);
}
