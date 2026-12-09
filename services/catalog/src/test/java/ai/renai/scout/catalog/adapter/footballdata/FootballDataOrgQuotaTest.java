// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.footballdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import ai.renai.scout.catalog.domain.DataProviderFailure;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeTokenBucket;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CancellationException;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class FootballDataOrgQuotaTest {

  private static final URI NOTHING_LISTENS = URI.create("http://127.0.0.1:9/v4");
  private static final Duration TIMEOUT = Duration.ofSeconds(1);
  private static final Duration MINUTE = Duration.ofMinutes(1);
  private static final Duration MAX_WAIT = Duration.ofMinutes(2);
  private static final Instant START = Instant.parse("2026-12-09T12:00:00Z");
  private static final int QUOTA = 10;
  private static final String API_KEY = "test-key";
  private static final String QUOTA_WAIT_EXCEEDED = "quota-wait-exceeded";

  private final FakeClock clock = new FakeClock(START);
  private final FakeTokenBucket bucket = new FakeTokenBucket(clock, QUOTA, MINUTE);

  @Test
  void callsTheDataProviderOnceTheBucketGivesTheNextToken() {
    emptyTheBucket();

    assertThat(failure(API_KEY)).isEqualTo("unreachable");
  }

  @Test
  void waitsForTheNextTokenAsLongAsTheBucketReturns() {
    emptyTheBucket();

    failure(API_KEY);

    assertThat(clock.now()).isEqualTo(START.plus(MINUTE.dividedBy(QUOTA)));
  }

  @Test
  void failsWithQuotaWaitExceededWhenTheTokenComesAfterTheMaximumWait() {
    bucket.drainFor(MAX_WAIT.plusSeconds(1));

    assertThat(failure(API_KEY)).isEqualTo(QUOTA_WAIT_EXCEEDED);
  }

  @Test
  void neitherWaitsNorCallsWhenTheTokenComesAfterTheMaximumWait() {
    bucket.drainFor(MAX_WAIT.plusSeconds(1));

    failure(API_KEY);

    assertThat(clock.now()).isEqualTo(START);
  }

  @Test
  void failsWithQuotaWaitExceededWhenOthersTakeTheTokensBeyondTheMaximumWait() {
    assertThat(failureOf(contendedDataProvider())).isEqualTo(QUOTA_WAIT_EXCEEDED);
  }

  @Test
  void waitsNoLongerThanTheMaximumWaitWhenOthersTakeTheTokens() {
    failureOf(contendedDataProvider());

    assertThat(clock.now()).isEqualTo(START.plus(MAX_WAIT.minusSeconds(1)));
  }

  @Test
  void quotaWaitExceededDoesNotCountTowardTheCircuit() {
    FootballDataOrgDataProvider dataProvider = dataProvider(API_KEY, clock::advance);
    for (int call = 0; call < QuickResilience.CIRCUIT_WINDOW / 2; call++) {
      failureOf(dataProvider);
    }
    bucket.drainFor(MAX_WAIT.plusSeconds(1));
    for (int call = 0; call < QuickResilience.CIRCUIT_WINDOW / 2; call++) {
      failureOf(dataProvider);
    }

    assertThat(dataProvider.acceptsCalls()).isTrue();
  }

  @Test
  void cancelsTheCallWhenInterruptedWhileWaitingForTheToken() {
    FootballDataOrgDataProvider dataProvider = interruptedWhileWaiting();

    assertThatThrownBy(() -> dataProvider.competition("PL"))
        .isInstanceOf(CancellationException.class);
  }

  @Test
  void keepsTheThreadInterruptedWhenInterruptedWhileWaitingForTheToken() {
    FootballDataOrgDataProvider dataProvider = interruptedWhileWaiting();
    var _ = catchThrowable(() -> dataProvider.competition("PL"));

    assertThat(Thread.interrupted()).isTrue();
  }

  @Test
  void takesNoTokenWhenTheKeyIsMissing() {
    failure("");

    assertThat(IntStream.range(0, QUOTA).mapToObj(_ -> bucket.take())).containsOnly(Duration.ZERO);
  }

  @Test
  void eachCallToTheDataProviderTakesOneToken() {
    failure(API_KEY);

    assertThat(IntStream.range(0, QUOTA).mapToObj(_ -> bucket.take()))
        .filteredOn(Duration::isPositive)
        .hasSize(1);
  }

  @Test
  void rejectsQuotaWaitOfOneMinuteOrLess() {
    assertThat(
            catchThrowableOfType(
                IllegalArgumentException.class,
                () -> new FootballDataQuotaProperties(QUOTA, MINUTE)))
        .hasMessageContaining("PT1M");
  }

  @Test
  void rejectsQuotaThatIsNotPositive() {
    assertThat(
            catchThrowableOfType(
                IllegalArgumentException.class, () -> new FootballDataQuotaProperties(0, MAX_WAIT)))
        .hasMessageContaining("0");
  }

  private FootballDataOrgDataProvider contendedDataProvider() {
    bucket.drainFor(MAX_WAIT.minusSeconds(1));
    return dataProvider(
        API_KEY,
        wait -> {
          clock.advance(wait);
          bucket.drainFor(Duration.ofSeconds(2));
        });
  }

  private FootballDataOrgDataProvider interruptedWhileWaiting() {
    emptyTheBucket();
    return dataProvider(API_KEY, FootballDataOrgQuotaTest::interrupt);
  }

  private static void interrupt(Duration wait) throws InterruptedException {
    throw new InterruptedException("the test interrupted the wait of " + wait);
  }

  @AfterEach
  void clearTheInterrupt() {
    var _ = Thread.interrupted();
  }

  private void emptyTheBucket() {
    IntStream.range(0, QUOTA).forEach(_ -> bucket.take());
  }

  private String failure(String apiKey) {
    return failureOf(dataProvider(apiKey, clock::advance));
  }

  private FootballDataOrgDataProvider dataProvider(String apiKey, Pause pause) {
    return new FootballDataOrgDataProvider(
        new FootballDataProperties(NOTHING_LISTENS, apiKey, TIMEOUT, TIMEOUT),
        bucket,
        new FootballDataQuotaProperties(QUOTA, MAX_WAIT),
        QuickResilience.properties(),
        pause);
  }

  private static String failureOf(FootballDataOrgDataProvider dataProvider) {
    return catchThrowableOfType(DataProviderFailure.class, () -> dataProvider.competition("PL"))
        .failure();
  }
}
