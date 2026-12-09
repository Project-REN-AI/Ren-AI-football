// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Behaviour every {@link IdGenerator} keeps. A concrete subclass runs it against one implementation
 * by returning a new generator from {@link #newIdGenerator()}.
 */
public abstract class IdGeneratorContract {

  private static final int DRAWS = 5_000;

  /** Returns a generator that no test has drawn from yet. */
  protected abstract IdGenerator newIdGenerator();

  @Test
  void drawsVersion7IdsOfTheIetfVariant() {
    assertThat(draw(newIdGenerator()))
        .allSatisfy(id -> {
          assertThat(id.version()).isEqualTo(7);
          assertThat(id.variant()).isEqualTo(2);
        });
  }

  @Test
  void drawsIdsWhoseTextSortsAfterTheIdBefore() {
    List<String> texts = draw(newIdGenerator()).stream().map(UUID::toString).toList();

    assertThat(texts).isSorted().doesNotHaveDuplicates();
  }

  private static List<UUID> draw(IdGenerator ids) {
    return Stream.generate(ids::next).limit(DRAWS).toList();
  }
}
