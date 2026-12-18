// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

/**
 * How a {@link MatchLink} ended: {@code LINKED} to a match the catalog already had, {@code CREATED}
 * a match the catalog lacked, {@code UNLINKED} because the catalog cannot tell which entity is the
 * one the Raw Records describe, or {@code FAILED} because the Raw Records could not describe the
 * match.
 */
public enum MatchLinkState {
  LINKED,
  CREATED,
  UNLINKED,
  FAILED
}
