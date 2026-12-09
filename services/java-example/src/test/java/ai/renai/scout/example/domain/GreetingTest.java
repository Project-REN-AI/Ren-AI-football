// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.example.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import ai.renai.scout.example.support.TestSeed;
import java.util.Random;
import org.junit.jupiter.api.Test;

class GreetingTest {

  private static final String LETTERS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
  private static final String WHITESPACE = " \t\n\u2003";

  @Test
  void greetsByName() {
    assertThat(Greeting.to("Ren Football").text()).isEqualTo("Hello, Ren Football!");
  }

  @Test
  void stripsTheName() {
    assertThat(Greeting.to("  Ren Football ").text()).isEqualTo("Hello, Ren Football!");
  }

  @Test
  void rejectsBlankName() {
    assertThatExceptionOfType(BlankNameError.class)
        .isThrownBy(() -> Greeting.to("   "))
        .returns(new ProblemCode("example.blank-name"), DomainError::code);
  }

  @Test
  void stripsAnyWhitespaceAroundAnyName() {
    Random random = TestSeed.random();
    for (int draw = 0; draw < 100; draw++) {
      String name = drawFrom(LETTERS, 1 + random.nextInt(12), random);
      String padded =
          drawFrom(WHITESPACE, random.nextInt(4), random)
              + name
              + drawFrom(WHITESPACE, random.nextInt(4), random);

      assertThat(Greeting.to(padded))
          .as("greeting to %s, drawn with %s=%d", padded, TestSeed.VARIABLE, TestSeed.current())
          .isEqualTo(Greeting.to(name));
    }
  }

  private static String drawFrom(String alphabet, int length, Random random) {
    StringBuilder drawn = new StringBuilder(length);
    for (int i = 0; i < length; i++) {
      drawn.append(alphabet.charAt(random.nextInt(alphabet.length())));
    }
    return drawn.toString();
  }
}
