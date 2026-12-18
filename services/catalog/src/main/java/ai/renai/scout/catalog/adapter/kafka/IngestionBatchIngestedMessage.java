// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.kafka;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.IngestionBatchIngested;
import ai.renai.scout.catalog.domain.RawRecordVersion;
import ai.renai.scout.catalog.domain.SourceEdition;
import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

final class IngestionBatchIngestedMessage {
  static final String TOPIC = "ingestion.batch.ingested";

  private static final String DATA_PROVIDER = "statsbomb";
  private static final String SCHEMA = "/contracts/ingestion/ingestion-batch-ingested.schema.json";
  private static final int MAX_INTEGER_DIGITS =
      StreamReadConstraints.defaults().getMaxNumberLength();
  private static final JsonMapper MAPPER =
      JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
  private static final Schema EVENT_SCHEMA = readEventSchema();

  private IngestionBatchIngestedMessage() {}

  static IngestionBatchIngested translate(String value) {
    JsonNode message;
    try {
      message = withWholeNumbersAsIntegers(MAPPER.readTree(value));
    } catch (JacksonException e) {
      throw new IllegalArgumentException("the message is not JSON", e);
    }
    List<Error> violations;
    try {
      violations = EVENT_SCHEMA.validate(message);
    } catch (JacksonException | ArithmeticException e) {
      throw new IllegalArgumentException(
          "the message breaks the contract of the event: " + e.getMessage(), e);
    }
    if (!violations.isEmpty()) {
      throw new IllegalArgumentException(
          "the message breaks the contract of the event: " + violations.getFirst());
    }
    return new IngestionBatchIngested(
        UUID.fromString(message.path("batch").stringValue()),
        reference(message, "match"),
        new SourceEdition(reference(message, "competition"), reference(message, "season")),
        rawRecordVersion(message.path("rawRecords").path("lineups")));
  }

  private static RawRecordVersion rawRecordVersion(JsonNode version) {
    return new RawRecordVersion(
        UUID.fromString(version.path("id").stringValue()),
        version.path("version").bigIntegerValue());
  }

  private static ExternalReference reference(JsonNode message, String field) {
    return new ExternalReference(
        DATA_PROVIDER, message.path(field).decimalValue().toBigIntegerExact().toString());
  }

  private static JsonNode withWholeNumbersAsIntegers(JsonNode node) {
    if (node.isObject()) {
      ObjectNode object = (ObjectNode) node;
      object
          .propertyNames()
          .forEach(name -> object.set(name, withWholeNumbersAsIntegers(object.get(name))));
      return object;
    }
    if (node.isArray()) {
      ArrayNode array = (ArrayNode) node;
      for (int i = 0; i < array.size(); i++) {
        array.set(i, withWholeNumbersAsIntegers(array.get(i)));
      }
      return array;
    }
    if (node.isBigDecimal()) {
      BigDecimal number = node.decimalValue();
      long integerDigits = (long) number.precision() - number.scale();
      if (number.signum() == 0) {
        return MAPPER.getNodeFactory().numberNode(BigInteger.ZERO);
      }
      if (integerDigits > 0 && integerDigits <= MAX_INTEGER_DIGITS) {
        BigDecimal whole = number.setScale(0, RoundingMode.DOWN);
        if (whole.compareTo(number) == 0) {
          return MAPPER.getNodeFactory().numberNode(whole.toBigIntegerExact());
        }
      }
    }
    return node;
  }

  private static Schema readEventSchema() {
    try (InputStream schema =
        Objects.requireNonNull(
            IngestionBatchIngestedMessage.class.getResourceAsStream(SCHEMA),
            "the classpath has no " + SCHEMA)) {
      return SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
          .getSchema(new String(schema.readAllBytes(), StandardCharsets.UTF_8), InputFormat.JSON);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
