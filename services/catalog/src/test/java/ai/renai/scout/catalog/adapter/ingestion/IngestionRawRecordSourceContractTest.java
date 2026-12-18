// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.ingestion;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.RawMatch;
import ai.renai.scout.catalog.domain.RawRecordSource;
import ai.renai.scout.catalog.domain.SourceEdition;
import ai.renai.scout.catalog.support.IngestionWireMock;
import ai.renai.scout.catalog.support.RawRecordSourceContract;
import ai.renai.scout.catalog.support.StatsBombLineupsFile;
import ai.renai.scout.catalog.support.StatsBombMatchesFile;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Tag("integration")
@Testcontainers
@Execution(ExecutionMode.SAME_THREAD)
class IngestionRawRecordSourceContractTest extends RawRecordSourceContract {

  private static final IngestionWireMock INGESTION = new IngestionWireMock();

  @Container static final GenericContainer<?> CONTAINER = INGESTION.container();

  @BeforeEach
  void forgetEveryAnswer() {
    INGESTION.reset();
  }

  @Override
  protected RawRecordSource keeping(
      SourceEdition edition,
      ExternalReference firstReference,
      RawMatch first,
      ExternalReference secondReference,
      RawMatch second) {
    INGESTION.keepMatches(
        List.of(Long.parseLong(edition.competition().id()), 2L),
        List.of(Long.parseLong(edition.season().id()), 27L),
        3,
        List.of(
            new StatsBombMatchesFile(43, 106)
                .with(firstReference, first)
                .with(secondReference, second)
                .content(),
            "[]"));
    INGESTION.keepLineups(lineupsOf(firstReference), new StatsBombLineupsFile(first).content());
    INGESTION.keepLineups(lineupsOf(secondReference), new StatsBombLineupsFile(second).content());
    return source(INGESTION.baseUrl());
  }

  @Override
  protected RawRecordSource keepingNothing() {
    INGESTION.keepMatches(List.of(), List.of(), 1, List.of());
    return source(INGESTION.baseUrl());
  }

  @Override
  protected RawRecordSource unreadable() {
    return source(URI.create("http://127.0.0.1:9"));
  }

  static IngestionRawRecordSource source(URI baseUrl) {
    return new IngestionRawRecordSource(
        new IngestionProperties.Api(baseUrl, Duration.ofSeconds(2), Duration.ofSeconds(5)));
  }
}
