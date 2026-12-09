// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Port that keeps the catalog: each {@link Competition}, {@link Season}, {@link Team} and {@link
 * Match} with one {@link ExternalReference} per Data Provider that knows it.
 */
public interface CatalogStore {

  /**
   * Runs {@code changes} so that either every change it makes to this store is kept or, when it
   * throws, none is, and returns what it returns.
   */
  <T> T atomically(Supplier<T> changes);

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
   * both already saved; keeping it again changes nothing.
   */
  void saveParticipation(UUID team, UUID season);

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
}
