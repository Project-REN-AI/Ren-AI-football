// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example.support;

import java.io.PrintStream;
import java.security.SecureRandom;
import java.util.Map;
import java.util.Random;
import java.util.function.LongSupplier;

/**
 * The seed of every random draw in a test run, read from {@code REN_FOOTBALL_TEST_SEED} so that a
 * run reproduces by exporting the same value.
 */
public final class TestSeed {

  /** The environment variable the seed of the run is read from. */
  public static final String VARIABLE = "REN_FOOTBALL_TEST_SEED";

  private static final long MAX_DRAWN_SEED = Integer.MAX_VALUE;

  private static final long RUN_SEED =
      resolve(
          System.getenv(), () -> new SecureRandom().nextLong(1, MAX_DRAWN_SEED + 1), System.out);

  private TestSeed() {}

  /** Returns the seed of this test run, the same for every test in the JVM. */
  public static long current() {
    return RUN_SEED;
  }

  /** Returns a new generator seeded with the seed of the run: each one draws the same sequence. */
  public static Random random() {
    return new Random(RUN_SEED);
  }

  /**
   * Returns the integer in {@code REN_FOOTBALL_TEST_SEED} of {@code environment}; when it is
   * missing or blank, returns a seed from {@code draw} and prints {@code
   * REN_FOOTBALL_TEST_SEED=<seed>} to {@code out}, so the run can be reproduced.
   *
   * @throws IllegalArgumentException if {@code REN_FOOTBALL_TEST_SEED} is not an integer
   */
  public static long resolve(Map<String, String> environment, LongSupplier draw, PrintStream out) {
    String value = environment.getOrDefault(VARIABLE, "").strip();
    if (value.isEmpty()) {
      long seed = draw.getAsLong();
      out.println(VARIABLE + "=" + seed + " (drawn: export it to reproduce this run)");
      return seed;
    }
    try {
      return Long.parseLong(value);
    } catch (NumberFormatException notAnInteger) {
      throw new IllegalArgumentException(
          VARIABLE + " must be an integer, got '" + value + "'", notAnInteger);
    }
  }
}
