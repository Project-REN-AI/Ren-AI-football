// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.chrono.IsoChronology;
import java.time.chrono.JapaneseDate;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.random.RandomGenerator;

final class DeterminismRuleFixtures {

  static final class InstantNow {
    Instant read() {
      return Instant.now();
    }
  }

  static final class LocalDateNow {
    LocalDate read() {
      return LocalDate.now(ZoneOffset.UTC);
    }
  }

  static final class JapaneseDateNow {
    JapaneseDate read() {
      return JapaneseDate.now(ZoneOffset.UTC);
    }
  }

  static final class PlatformClock {
    Instant read() {
      return java.time.Clock.systemUTC().instant();
    }
  }

  static final class CurrentTimeMillis {
    long read() {
      return System.currentTimeMillis();
    }
  }

  static final class NanoTime {
    long read() {
      return System.nanoTime();
    }
  }

  static final class NewRandom {
    int draw() {
      return new Random().nextInt();
    }
  }

  static final class NewSecureRandom {
    int draw() {
      return new SecureRandom().nextInt();
    }
  }

  static final class ThreadLocalRandomCurrent {
    int draw() {
      return ThreadLocalRandom.current().nextInt();
    }
  }

  static final class DefaultRandomGenerator {
    int draw() {
      return RandomGenerator.getDefault().nextInt();
    }
  }

  static final class MathRandom {
    double draw() {
      return Math.random();
    }
  }

  static final class RandomUuid {
    UUID draw() {
      return UUID.randomUUID();
    }
  }

  static final class ShuffleWithoutGenerator {
    void shuffle(List<String> names) {
      Collections.shuffle(names);
    }
  }

  static final class ClockPort {
    Instant read(Clock clock) {
      return clock.now().plus(Duration.ofMinutes(1));
    }
  }

  static final class TimeValues {
    Instant read() {
      return Instant.parse("2026-12-08T12:00:00Z").plus(Duration.ofDays(1));
    }
  }

  static final class UuidValues {
    UUID read() {
      return UUID.fromString("00000000-0000-0000-0000-000000000001");
    }
  }

  static final class InstantNowReference {
    Supplier<Instant> clock() {
      return Instant::now;
    }
  }

  static final class LocalDateNowReference {
    Supplier<LocalDate> clock() {
      return LocalDate::now;
    }
  }

  static final class CurrentTimeMillisReference {
    LongSupplier clock() {
      return System::currentTimeMillis;
    }
  }

  static final class NanoTimeReference {
    LongSupplier clock() {
      return System::nanoTime;
    }
  }

  static final class NewDate {
    Supplier<?> clock() {
      return Date::new;
    }
  }

  static final class CalendarInstance {
    Instant read() {
      return Calendar.getInstance().toInstant();
    }
  }

  static final class NewGregorianCalendar {
    Supplier<?> clock() {
      return GregorianCalendar::new;
    }
  }

  static final class ChronologyDateNow {
    LocalDate read() {
      return IsoChronology.INSTANCE.dateNow(ZoneOffset.UTC);
    }
  }

  static final class RandomUuidReference {
    Supplier<UUID> draw() {
      return UUID::randomUUID;
    }
  }

  static final class MathRandomReference {
    DoubleSupplier draw() {
      return Math::random;
    }
  }

  static final class SplittableGeneratorOf {
    int draw() {
      return RandomGenerator.SplittableGenerator.of("L64X128MixRandom").nextInt();
    }
  }

  static final class JumpableGeneratorOf {
    int draw() {
      return RandomGenerator.JumpableGenerator.of("Xoshiro256PlusPlus").nextInt();
    }
  }

  static final class LeapableGeneratorOf {
    int draw() {
      return RandomGenerator.LeapableGenerator.of("Xoshiro256PlusPlus").nextInt();
    }
  }

  static final class StreamableGeneratorOf {
    int draw() {
      return RandomGenerator.StreamableGenerator.of("L64X128MixRandom").nextInt();
    }
  }
}
