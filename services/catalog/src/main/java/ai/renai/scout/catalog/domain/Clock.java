// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.Instant;

/** The only source of the current time for the domain. */
@FunctionalInterface
public interface Clock {

  /** Returns the current instant; later calls never return an earlier one. */
  Instant now();
}
