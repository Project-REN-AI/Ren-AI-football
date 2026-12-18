// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.ProvidedTeam;
import ai.renai.scout.catalog.domain.RawMatch;
import ai.renai.scout.catalog.domain.RawRecordFailure;
import ai.renai.scout.catalog.domain.RawRecordSource;
import ai.renai.scout.catalog.domain.SourceEdition;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class FakeRawRecordSourceTest extends RawRecordSourceContract {

  @Override
  protected RawRecordSource keeping(
      SourceEdition edition,
      ExternalReference firstReference,
      RawMatch first,
      ExternalReference secondReference,
      RawMatch second) {
    FakeRawRecordSource source = new FakeRawRecordSource();
    source.keep(edition, firstReference, first);
    source.keep(edition, secondReference, second);
    return source;
  }

  @Override
  protected RawRecordSource keepingNothing() {
    return new FakeRawRecordSource();
  }

  @Override
  protected RawRecordSource unreadable() {
    FakeRawRecordSource source = new FakeRawRecordSource();
    source.breakDown(new RawRecordFailure("unreachable", "the ingestion did not answer"));
    return source;
  }

  @Test
  void failsTheNextReadsItIsToldToAndThenServesTheMatchAgain() {
    ExternalReference finalMatch = new ExternalReference(STATSBOMB, "3869685");
    RawMatch match =
        new RawMatch(
            LocalDate.parse("2022-12-18"),
            Instant.parse("2022-12-18T15:00:00Z"),
            new ProvidedTeam(new ExternalReference(STATSBOMB, "779"), "Argentina"),
            new ProvidedTeam(new ExternalReference(STATSBOMB, "771"), "France"),
            LocalDate.parse("2022-11-20"),
            LocalDate.parse("2022-12-18"),
            List.of(),
            List.of());
    FakeRawRecordSource source = new FakeRawRecordSource();
    source.keep(WORLD_CUP_2022, finalMatch, match);
    RawRecordFailure failure = new RawRecordFailure("unreachable", "the ingestion did not answer");
    source.failNext(2, failure);

    List<Object> reads =
        List.of(
            catchThrowable(() -> source.match(batch(WORLD_CUP_2022, finalMatch))),
            catchThrowable(() -> source.match(batch(WORLD_CUP_2022, finalMatch))),
            source.match(batch(WORLD_CUP_2022, finalMatch)));

    assertThat(reads).containsExactly(failure, failure, match);
  }
}
