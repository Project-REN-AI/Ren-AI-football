// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.Optional;

/**
 * What the maintainer does with the Match Links: list those in force, see the one of a match and
 * link a match again from its current Raw Records, as {@link MatchLinking} links a batch.
 */
public final class MatchLinkManagement {

  private final MatchLinkStore store;
  private final MatchLinking linking;

  /**
   * Creates the management that reads the links from {@code links} and relinks with {@code
   * linking}.
   */
  public MatchLinkManagement(MatchLinkStore links, MatchLinking linking) {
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
   * Links the match with the reference {@code match} again, from the batch of its link in force
   * read as its Raw Records describe it now, and returns the new link, which is then in force.
   *
   * @throws MatchLinkNotFoundError if the match has no link
   */
  public MatchLink relink(ExternalReference match) {
    return linking.link(link(match).batch());
  }
}
