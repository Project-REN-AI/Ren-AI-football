// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TeamTest {

  private static final UUID ID = UUID.fromString("01900000-0000-7000-8000-000000000031");
  private static final Instant FIRST_SYNC = Instant.parse("2025-07-01T03:00:00Z");
  private static final Instant RENAMING_SYNC = Instant.parse("2025-10-01T03:00:00Z");
  private static final String OLD_NAME = "Arsenal FC";
  private static final String NEW_NAME = "Arsenal";

  @Test
  void newTeamHasOnlyItsNameSinceItWasFirstSeen() {
    Team team = Team.named(ID, OLD_NAME, FIRST_SYNC);

    assertThat(List.of(team.currentName(), team.formerNames()))
        .containsExactly(new TeamName(OLD_NAME, FIRST_SYNC, null), List.of());
  }

  @Test
  void renamingClosesTheCurrentNameAtTheInstantAndOpensTheNewOne() {
    Team renamed = Team.named(ID, OLD_NAME, FIRST_SYNC).renamed(NEW_NAME, RENAMING_SYNC);

    assertThat(List.of(renamed.currentName(), renamed.formerNames()))
        .containsExactly(
            new TeamName(NEW_NAME, RENAMING_SYNC, null),
            List.of(new TeamName(OLD_NAME, FIRST_SYNC, RENAMING_SYNC)));
  }

  @Test
  void renamingToTheCurrentNameChangesNothing() {
    Team team = Team.named(ID, OLD_NAME, FIRST_SYNC);

    assertThat(team.renamed(OLD_NAME, RENAMING_SYNC)).isEqualTo(team);
  }

  @Test
  void renamingAtTheInstantTheCurrentNameStartedReplacesIt() {
    Team renamed = Team.named(ID, OLD_NAME, FIRST_SYNC).renamed(NEW_NAME, FIRST_SYNC);

    assertThat(renamed).isEqualTo(Team.named(ID, NEW_NAME, FIRST_SYNC));
  }

  @Test
  void renamingBeforeTheCurrentNameStartedIsRejected() {
    Team team = Team.named(ID, OLD_NAME, RENAMING_SYNC);

    assertThatIllegalArgumentException()
        .isThrownBy(() -> team.renamed(NEW_NAME, FIRST_SYNC))
        .withMessage(
            "team "
                + ID
                + " cannot be renamed at 2025-07-01T03:00:00Z, before its current name started at"
                + " 2025-10-01T03:00:00Z");
  }

  @Test
  void listsTheFormerNamesTheLatestFirst() {
    Instant third = Instant.parse("2026-01-01T03:00:00Z");
    Team team =
        Team.named(ID, "Woolwich Arsenal", FIRST_SYNC)
            .renamed(OLD_NAME, RENAMING_SYNC)
            .renamed(NEW_NAME, third);

    assertThat(team.formerNames())
        .containsExactly(
            new TeamName(OLD_NAME, RENAMING_SYNC, third),
            new TeamName("Woolwich Arsenal", FIRST_SYNC, RENAMING_SYNC));
  }

  @ParameterizedTest
  @CsvSource({
    "2025-08-15T19:00:00Z, Arsenal FC",
    "2025-10-01T02:59:59Z, Arsenal FC",
    "2025-10-01T03:00:00Z, Arsenal",
    "2026-05-24T15:00:00Z, Arsenal",
    "2020-01-01T00:00:00Z, Arsenal FC"
  })
  void nameAtAnInstantIsTheOneInForceThenOrTheFirstBeforeAnyWas(Instant at, String name) {
    Team team = Team.named(ID, OLD_NAME, FIRST_SYNC).renamed(NEW_NAME, RENAMING_SYNC);

    assertThat(team.nameAt(at)).isEqualTo(name);
  }

  @Test
  void teamNameRejectsBlankName() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new TeamName(" ", FIRST_SYNC, null))
        .withMessage("team name is blank");
  }

  @Test
  void teamNameRejectsEndThatIsNotAfterTheStart() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new TeamName(OLD_NAME, FIRST_SYNC, FIRST_SYNC))
        .withMessage(
            "team name Arsenal FC ends at 2025-07-01T03:00:00Z, not after it starts at"
                + " 2025-07-01T03:00:00Z");
  }

  @Test
  void teamRejectsNamesThatDoNotFollowOneAnotherUpToAnOpenCurrentName() {
    List<List<TeamName>> broken =
        List.of(
            List.of(),
            List.of(new TeamName(OLD_NAME, FIRST_SYNC, RENAMING_SYNC)),
            List.of(
                new TeamName(OLD_NAME, FIRST_SYNC, null),
                new TeamName(NEW_NAME, RENAMING_SYNC, null)),
            List.of(
                new TeamName(OLD_NAME, FIRST_SYNC, RENAMING_SYNC),
                new TeamName(NEW_NAME, RENAMING_SYNC.plusSeconds(1), null)));

    assertThat(broken)
        .allSatisfy(names ->
            assertThatIllegalArgumentException()
                .isThrownBy(() -> new Team(ID, names))
                .withMessageStartingWith("team " + ID + " needs names that follow one another"));
  }

  @Test
  void providedTeamRejectsBlankName() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new ProvidedTeam(new ExternalReference("football-data", "57"), ""))
        .withMessage("team football-data/57 has a blank name");
  }
}
