// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.Optional;

/** Port that keeps each {@link MatchLink}. */
public interface MatchLinkStore {

  /** Keeps {@code link}, replacing what was saved before under its id. */
  void save(MatchLink link);

  /**
   * Returns the link in force of the match with the reference {@code match}: the one linked last,
   * the one with the greatest id among those linked at the same instant, or empty when the match
   * has none.
   */
  Optional<MatchLink> current(ExternalReference match);

  /**
   * Returns the page that {@code page} asks for of the links in force, one per match as {@link
   * #current(ExternalReference)} chooses it, only those in {@code state} when it is present: the
   * one linked last first, then by greatest id, out of the total of such links.
   */
  Page<MatchLink> current(Optional<MatchLinkState> state, PageRequest page);
}
