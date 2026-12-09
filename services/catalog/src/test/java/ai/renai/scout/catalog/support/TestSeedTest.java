// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.LongSupplier;
import org.junit.jupiter.api.Test;

class TestSeedTest {

  private static final String REN_FOOTBALL_TEST_SEED = "REN_FOOTBALL_TEST_SEED";

  @Test
  void readsTheSeedFromRenFootballTestSeedWithoutPrintingIt() {
    assertThat(resolve(Map.of(REN_FOOTBALL_TEST_SEED, "1234567"), TestSeedTest::noDraw))
        .isEqualTo(new Resolution(1_234_567L, ""));
  }

  @Test
  void drawsAndPrintsTheSeedWhenRenFootballTestSeedIsMissing() {
    assertThat(resolve(Map.of(), () -> 42L))
        .isEqualTo(
            new Resolution(
                42L,
                "REN_FOOTBALL_TEST_SEED=42 (drawn: export it to reproduce this run)"
                    + System.lineSeparator()));
  }

  @Test
  void drawsAndPrintsTheSeedWhenRenFootballTestSeedIsBlank() {
    assertThat(resolve(Map.of(REN_FOOTBALL_TEST_SEED, " "), () -> 7L))
        .isEqualTo(
            new Resolution(
                7L,
                "REN_FOOTBALL_TEST_SEED=7 (drawn: export it to reproduce this run)"
                    + System.lineSeparator()));
  }

  @Test
  void rejectsSeedThatIsNotAnInteger() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> resolve(Map.of(REN_FOOTBALL_TEST_SEED, "abc"), TestSeedTest::noDraw))
        .withMessage("REN_FOOTBALL_TEST_SEED must be an integer, got 'abc'");
  }

  @Test
  void generatorsOfTheRunDrawTheSameSequence() {
    assertThat(TestSeed.random().longs(5).toArray())
        .containsExactly(TestSeed.random().longs(5).toArray());
  }

  private static Resolution resolve(Map<String, String> environment, LongSupplier draw) {
    ByteArrayOutputStream printed = new ByteArrayOutputStream();
    long seed =
        TestSeed.resolve(environment, draw, new PrintStream(printed, true, StandardCharsets.UTF_8));
    return new Resolution(seed, printed.toString(StandardCharsets.UTF_8));
  }

  private static long noDraw() {
    throw new AssertionError("drew a seed although REN_FOOTBALL_TEST_SEED was set");
  }

  private record Resolution(long seed, String printed) {}
}
