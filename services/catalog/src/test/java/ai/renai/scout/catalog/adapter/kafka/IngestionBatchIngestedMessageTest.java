// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.adapter.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.IngestionBatchIngested;
import ai.renai.scout.catalog.domain.RawRecordVersion;
import ai.renai.scout.catalog.domain.SourceEdition;
import ai.renai.scout.catalog.support.IngestionContract;
import java.math.BigInteger;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

class IngestionBatchIngestedMessageTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String SAMPLE_MATCH = "8658";

  private static final String WITH_THREE_SIXTY =
      """
      {"batch": "0c1d2e3f-4a5b-4c6d-8e7f-9a0b1c2d3e4f", "match": 3869685, "competition": 43,
       "season": 106, "commit": "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb",
       "rawRecords": {
         "events": {"id": "2f8c1a4e-6b3d-5e7f-9a1b-3c5d7e9f1a2b", "version": 2},
         "lineups": {"id": "3f8c1a4e-6b3d-5e7f-9a1b-3c5d7e9f1a2b", "version": 1},
         "three-sixty": {"id": "4f8c1a4e-6b3d-5e7f-9a1b-3c5d7e9f1a2b", "version": 1}}}
      """;
  private static final String WITHOUT_THREE_SIXTY =
      """
      {"batch": "5b0b2f1e-4c3a-4d8e-9f10-2a3b4c5d6e7f", "match": 8658, "competition": 43,
       "season": 3, "commit": "4b73468fc5b0f1950f9f66fada70ad3a4f9327cb",
       "rawRecords": {
         "events": {"id": "2f8c1a4e-6b3d-5e7f-9a1b-3c5d7e9f1a2b", "version": 1},
         "lineups": {"id": "3f8c1a4e-6b3d-5e7f-9a1b-3c5d7e9f1a2b", "version": 1}}}
      """;

  @Test
  void samplesKeepTheContractOfTheEvent() {
    assertThat(
            List.of(
                IngestionContract.eventViolations(WITH_THREE_SIXTY),
                IngestionContract.eventViolations(WITHOUT_THREE_SIXTY)))
        .containsOnly(List.of());
  }

  @Test
  void translatesTheBatchTheMatchAndItsEditionAsStatsBombReferences() {
    assertThat(IngestionBatchIngestedMessage.translate(WITH_THREE_SIXTY))
        .isEqualTo(
            new IngestionBatchIngested(
                UUID.fromString("0c1d2e3f-4a5b-4c6d-8e7f-9a0b1c2d3e4f"),
                statsBomb("3869685"),
                new SourceEdition(statsBomb("43"), statsBomb("106")),
                new RawRecordVersion(
                    UUID.fromString("3f8c1a4e-6b3d-5e7f-9a1b-3c5d7e9f1a2b"), BigInteger.ONE)));
  }

  @ParameterizedTest
  @CsvSource({
    "7, 7",
    "7.0, 7",
    "3e0, 3",
    "9223372036854775807, 9223372036854775807",
    "9223372036854775808, 9223372036854775808",
    "9223372036854775808.0, 9223372036854775808",
    "1e19, 10000000000000000000",
    "123456789012345678901234567890, 123456789012345678901234567890"
  })
  void translatesTheVersionOfTheLineupsExactly(String written, String expected) {
    String value =
        WITHOUT_THREE_SIXTY.replaceFirst("(\"lineups\": \\{[^}]*\"version\": )1", "$1" + written);
    assertThat(IngestionBatchIngestedMessage.translate(value).lineups())
        .isEqualTo(
            new RawRecordVersion(
                UUID.fromString("3f8c1a4e-6b3d-5e7f-9a1b-3c5d7e9f1a2b"), new BigInteger(expected)));
  }

  @Test
  void translatesTheBatchOfMatchWithoutThreeSixty() {
    assertThat(IngestionBatchIngestedMessage.translate(WITHOUT_THREE_SIXTY).match())
        .isEqualTo(statsBomb(SAMPLE_MATCH));
  }

  @ParameterizedTest
  @CsvSource({
    "match, 8658.0, 8658",
    "match, 8.658E3, 8658",
    "match, 3e0, 3",
    "match, 1e19, REJECTED",
    "match, -1e19, REJECTED",
    "match, 1e40, REJECTED",
    "match, 9223372036854775808.0, REJECTED",
    "match, 9223372036854775807, 9223372036854775807",
    "competition, 8658.0, 8658",
    "competition, 8.658E3, 8658",
    "competition, 3e0, 3",
    "competition, 1e19, REJECTED",
    "competition, -1e19, REJECTED",
    "competition, 1e40, REJECTED",
    "competition, 9223372036854775808.0, REJECTED",
    "competition, 9223372036854775807, 9223372036854775807",
    "season, 8658.0, 8658",
    "season, 8.658E3, 8658",
    "season, 3e0, 3",
    "season, 1e19, REJECTED",
    "season, -1e19, REJECTED",
    "season, 1e40, REJECTED",
    "season, 9223372036854775808.0, REJECTED",
    "season, 9223372036854775807, 9223372036854775807"
  })
  void translatesEachIdThatTheContractAcceptsExactlyAndRejectsTheRest(
      String field, String written, String expected) {
    String value =
        WITHOUT_THREE_SIXTY.replaceFirst(
            "\"" + field + "\": [0-9]+", "\"" + field + "\": " + written);
    assertThat(outcome(value, batch -> idOf(batch, field))).isEqualTo(expected);
  }

  @ParameterizedTest
  @CsvSource({
    "events, 8658.0, ACCEPTED",
    "events, 8.658E3, ACCEPTED",
    "events, 3e0, ACCEPTED",
    "events, 1e19, ACCEPTED",
    "events, -1e19, REJECTED",
    "events, 1e40, ACCEPTED",
    "events, 9223372036854775808.0, ACCEPTED",
    "events, 9223372036854775807, ACCEPTED",
    "lineups, 8658.0, ACCEPTED",
    "lineups, 8.658E3, ACCEPTED",
    "lineups, 3e0, ACCEPTED",
    "lineups, 1e19, ACCEPTED",
    "lineups, -1e19, REJECTED",
    "lineups, 1e40, ACCEPTED",
    "lineups, 9223372036854775808.0, ACCEPTED",
    "lineups, 9223372036854775807, ACCEPTED"
  })
  void acceptsEachVersionThatTheContractAcceptsAndRejectsTheRest(
      String kind, String written, String expected) {
    String value =
        WITHOUT_THREE_SIXTY.replaceFirst(
            "(\"" + kind + "\": \\{[^}]*\"version\": )1", "$1" + written);
    assertThat(outcome(value, batch -> "ACCEPTED")).isEqualTo(expected);
  }

  @ParameterizedTest
  @CsvSource({
    "8658.0, 3, 8658, 3",
    "8.658E3, 3e0, 8658, 3",
    "8658, 3.0, 8658, 3",
    "9007199254740993.0, 3, 9007199254740993, 3",
    "9223372036854775807.0, 3, 9223372036854775807, 3"
  })
  void translatesWholeValuedNumbersTheContractAcceptsIntoTheIdOfTheInteger(
      String match, String season, String matchId, String seasonId) {
    String value =
        WITHOUT_THREE_SIXTY
            .replace(SAMPLE_MATCH, match)
            .replace("\"season\": 3", "\"season\": " + season);
    IngestionBatchIngested batch = IngestionBatchIngestedMessage.translate(value);
    assertThat(
            List.of(
                IngestionContract.eventViolations(value), batch.match(), batch.edition().season()))
        .containsExactly(List.of(), statsBomb(matchId), statsBomb(seasonId));
  }

  @ParameterizedTest
  @ValueSource(strings = {"9223372036854775808", "9223372036854775808.0", "1e19"})
  void rejectsMatchBeyondTheGreatestIdOfTheContract(String match) {
    String value = WITHOUT_THREE_SIXTY.replace(SAMPLE_MATCH, match);
    assertThatThrownBy(() -> IngestionBatchIngestedMessage.translate(value))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @ParameterizedTest
  @ValueSource(strings = {"1e19", "9223372036854775808.0", "10000000000000000000", "1e40", "1e999"})
  void translatesVersionBeyondTheLongRangeThatTheContractAccepts(String version) {
    String value = WITHOUT_THREE_SIXTY.replaceFirst("\"version\": 1", "\"version\": " + version);
    assertThat(IngestionBatchIngestedMessage.translate(value).match())
        .isEqualTo(statsBomb(SAMPLE_MATCH));
  }

  @Test
  void translatesTheLongestVersionTheReaderAcceptsWrittenAsAnInteger() {
    String value =
        WITHOUT_THREE_SIXTY.replaceFirst("\"version\": 1", "\"version\": 1" + "0".repeat(999));
    assertThat(IngestionBatchIngestedMessage.translate(value).match())
        .isEqualTo(statsBomb(SAMPLE_MATCH));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "1e2147483647",
        "10e2147483647",
        "100e2147483647",
        "1.5e2147483647",
        "1e-2147483647",
        "1e-2147483648",
        "1e1001"
      })
  void rejectsMatchWithAnExponentBeyondWhatTheContractAccepts(String match) {
    String value = WITHOUT_THREE_SIXTY.replace(SAMPLE_MATCH, match);
    assertThatThrownBy(() -> IngestionBatchIngestedMessage.translate(value))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @ParameterizedTest
  @ValueSource(strings = {"1e19", "9223372036854775808.0"})
  void namesTheFieldOfMatchBeyondTheGreatestIdOfTheContract(String match) {
    String value = WITHOUT_THREE_SIXTY.replace(SAMPLE_MATCH, match);
    assertThatThrownBy(() -> IngestionBatchIngestedMessage.translate(value))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("/match");
  }

  @Test
  void rejectsMatchThatIsNotAnIntegerEvenWhenItRoundsToOne() {
    String value = WITHOUT_THREE_SIXTY.replace(SAMPLE_MATCH, SAMPLE_MATCH + ".0000000000001");
    assertThat(
            List.of(
                IngestionContract.eventViolations(value).isEmpty(),
                catchThrowable(() -> IngestionBatchIngestedMessage.translate(value))
                    instanceof IllegalArgumentException))
        .containsExactly(false, true);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/batch",
        "/batch=0C1D2E3F-4A5B-4C6D-8E7F-9A0B1C2D3E4F",
        "/match=\"8658\"",
        "/competition=-43",
        "/season",
        "/commit=4b73468",
        "/rawRecords",
        "/rawRecords/lineups",
        "/rawRecords/events/version=0",
        "/extra=1"
      })
  void rejectsMessageOutsideTheContract(String change) {
    String value = changed(WITHOUT_THREE_SIXTY, change);
    assertThat(
            List.of(
                IngestionContract.eventViolations(value).isEmpty(),
                catchThrowable(() -> IngestionBatchIngestedMessage.translate(value))
                    instanceof IllegalArgumentException))
        .containsExactly(false, true);
  }

  @Test
  void rejectsMessageThatIsNotJson() {
    assertThatThrownBy(() -> IngestionBatchIngestedMessage.translate("not json"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static String changed(String message, String change) {
    ObjectNode document = (ObjectNode) JSON.readTree(message);
    String[] pointerAndValue = change.split("=", 2);
    String pointer = pointerAndValue[0];
    ObjectNode parent = (ObjectNode) document.at(pointer.substring(0, pointer.lastIndexOf('/')));
    String field = pointer.substring(pointer.lastIndexOf('/') + 1);
    if (change.contains("=")) {
      parent.set(field, value(pointerAndValue[1]));
    } else {
      parent.remove(field);
    }
    return JSON.writeValueAsString(document);
  }

  private static JsonNode value(String text) {
    return text.matches("-?[\\d.E]+|\".*\"")
        ? JSON.readTree(text)
        : JSON.getNodeFactory().textNode(text);
  }

  private static String outcome(String value, Function<IngestionBatchIngested, String> accepted) {
    try {
      return accepted.apply(IngestionBatchIngestedMessage.translate(value));
    } catch (IllegalArgumentException e) {
      return "REJECTED";
    }
  }

  private static String idOf(IngestionBatchIngested batch, String field) {
    return switch (field) {
      case "match" -> batch.match().id();
      case "competition" -> batch.edition().competition().id();
      default -> batch.edition().season().id();
    };
  }

  private static ExternalReference statsBomb(String id) {
    return new ExternalReference("statsbomb", id);
  }
}
