// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * What the management port does with the Match Links: list those in force, see the one of a match,
 * tell how a Data Provider identifies what a match of the catalog has, and link a match again from
 * its current Raw Records, as {@link MatchLinking} links a batch.
 */
public final class MatchLinkManagement {

  private final CatalogStore catalog;
  private final MatchLinkStore store;
  private final MatchLinking linking;

  /**
   * Creates the management that reads the matches from {@code catalog} and their links from {@code
   * links}, and relinks with {@code linking}.
   */
  public MatchLinkManagement(CatalogStore catalog, MatchLinkStore links, MatchLinking linking) {
    this.catalog = catalog;
    this.store = links;
    this.linking = linking;
  }

  /**
   * Returns the page that {@code page} asks for of the links in force, only those in {@code state}
   * when it is present, the one linked last first.
   */
  public Page<MatchLink> links(Optional<MatchLinkState> state, PageRequest page) {
    return store.current(state, page);
  }

  /**
   * Returns the link in force of the match with the reference {@code match}.
   *
   * @throws MatchLinkNotFoundError if the match has no link
   */
  public MatchLink link(ExternalReference match) {
    return store.current(match).orElseThrow(() -> new MatchLinkNotFoundError(match));
  }

  /**
   * Returns how {@code dataProvider} identifies the match with {@code id}, its teams and the
   * players of its lineups, all as they were at one instant.
   *
   * @throws MatchNotFoundError if no match has {@code id}
   * @throws MatchLinkNotFoundError if no link in force of a match of {@code dataProvider} that is
   *     {@code LINKED} or {@code CREATED} has it
   */
  public MatchReferences references(UUID id, String dataProvider) {
    return catalog.snapshot(() -> {
      Match match = catalog.match(id).orElseThrow(() -> new MatchNotFoundError(id));
      MatchLink link =
          catalog
              .referenceOf(CatalogChanged.Entity.MATCH, id, dataProvider)
              .flatMap(reference -> store.currentOf(id, dataProvider))
              .orElseThrow(() -> new MatchLinkNotFoundError(id, dataProvider));
      LinkedTeams teams = Objects.requireNonNull(link.teams());
      LinkedTeams sides =
          teams.sidesOf(
              match, team -> catalog.referenceOf(CatalogChanged.Entity.TEAM, team, dataProvider));
      return new MatchReferences(
          new EntityReference(id, link.match()),
          sides.home(),
          sides.away(),
          playersOf(link, dataProvider));
    });
  }

  private List<EntityReference> playersOf(MatchLink link, String dataProvider) {
    return Stream.concat(link.linked().stream(), link.created().stream())
        .filter(entity -> entity.entity() == CatalogChanged.Entity.PLAYER)
        .flatMap(player ->
            catalog
                .referenceOf(CatalogChanged.Entity.PLAYER, player.id(), dataProvider)
                .map(reference -> new EntityReference(player.id(), reference))
                .stream())
        .toList();
  }

  /**
   * Links the match with the reference {@code match} again, from the batch of its link in force
   * read as its Raw Records describe it now, and returns the new link, which is then in force.
   *
   * @throws MatchLinkNotFoundError if the match has no link
   */
  public MatchLink relink(ExternalReference match) {
    return linking.link(link(match).batch());
  }
}
