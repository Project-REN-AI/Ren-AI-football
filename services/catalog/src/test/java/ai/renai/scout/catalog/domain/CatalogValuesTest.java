// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class CatalogValuesTest {

  private static final UUID ID = UUID.fromString("01900000-0000-7000-8000-000000000001");

  @ParameterizedTest
  @CsvSource({"' ', England, blank name", "Premier League, '', blank area"})
  void competitionRejectsBlankNameOrArea(String name, String area, String message) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new Competition(ID, name, area))
        .withMessage("competition " + ID + " has a " + message);
  }

  @ParameterizedTest
  @CsvSource({"' ', 2021", "football-data, ''"})
  void externalReferenceRejectsBlankDataProviderOrId(String dataProvider, String id) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new ExternalReference(dataProvider, id))
        .withMessageContaining("needs a data provider and an id");
  }

  @ParameterizedTest
  @CsvSource({
    "-1, 50, 'offset must not be negative, got -1'",
    "0, 0, 'limit must be positive, got 0'"
  })
  void pageRequestRejectsNegativeOffsetOrLimitBelowOne(int offset, int limit, String message) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new PageRequest(offset, limit))
        .withMessage(message);
  }

  @Test
  void pageKeepsItsItemsWhenTheListItCameFromChanges() {
    List<String> items = new ArrayList<>(List.of("Premier League"));
    Page<String> page = new Page<>(items, new PageRequest(0, 50), 1);

    items.add("Bundesliga");

    assertThat(page.items()).containsExactly("Premier League");
  }

  @ParameterizedTest
  @ValueSource(strings = {"04:00", "00:00:30", "23:00"})
  void dailyScheduleRejectsTimeOnTheTurnOfTheHour(String at) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new DailySchedule(LocalTime.parse(at)))
        .withMessageContaining("turn of the hour");
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "Missing-Credentials", "missing_credentials", "-timeout"})
  void dataProviderFailureRejectsCodeThatIsNotKebabCase(String failure) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new DataProviderFailure(failure, "the data provider failed"))
        .withMessageContaining("kebab-case");
  }

  @ParameterizedTest
  @CsvSource({"PL, BL1", "PL;BL1, BL1", "PL, PL;BL1"})
  void catalogSyncRejectsOutcomesOutOfStepWithItsCompetitions(
      String competitions, String outcomes) {
    List<CompetitionOutcome> done =
        List.of(outcomes.split(";")).stream()
            .map(code -> new CompetitionOutcome(code, CompetitionOutcome.Status.SYNCED, null))
            .toList();

    assertThatIllegalArgumentException()
        .isThrownBy(() ->
            new CatalogSync(
                ID,
                SyncTrigger.MANUAL,
                Instant.EPOCH,
                null,
                List.of(competitions.split(";")),
                done))
        .withMessageContaining("out of step");
  }

  @ParameterizedTest
  @CsvSource(
      value = {"SYNCED, missing-credentials", "FAILED, null"},
      nullValues = "null")
  void competitionOutcomeHasFailureOnlyWhenItFailed(
      CompetitionOutcome.Status status, @Nullable String failure) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new CompetitionOutcome("PL", status, failure))
        .withMessageContaining("failure");
  }
}
