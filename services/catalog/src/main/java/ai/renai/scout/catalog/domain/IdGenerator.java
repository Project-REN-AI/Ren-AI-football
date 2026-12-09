// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.UUID;

/** The only source of the ids of new catalog entities for the domain. */
@FunctionalInterface
public interface IdGenerator {

  /**
   * Returns a new UUIDv7 (RFC 9562) whose text sorts after every id this generator returned before.
   */
  UUID next();
}
