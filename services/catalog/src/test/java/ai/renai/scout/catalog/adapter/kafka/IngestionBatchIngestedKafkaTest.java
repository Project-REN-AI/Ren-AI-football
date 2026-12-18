// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ai.renai.scout.catalog.domain.CatalogSync;
import ai.renai.scout.catalog.domain.CompetitionCatalog;
import ai.renai.scout.catalog.domain.CompetitionOutcome;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.MatchLink;
import ai.renai.scout.catalog.domain.MatchLinkState;
import ai.renai.scout.catalog.domain.PageRequest;
import ai.renai.scout.catalog.domain.ProvidedCompetition;
import ai.renai.scout.catalog.domain.ProvidedSeason;
import ai.renai.scout.catalog.domain.ProvidedTeam;
import ai.renai.scout.catalog.domain.RawMatch;
import ai.renai.scout.catalog.domain.SourceEdition;
import ai.renai.scout.catalog.domain.SyncTrigger;
import ai.renai.scout.catalog.support.ComposeFile;
import ai.renai.scout.catalog.support.FakeCatalogCache;
import ai.renai.scout.catalog.support.FakeCatalogLock;
import ai.renai.scout.catalog.support.FakeCatalogStore;
import ai.renai.scout.catalog.support.FakeCatalogSyncStore;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeIdGenerator;
import ai.renai.scout.catalog.support.FakeMatchLinkStore;
import ai.renai.scout.catalog.support.FakeRawRecordSource;
import ai.renai.scout.catalog.support.IngestionContract;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Tag("integration")
@Testcontainers
@SpringBootTest(
    properties = {
      "ingestion.api.base-url=http://127.0.0.1:9",
      "match-link.editions[0].statsbomb-competition=43",
      "match-link.editions[0].statsbomb-season=106",
      "match-link.editions[0].competition=WC",
      "match-link.editions[0].year=2022"
    })
@Import({
  FakeCatalogCache.class,
  FakeCatalogLock.class,
  FakeCatalogStore.class,
  FakeCatalogSyncStore.class,
  FakeClock.class,
  FakeIdGenerator.class,
  FakeMatchLinkStore.class,
  FakeRawRecordSource.class
})
@ExtendWith(OutputCaptureExtension.class)
@Isolated
@Execution(ExecutionMode.SAME_THREAD)
class IngestionBatchIngestedKafkaTest {

  private static final String STATSBOMB = "statsbomb";
  private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
  private static final String SKIPPED_TRACE_ID = "1".repeat(32);
  private static final String TRACEPARENT = "00-" + TRACE_ID + "-00f067aa0ba902b7-01";
  private static final SourceEdition EDITION =
      new SourceEdition(
          new ExternalReference(STATSBOMB, "43"), new ExternalReference(STATSBOMB, "106"));
  private static final ExternalReference THIRD_PLACE = new ExternalReference(STATSBOMB, "3869684");
  private static final String EVENT =
      """
      {"batch": "0c1d2e3f-4a5b-4c6d-8e7f-9a0b1c2d3e4f", "match": 3869684, "competition": 43,
       "season": 106, "commit": "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb",
       "rawRecords": {
         "events": {"id": "2f8c1a4e-6b3d-5e7f-9a1b-3c5d7e9f1a2b", "version": 1},
         "lineups": {"id": "3f8c1a4e-6b3d-5e7f-9a1b-3c5d7e9f1a2b", "version": 1}}}
      """;
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @Container
  static final KafkaContainer KAFKA =
      new KafkaContainer(
          DockerImageName.parse(ComposeFile.root().image("kafka"))
              .asCompatibleSubstituteFor("apache/kafka"));

  @Autowired private CompetitionCatalog catalog;
  @Autowired private FakeCatalogSyncStore syncs;
  @Autowired private FakeRawRecordSource source;
  @Autowired private FakeMatchLinkStore links;
  @Autowired private MeterRegistry meters;

  @DynamicPropertySource
  static void connectToKafka(DynamicPropertyRegistry properties) {
    properties.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
  }

  @Test
  void linksTheMatchOfEachEventInTheTraceOfTheIngestionAndSkipsMessageOutsideTheContract(
      CapturedOutput output) throws ExecutionException, InterruptedException, TimeoutException {
    final UUID worldCup = syncWorldCup();
    source.keep(
        EDITION,
        THIRD_PLACE,
        new RawMatch(
            LocalDate.parse("2022-12-17"),
            Instant.parse("2022-12-17T15:00:00Z"),
            new ProvidedTeam(new ExternalReference(STATSBOMB, "785"), "Croatia"),
            new ProvidedTeam(new ExternalReference(STATSBOMB, "788"), "Morocco"),
            LocalDate.parse("2022-11-20"),
            LocalDate.parse("2022-12-18"),
            List.of(),
            List.of()));
    List<String> violations = IngestionContract.eventViolations(EVENT);

    publish("3869683", "not json", "00-" + SKIPPED_TRACE_ID + "-00f067aa0ba902b7-01");
    publish("3869684", EVENT, TRACEPARENT);

    MatchLink link =
        await()
            .atMost(Duration.ofSeconds(60))
            .until(() -> links.current(THIRD_PLACE), Optional::isPresent)
            .orElseThrow();
    PageRequest page = new PageRequest(0, 10);
    UUID season = catalog.seasons(worldCup, page).items().getFirst().id();
    assertThat(
            List.of(
                violations,
                link.state(),
                catalog.matches(season, page).total(),
                links.all().size(),
                meters
                    .get(IngestionBatchIngestedListener.LINKS)
                    .tag("state", "created")
                    .counter()
                    .count(),
                logLine(output, "match linked").get("trace_id"),
                logLine(output, "message skipped").get("trace_id")))
        .containsExactly(List.of(), MatchLinkState.CREATED, 1L, 1, 1.0, TRACE_ID, SKIPPED_TRACE_ID);
  }

  private UUID syncWorldCup() {
    UUID worldCup =
        catalog
            .record(
                new ProvidedCompetition(
                    new ExternalReference("football-data", "2000"),
                    "FIFA World Cup",
                    "World",
                    List.of(
                        new ProvidedSeason(
                            new ExternalReference("football-data", "1382"),
                            LocalDate.parse("2022-11-20"),
                            LocalDate.parse("2022-12-18"))),
                    List.of()))
            .id();
    Instant now = Instant.parse("2026-12-18T10:00:00Z");
    syncs.save(
        new CatalogSync(
            UUID.fromString("01900000-0000-7000-8000-0000000000e1"),
            SyncTrigger.MANUAL,
            now,
            now,
            List.of("WC"),
            List.of(CompetitionOutcome.synced("WC", worldCup))));
    return worldCup;
  }

  private static void publish(String key, String value, String traceparent)
      throws ExecutionException, InterruptedException, TimeoutException {
    try (KafkaProducer<String, String> producer =
        new KafkaProducer<>(
            Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG,
                KAFKA.getBootstrapServers(),
                ProducerConfig.ACKS_CONFIG,
                "all"),
            new StringSerializer(),
            new StringSerializer())) {
      ProducerRecord<String, String> message =
          new ProducerRecord<>(IngestionBatchIngestedMessage.TOPIC, key, value);
      message.headers().add("traceparent", traceparent.getBytes(StandardCharsets.UTF_8));
      producer.send(message).get(30, TimeUnit.SECONDS);
    }
  }

  private static Map<String, Object> logLine(CapturedOutput output, String message) {
    return await()
        .atMost(Duration.ofSeconds(10))
        .until(
            () ->
                output
                    .getOut()
                    .lines()
                    .filter(line -> line.startsWith("{"))
                    .map(IngestionBatchIngestedKafkaTest::parse)
                    .filter(line -> message.equals(line.get("message")))
                    .findFirst(),
            Optional::isPresent)
        .orElseThrow();
  }

  private static Map<String, Object> parse(String line) {
    return JSON.readValue(line, new TypeReference<Map<String, Object>>() {});
  }
}
