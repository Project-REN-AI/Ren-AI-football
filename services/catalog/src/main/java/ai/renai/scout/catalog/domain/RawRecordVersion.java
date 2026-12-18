// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.math.BigInteger;
import java.util.UUID;

/**
 * A version of the Raw Record with the {@code id}, numbered from {@code 1} with no greatest {@code
 * version}.
 */
public record RawRecordVersion(UUID id, BigInteger version) {

  /**
   * Accepts only a {@code version} of at least {@code 1}.
   *
   * @throws IllegalArgumentException if {@code version} is less than {@code 1}
   */
  public RawRecordVersion {
    if (version.signum() <= 0) {
      throw new IllegalArgumentException("raw record " + id + " has a version below 1: " + version);
    }
  }
}
