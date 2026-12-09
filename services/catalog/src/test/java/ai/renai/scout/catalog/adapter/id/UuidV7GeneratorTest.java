// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.id;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.TestSeed;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class UuidV7GeneratorTest {

  private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");
  private static final String NOW_IN_HEX = "01a25586-6200";

  private final FakeClock clock = new FakeClock(NOW);
  private final UuidV7Generator ids = new UuidV7Generator(clock, TestSeed.random());

  @Test
  void startsWithTheMillisecondsOfTheClock() {
    assertThat(ids.next().toString()).startsWith(NOW_IN_HEX);
  }

  @Test
  void startsWithTheNewMillisecondsAfterTheClockMoves() {
    ids.next();
    clock.advance(Duration.ofMillis(1));

    assertThat(ids.next().toString()).startsWith("01a25586-6201");
  }

  @Test
  void movesToTheNextMillisecondWhenTheCounterOfTheCurrentOneRunsOut() {
    List<UUID> drawn = Stream.generate(ids::next).limit(4_097).toList();

    assertThat(drawn.getLast().toString()).startsWith("01a25586-6201-7");
  }
}
