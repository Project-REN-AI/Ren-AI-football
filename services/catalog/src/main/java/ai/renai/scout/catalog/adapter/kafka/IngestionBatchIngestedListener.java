// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.kafka;

import ai.renai.scout.catalog.domain.IngestionBatchIngested;
import ai.renai.scout.catalog.domain.MatchLink;
import ai.renai.scout.catalog.domain.MatchLinkState;
import ai.renai.scout.catalog.domain.MatchLinking;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;

/**
 * Consumes each message of the topic {@value IngestionBatchIngestedMessage#TOPIC} and links its
 * match with {@link MatchLinking}, counting each Match Link by its state in {@value #LINKS} and
 * logging it. A message outside the contract of the event is logged and skipped. The trace of the
 * ingestion continues from the W3C trace context in the headers of the message.
 */
public final class IngestionBatchIngestedListener {

  /** The counter of the Match Links, with the tag {@code state}. */
  public static final String LINKS = "catalog.match.links";

  private static final Logger LOGGER =
      LoggerFactory.getLogger(IngestionBatchIngestedListener.class);

  private final MatchLinking linking;
  private final Map<MatchLinkState, Counter> links = new EnumMap<>(MatchLinkState.class);

  /** Creates the listener that links with {@code linking} and counts in {@code meters}. */
  public IngestionBatchIngestedListener(MatchLinking linking, MeterRegistry meters) {
    this.linking = linking;
    for (MatchLinkState state : MatchLinkState.values()) {
      links.put(
          state,
          Counter.builder(LINKS)
              .description("Match Links of the Ingestion Batches the catalog consumed")
              .tag("state", state.name().toLowerCase(Locale.ROOT))
              .register(meters));
    }
  }

  /** Links the match of the Ingestion Batch that {@code message} tells. */
  @KafkaListener(topics = IngestionBatchIngestedMessage.TOPIC)
  public void consume(ConsumerRecord<String, String> message) {
    IngestionBatchIngested batch;
    try {
      batch = IngestionBatchIngestedMessage.translate(message.value());
    } catch (IllegalArgumentException e) {
      LOGGER
          .atWarn()
          .addKeyValue("messaging.destination.partition.id", message.partition())
          .addKeyValue("messaging.kafka.offset", message.offset())
          .addKeyValue("error.message", e.getMessage())
          .log("message skipped");
      return;
    }
    MatchLink link = linking.link(batch);
    Objects.requireNonNull(links.get(link.state())).increment();
    LOGGER
        .atInfo()
        .addKeyValue("match_link.match", batch.match().id())
        .addKeyValue("match_link.batch", batch.batch())
        .addKeyValue("match_link.state", link.state())
        .log("match linked");
  }
}
