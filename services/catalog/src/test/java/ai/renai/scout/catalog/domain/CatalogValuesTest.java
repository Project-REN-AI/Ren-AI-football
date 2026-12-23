// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class CatalogValuesTest {

  private static final String STATSBOMB = "statsbomb";
  private static final UUID ID = UUID.fromString("01900000-0000-7000-8000-000000000001");

  @ParameterizedTest
  @EnumSource(names = {"LINKED", "CREATED"})
  void matchLinkThatIsLinkedOrCreatedNeedsItsTeams(MatchLinkState state) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> matchLink(state, null, null))
        .withMessage("match link " + ID + " is " + state + " with the teams null");
  }

  @ParameterizedTest
  @EnumSource(names = {"UNLINKED", "FAILED"})
  void matchLinkThatIsUnlinkedOrFailedHasNoTeams(MatchLinkState state) {
    LinkedTeams teams =
        new LinkedTeams(
            new EntityReference(ID, new ExternalReference(STATSBOMB, "779")),
            new EntityReference(ID, new ExternalReference(STATSBOMB, "771")));

    assertThatIllegalArgumentException()
        .isThrownBy(() -> matchLink(state, "some-code: some detail", teams))
        .withMessage("match link " + ID + " is " + state + " with the teams " + teams);
  }

  private static MatchLink matchLink(
      MatchLinkState state, @Nullable String reason, @Nullable LinkedTeams teams) {
    ExternalReference match = new ExternalReference(STATSBOMB, "3869685");
    return new MatchLink(
        ID,
        new IngestionBatchIngested(
            ID, match, new SourceEdition(match, match), new RawRecordVersion(ID, BigInteger.ONE)),
        state,
        reason,
        teams,
        List.of(),
        List.of(),
        Instant.EPOCH);
  }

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
            .map(code -> new CompetitionOutcome(code, CompetitionOutcome.Status.SYNCED, null, null))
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
        .isThrownBy(() -> new CompetitionOutcome("PL", status, failure, null))
        .withMessageContaining("failure");
  }

  @ParameterizedTest
  @CsvSource({
    "2025-08-15, 2026-05-24, 2025/26",
    "2026-01-17, 2026-12-06, 2026",
    "1999-08-01, 2000-05-31, 1999/00",
    "2024-06-14, 2026-07-14, 2024/26"
  })
  void seasonIsLabelledByTheYearsItSpans(LocalDate startDate, LocalDate endDate, String label) {
    assertThat(new Season(ID, ID, startDate, endDate).label()).isEqualTo(label);
  }

  @Test
  void seasonRejectsEndBeforeStart() {
    assertThatIllegalArgumentException()
        .isThrownBy(
            () -> new Season(ID, ID, LocalDate.parse("2026-05-24"), LocalDate.parse("2026-05-23")))
        .withMessageContaining("ends before it starts");
  }

  @ParameterizedTest
  @CsvSource({"-1, 0", "0, -1"})
  void matchResultRejectsNegativeGoals(int home, int away) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new MatchResult.Goals(home, away))
        .withMessageContaining("negative");
  }

  @ParameterizedTest
  @ValueSource(strings = {"SCHEDULED", "IN_PLAY", "POSTPONED", "CANCELLED"})
  void matchThatIsNotFinishedHasNoResult(MatchStatus status) {
    MatchResult result = new MatchResult(new MatchResult.Goals(1, 0), null, null);

    assertThatIllegalArgumentException()
        .isThrownBy(
            () -> new Match(ID, ID, ID, ID, Instant.parse("2026-01-01T15:00:00Z"), status, result))
        .withMessageContaining("has a result");
  }

  @ParameterizedTest
  @CsvSource({"' ', England, blank name", "Bukayo Saka, ' ', blank nationality"})
  void playerRejectsBlankNameOrBlankNationality(String name, String nationality, String message) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new Player(ID, name, null, nationality))
        .withMessage("player " + ID + " has a " + message);
  }

  @ParameterizedTest
  @CsvSource({"-1, Winger, negative shirt number", "7, ' ', blank position"})
  void squadMembershipRejectsNegativeShirtNumberOrBlankPosition(
      int shirtNumber, String position, String message) {
    Player player = new Player(ID, "Bukayo Saka", null, null);

    assertThatIllegalArgumentException()
        .isThrownBy(() -> new SquadMembership(player, ID, ID, shirtNumber, position))
        .withMessageContaining(message);
  }

  @ParameterizedTest
  @CsvSource({
    "' ', 7, Winger, blank name",
    "Arsenal, -1, Winger, negative shirt number",
    "Arsenal, 7, ' ', blank position"
  })
  void playerSquadMembershipRejectsBlankTeamNameNegativeShirtNumberOrBlankPosition(
      String teamName, int shirtNumber, String position, String message) {
    Season season =
        new Season(ID, ID, LocalDate.parse("2025-08-15"), LocalDate.parse("2026-05-24"));

    assertThatIllegalArgumentException()
        .isThrownBy(() -> new PlayerSquadMembership(ID, teamName, season, shirtNumber, position))
        .withMessageContaining(message);
  }

  @ParameterizedTest
  @CsvSource({"' ', England, blank name", "Bukayo Saka, ' ', blank nationality"})
  void providedPlayerRejectsBlankNameOrBlankNationality(
      String name, String nationality, String message) {
    assertThatIllegalArgumentException()
        .isThrownBy(() ->
            new ProvidedPlayer(new ExternalReference(STATSBOMB, "3468"), name, null, nationality))
        .withMessage("player " + STATSBOMB + "/3468 has a " + message);
  }

  @ParameterizedTest
  @CsvSource({"-1, Winger, negative shirt number", "7, ' ', blank position"})
  void providedSquadMembershipRejectsNegativeShirtNumberOrBlankPosition(
      int shirtNumber, String position, String message) {
    ProvidedPlayer player =
        new ProvidedPlayer(new ExternalReference(STATSBOMB, "3468"), "Bukayo Saka", null, null);

    assertThatIllegalArgumentException()
        .isThrownBy(() -> new ProvidedSquadMembership(player, shirtNumber, position))
        .withMessageContaining(message);
  }

  @ParameterizedTest
  @ValueSource(strings = {"0", "-1"})
  void rawRecordVersionRejectsVersionBelowOne(String version) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new RawRecordVersion(ID, new BigInteger(version)))
        .withMessageContaining("version below 1");
  }

  @Test
  void rawMatchKeepsItsSquadsWhenTheListsTheyCameFromChange() {
    List<ProvidedSquadMembership> squad = new ArrayList<>();
    ProvidedTeam team = new ProvidedTeam(new ExternalReference(STATSBOMB, "1"), "Arsenal");
    LocalDate day = LocalDate.parse("2026-01-01");
    RawMatch match =
        new RawMatch(
            day, Instant.parse("2026-01-01T15:00:00Z"), team, team, day, day, squad, squad);

    squad.add(
        new ProvidedSquadMembership(
            new ProvidedPlayer(new ExternalReference(STATSBOMB, "3468"), "Bukayo Saka", null, null),
            7,
            null));

    assertThat(List.of(match.homeSquad(), match.awaySquad())).containsOnly(List.of());
  }
}
