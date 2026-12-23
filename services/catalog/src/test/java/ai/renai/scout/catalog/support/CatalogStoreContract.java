// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.catchThrowable;

import ai.renai.scout.catalog.domain.CatalogChanged.Entity;
import ai.renai.scout.catalog.domain.CatalogStore;
import ai.renai.scout.catalog.domain.Competition;
import ai.renai.scout.catalog.domain.DatedMatch;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.Match;
import ai.renai.scout.catalog.domain.MatchResult;
import ai.renai.scout.catalog.domain.MatchStatus;
import ai.renai.scout.catalog.domain.Page;
import ai.renai.scout.catalog.domain.PageRequest;
import ai.renai.scout.catalog.domain.Player;
import ai.renai.scout.catalog.domain.PlayerSquadMembership;
import ai.renai.scout.catalog.domain.ReferencedEntity;
import ai.renai.scout.catalog.domain.Season;
import ai.renai.scout.catalog.domain.SquadMembership;
import ai.renai.scout.catalog.domain.Team;
import ai.renai.scout.catalog.domain.TeamName;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Behaviour every {@link CatalogStore} keeps. A concrete subclass runs it against one
 * implementation by returning a new, empty store from {@link #newCatalogStore()}.
 */
public abstract class CatalogStoreContract {

  private static final String LEFT_WING = "Left Wing";
  private static final String NIGERIA = "Nigeria";
  private static final String SAKA_NAME = "Saka";
  private static final String BUKAYO_SAKA = "Bukayo Saka";
  private static final String ENGLAND = "England";
  private static final Competition PREMIER_LEAGUE =
      new Competition(
          UUID.fromString("01900000-0000-7000-8000-000000000001"), "Premier League", ENGLAND);
  private static final Competition BUNDESLIGA =
      new Competition(
          UUID.fromString("01900000-0000-7000-8000-000000000002"), "Bundesliga", "Germany");
  private static final Competition PRIMEIRA_LIGA =
      new Competition(
          UUID.fromString("01900000-0000-7000-8000-000000000003"), "Primeira Liga", "Portugal");
  private static final String FOOTBALL_DATA = "football-data";
  private static final String STATSBOMB = "statsbomb";
  private static final String CHANGES_FAILED = "the changes failed";
  private static final String UNKNOWN_EXTERNAL_ID = "9999";
  private static final ExternalReference PREMIER_LEAGUE_REFERENCE =
      new ExternalReference(FOOTBALL_DATA, "2021");
  private static final ExternalReference BUNDESLIGA_REFERENCE =
      new ExternalReference(FOOTBALL_DATA, "2002");
  private static final ExternalReference PRIMEIRA_LIGA_REFERENCE =
      new ExternalReference(FOOTBALL_DATA, "2017");
  private static final PageRequest FIRST_PAGE = new PageRequest(0, 50);
  private static final Season SEASON_2025 =
      new Season(
          UUID.fromString("01900000-0000-7000-8000-000000000011"),
          PREMIER_LEAGUE.id(),
          LocalDate.parse("2025-08-15"),
          LocalDate.parse("2026-05-24"));
  private static final Season SEASON_2024 =
      new Season(
          UUID.fromString("01900000-0000-7000-8000-000000000012"),
          PREMIER_LEAGUE.id(),
          LocalDate.parse("2024-08-16"),
          LocalDate.parse("2025-05-25"));
  private static final Season SEASON_2023 =
      new Season(
          UUID.fromString("01900000-0000-7000-8000-000000000013"),
          PREMIER_LEAGUE.id(),
          LocalDate.parse("2023-08-11"),
          LocalDate.parse("2024-05-19"));
  private static final Season BUNDESLIGA_2025 =
      new Season(
          UUID.fromString("01900000-0000-7000-8000-000000000014"),
          BUNDESLIGA.id(),
          LocalDate.parse("2025-08-22"),
          LocalDate.parse("2026-05-16"));
  private static final ExternalReference SEASON_2025_REFERENCE =
      new ExternalReference(FOOTBALL_DATA, "2403");
  private static final ExternalReference SEASON_2024_REFERENCE =
      new ExternalReference(FOOTBALL_DATA, "2287");
  private static final String ARSENAL_FC = "Arsenal FC";
  private static final String ARSENAL_NAME = "Arsenal";
  private static final String RIGHT_WING = "Right Wing";
  private static final ExternalReference ARSENAL_REFERENCE =
      new ExternalReference(FOOTBALL_DATA, "57");
  private static final ExternalReference CHELSEA_REFERENCE =
      new ExternalReference(FOOTBALL_DATA, "61");
  private static final Instant FIRST_SYNC = Instant.parse("2025-07-01T03:00:00.123456Z");
  private static final Instant RENAMING_SYNC = Instant.parse("2025-10-01T03:00:00Z");
  private static final Team ARSENAL_TEAM =
      Team.named(UUID.fromString("01900000-0000-7000-8000-000000000031"), ARSENAL_NAME, FIRST_SYNC);
  private static final Team CHELSEA_TEAM =
      Team.named(UUID.fromString("01900000-0000-7000-8000-000000000032"), "Chelsea", FIRST_SYNC);
  private static final UUID ARSENAL = ARSENAL_TEAM.id();
  private static final UUID CHELSEA = CHELSEA_TEAM.id();
  private static final Instant KICK_OFF = Instant.parse("2025-08-17T15:30:00Z");
  private static final Match FINISHED_MATCH =
      new Match(
          UUID.fromString("01900000-0000-7000-8000-000000000021"),
          SEASON_2025.id(),
          ARSENAL,
          CHELSEA,
          KICK_OFF,
          MatchStatus.FINISHED,
          new MatchResult(
              new MatchResult.Goals(1, 1),
              new MatchResult.Goals(0, 0),
              new MatchResult.Goals(4, 3)));
  private static final Match SCHEDULED_MATCH =
      new Match(
          UUID.fromString("01900000-0000-7000-8000-000000000022"),
          SEASON_2025.id(),
          CHELSEA,
          ARSENAL,
          KICK_OFF.plusSeconds(86_400),
          MatchStatus.SCHEDULED,
          null);
  private static final ExternalReference FINISHED_MATCH_REFERENCE =
      new ExternalReference(FOOTBALL_DATA, "537785");

  private static final Player SAKA =
      new Player(
          UUID.fromString("01900000-0000-7000-8000-000000000041"),
          BUKAYO_SAKA,
          LocalDate.parse("2001-09-05"),
          ENGLAND);
  private static final Player RICE =
      new Player(
          UUID.fromString("01900000-0000-7000-8000-000000000042"), "Declan Rice", null, null);
  private static final Player JORGINHO =
      new Player(
          UUID.fromString("01900000-0000-7000-8000-000000000043"),
          "Jorginho",
          LocalDate.parse("1991-12-20"),
          null);
  private static final ExternalReference SAKA_REFERENCE = new ExternalReference(STATSBOMB, "3468");
  private static final ExternalReference OPENING_MATCH = new ExternalReference(STATSBOMB, "3901");
  private static final ExternalReference SECOND_MATCH = new ExternalReference(STATSBOMB, "3902");
  private static final ExternalReference NEXT_ROUND_MATCH = new ExternalReference(STATSBOMB, "811");
  private static final ExternalReference LONGER_ID_MATCH =
      new ExternalReference(STATSBOMB, "10001");
  private static final LocalDate AUGUST_16 = LocalDate.parse("2025-08-16");
  private static final LocalDate AUGUST_23 = LocalDate.parse("2025-08-23");

  /** Returns a store that no test has saved into yet. */
  protected abstract CatalogStore newCatalogStore();

  @Test
  void newStoreListsNoCompetitions() {
    assertThat(newCatalogStore().competitions(FIRST_PAGE))
        .isEqualTo(new Page<>(List.of(), new PageRequest(0, 50), 0));
  }

  @Test
  void findsSavedCompetitionById() {
    CatalogStore store = newCatalogStore();

    store.saveCompetition(PREMIER_LEAGUE, PREMIER_LEAGUE_REFERENCE);

    assertThat(store.competition(PREMIER_LEAGUE.id())).contains(PREMIER_LEAGUE);
  }

  @Test
  void findsNoCompetitionForAnUnknownId() {
    CatalogStore store = newCatalogStore();
    store.saveCompetition(PREMIER_LEAGUE, PREMIER_LEAGUE_REFERENCE);

    assertThat(store.competition(BUNDESLIGA.id())).isEmpty();
  }

  @Test
  void findsSavedCompetitionByItsExternalReference() {
    CatalogStore store = newCatalogStore();

    store.saveCompetition(PREMIER_LEAGUE, PREMIER_LEAGUE_REFERENCE);

    assertThat(store.competitionReferencedBy(PREMIER_LEAGUE_REFERENCE)).contains(PREMIER_LEAGUE);
  }

  @Test
  void findsNoCompetitionForTheSameIdInAnotherDataProvider() {
    CatalogStore store = newCatalogStore();
    store.saveCompetition(PREMIER_LEAGUE, PREMIER_LEAGUE_REFERENCE);

    assertThat(store.competitionReferencedBy(new ExternalReference(STATSBOMB, "2021"))).isEmpty();
  }

  @Test
  void savingTheSameCompetitionAgainReplacesItsNameAndArea() {
    CatalogStore store = newCatalogStore();
    Competition renamed = new Competition(PREMIER_LEAGUE.id(), "English Premier League", "UK");
    store.saveCompetition(PREMIER_LEAGUE, PREMIER_LEAGUE_REFERENCE);

    store.saveCompetition(renamed, PREMIER_LEAGUE_REFERENCE);

    assertThat(store.competitions(FIRST_PAGE))
        .isEqualTo(new Page<>(List.of(renamed), new PageRequest(0, 50), 1));
  }

  @Test
  void linksOneReferencePerDataProviderToTheSameCompetition() {
    CatalogStore store = newCatalogStore();
    ExternalReference statsBomb = new ExternalReference(STATSBOMB, "2");
    store.saveCompetition(PREMIER_LEAGUE, PREMIER_LEAGUE_REFERENCE);

    store.saveCompetition(PREMIER_LEAGUE, statsBomb);

    assertThat(
            List.of(
                store.competitionReferencedBy(PREMIER_LEAGUE_REFERENCE),
                store.competitionReferencedBy(statsBomb)))
        .containsOnly(Optional.of(PREMIER_LEAGUE));
  }

  @Test
  void listsCompetitionsByNameOnePageAtTimeWithTheTotal() {
    CatalogStore store = newCatalogStore();
    store.saveCompetition(PRIMEIRA_LIGA, PRIMEIRA_LIGA_REFERENCE);
    store.saveCompetition(PREMIER_LEAGUE, PREMIER_LEAGUE_REFERENCE);
    store.saveCompetition(BUNDESLIGA, BUNDESLIGA_REFERENCE);

    assertThat(
            List.of(
                store.competitions(new PageRequest(0, 2)),
                store.competitions(new PageRequest(2, 2)),
                store.competitions(new PageRequest(5, 2))))
        .containsExactly(
            new Page<>(List.of(BUNDESLIGA, PREMIER_LEAGUE), new PageRequest(0, 2), 3),
            new Page<>(List.of(PRIMEIRA_LIGA), new PageRequest(2, 2), 3),
            new Page<>(List.of(), new PageRequest(5, 2), 3));
  }

  @Test
  void listsCompetitionsWithTheSameNameById() {
    CatalogStore store = newCatalogStore();
    Competition laterId =
        new Competition(UUID.fromString("01900000-0000-7000-8000-0000000000ff"), "Cup", "Spain");
    Competition earlierId =
        new Competition(UUID.fromString("01900000-0000-7000-8000-00000000000a"), "Cup", "France");
    store.saveCompetition(laterId, new ExternalReference(FOOTBALL_DATA, "1"));
    store.saveCompetition(earlierId, new ExternalReference(FOOTBALL_DATA, "2"));

    assertThat(store.competitions(FIRST_PAGE).items()).containsExactly(earlierId, laterId);
  }

  @Test
  void rejectsReferenceAlreadyLinkedToAnotherCompetition() {
    CatalogStore store = newCatalogStore();
    store.saveCompetition(PREMIER_LEAGUE, PREMIER_LEAGUE_REFERENCE);

    assertThatIllegalStateException()
        .isThrownBy(() -> store.saveCompetition(BUNDESLIGA, PREMIER_LEAGUE_REFERENCE));
  }

  @Test
  void keepsTheStoreUnchangedAfterRejectingReferenceLinkedToAnotherCompetition() {
    CatalogStore store = newCatalogStore();
    store.saveCompetition(PREMIER_LEAGUE, PREMIER_LEAGUE_REFERENCE);

    var _ = catchThrowable(() -> store.saveCompetition(BUNDESLIGA, PREMIER_LEAGUE_REFERENCE));

    assertThat(store.competitions(FIRST_PAGE).items()).containsExactly(PREMIER_LEAGUE);
  }

  @Test
  void rejectsSecondReferenceOfTheSameDataProvider() {
    CatalogStore store = newCatalogStore();
    store.saveCompetition(PREMIER_LEAGUE, PREMIER_LEAGUE_REFERENCE);

    assertThatIllegalStateException()
        .isThrownBy(() ->
            store.saveCompetition(
                PREMIER_LEAGUE, new ExternalReference(FOOTBALL_DATA, UNKNOWN_EXTERNAL_ID)));
  }

  @Test
  void keepsTheStoreUnchangedAfterRejectingSecondReferenceOfTheSameDataProvider() {
    CatalogStore store = newCatalogStore();
    Competition renamed = new Competition(PREMIER_LEAGUE.id(), "English Premier League", "UK");
    ExternalReference other = new ExternalReference(FOOTBALL_DATA, UNKNOWN_EXTERNAL_ID);
    store.saveCompetition(PREMIER_LEAGUE, PREMIER_LEAGUE_REFERENCE);

    var _ = catchThrowable(() -> store.saveCompetition(renamed, other));

    assertThat(
            List.of(store.competition(PREMIER_LEAGUE.id()), store.competitionReferencedBy(other)))
        .containsExactly(Optional.of(PREMIER_LEAGUE), Optional.empty());
  }

  @Test
  void atomicallyKeepsEveryChangeAndReturnsWhatTheChangesReturn() {
    CatalogStore store = newCatalogStore();

    String returned =
        store.atomically(() -> {
          store.saveCompetition(PREMIER_LEAGUE, PREMIER_LEAGUE_REFERENCE);
          store.saveSeason(SEASON_2025, SEASON_2025_REFERENCE);
          return "done";
        });

    assertThat(
            List.of(
                returned, store.competition(PREMIER_LEAGUE.id()), store.season(SEASON_2025.id())))
        .containsExactly("done", Optional.of(PREMIER_LEAGUE), Optional.of(SEASON_2025));
  }

  @Test
  void snapshotReturnsWhatTheReadsReturn() {
    CatalogStore store = newCatalogStore();
    store.saveCompetition(PREMIER_LEAGUE, PREMIER_LEAGUE_REFERENCE);

    assertThat(store.snapshot(() -> store.competition(PREMIER_LEAGUE.id())))
        .contains(PREMIER_LEAGUE);
  }

  @Test
  void atomicallyKeepsNoChangeWhenTheChangesThrow() {
    CatalogStore store = newCatalogStore();
    store.saveCompetition(PREMIER_LEAGUE, PREMIER_LEAGUE_REFERENCE);

    Throwable thrown = catchThrowable(() -> store.atomically(() -> saveAllThenFail(store)));

    assertThat(
            List.of(
                thrown.getClass(),
                store.competition(PREMIER_LEAGUE.id()),
                store.seasonReferencedBy(SEASON_2025_REFERENCE),
                store.match(FINISHED_MATCH.id()),
                store.team(ARSENAL)))
        .containsExactly(
            IllegalArgumentException.class,
            Optional.of(PREMIER_LEAGUE),
            Optional.empty(),
            Optional.empty(),
            Optional.empty());
  }

  private static String saveAllThenFail(CatalogStore store) {
    store.saveCompetition(
        new Competition(PREMIER_LEAGUE.id(), "English Premier League", "UK"),
        PREMIER_LEAGUE_REFERENCE);
    store.saveSeason(SEASON_2025, SEASON_2025_REFERENCE);
    store.saveTeam(ARSENAL_TEAM, ARSENAL_REFERENCE);
    store.saveTeam(CHELSEA_TEAM, CHELSEA_REFERENCE);
    store.saveMatch(FINISHED_MATCH, FINISHED_MATCH_REFERENCE);
    throw new IllegalArgumentException(CHANGES_FAILED);
  }

  @Test
  void findsSavedSeasonByIdAndByItsExternalReference() {
    CatalogStore store = withPremierLeague();

    store.saveSeason(SEASON_2025, SEASON_2025_REFERENCE);

    assertThat(
            List.of(
                store.season(SEASON_2025.id()), store.seasonReferencedBy(SEASON_2025_REFERENCE)))
        .containsOnly(Optional.of(SEASON_2025));
  }

  @Test
  void findsNoSeasonForAnUnknownIdNorForTheReferenceOfAnotherKindOfEntity() {
    CatalogStore store = withPremierLeague();
    store.saveSeason(SEASON_2025, SEASON_2025_REFERENCE);

    assertThat(
            List.of(
                store.season(SEASON_2024.id()), store.seasonReferencedBy(PREMIER_LEAGUE_REFERENCE)))
        .containsOnly(Optional.empty());
  }

  @Test
  void savingTheSameSeasonAgainReplacesItsDates() {
    CatalogStore store = withPremierLeague();
    Season moved =
        new Season(
            SEASON_2025.id(),
            PREMIER_LEAGUE.id(),
            LocalDate.parse("2025-08-16"),
            LocalDate.parse("2026-05-31"));
    store.saveSeason(SEASON_2025, SEASON_2025_REFERENCE);

    store.saveSeason(moved, SEASON_2025_REFERENCE);

    assertThat(store.seasons(PREMIER_LEAGUE.id(), FIRST_PAGE))
        .isEqualTo(new Page<>(List.of(moved), FIRST_PAGE, 1));
  }

  @Test
  void listsTheSeasonsOfOneCompetitionThatStartsLastFirstOnePageAtTimeWithTheTotal() {
    CatalogStore store = withPremierLeague();
    store.saveCompetition(BUNDESLIGA, BUNDESLIGA_REFERENCE);
    store.saveSeason(SEASON_2024, SEASON_2024_REFERENCE);
    store.saveSeason(BUNDESLIGA_2025, new ExternalReference(FOOTBALL_DATA, "2406"));
    store.saveSeason(SEASON_2023, new ExternalReference(FOOTBALL_DATA, "1564"));
    store.saveSeason(SEASON_2025, SEASON_2025_REFERENCE);

    assertThat(
            List.of(
                store.seasons(PREMIER_LEAGUE.id(), new PageRequest(0, 2)),
                store.seasons(PREMIER_LEAGUE.id(), new PageRequest(2, 2)),
                store.seasons(PRIMEIRA_LIGA.id(), FIRST_PAGE)))
        .containsExactly(
            new Page<>(List.of(SEASON_2025, SEASON_2024), new PageRequest(0, 2), 3),
            new Page<>(List.of(SEASON_2023), new PageRequest(2, 2), 3),
            new Page<>(List.of(), FIRST_PAGE, 0));
  }

  @Test
  void listsSeasonsThatStartOnTheSameDayById() {
    CatalogStore store = withPremierLeague();
    Season laterId =
        new Season(
            UUID.fromString("01900000-0000-7000-8000-0000000000ff"),
            PREMIER_LEAGUE.id(),
            SEASON_2025.startDate(),
            SEASON_2025.endDate());
    store.saveSeason(laterId, new ExternalReference(FOOTBALL_DATA, "1"));
    store.saveSeason(SEASON_2025, SEASON_2025_REFERENCE);

    assertThat(store.seasons(PREMIER_LEAGUE.id(), FIRST_PAGE).items())
        .containsExactly(SEASON_2025, laterId);
  }

  @Test
  void rejectsSeasonReferenceAlreadyLinkedToAnotherSeason() {
    CatalogStore store = withPremierLeague();
    store.saveSeason(SEASON_2025, SEASON_2025_REFERENCE);

    assertThatIllegalStateException()
        .isThrownBy(() -> store.saveSeason(SEASON_2024, SEASON_2025_REFERENCE));
  }

  @Test
  void findsSavedMatchWithItsResultByIdAndByItsExternalReference() {
    CatalogStore store = withPremierLeagueSeason();

    store.saveMatch(FINISHED_MATCH, FINISHED_MATCH_REFERENCE);

    assertThat(
            List.of(
                store.match(FINISHED_MATCH.id()),
                store.matchReferencedBy(FINISHED_MATCH_REFERENCE)))
        .containsOnly(Optional.of(FINISHED_MATCH));
  }

  @Test
  void findsSavedMatchWithoutResultOrWithOnlyTheResultOfRegularTime() {
    CatalogStore store = withPremierLeagueSeason();
    Match regularTimeOnly =
        new Match(
            UUID.fromString("01900000-0000-7000-8000-000000000023"),
            SEASON_2025.id(),
            ARSENAL,
            CHELSEA,
            KICK_OFF,
            MatchStatus.FINISHED,
            new MatchResult(new MatchResult.Goals(2, 0), null, null));

    store.saveMatch(SCHEDULED_MATCH, new ExternalReference(FOOTBALL_DATA, "1"));
    store.saveMatch(regularTimeOnly, new ExternalReference(FOOTBALL_DATA, "2"));

    assertThat(List.of(store.match(SCHEDULED_MATCH.id()), store.match(regularTimeOnly.id())))
        .containsExactly(Optional.of(SCHEDULED_MATCH), Optional.of(regularTimeOnly));
  }

  @Test
  void findsNoMatchForAnUnknownIdNorForTheReferenceOfAnotherKindOfEntity() {
    CatalogStore store = withPremierLeagueSeason();
    store.saveMatch(FINISHED_MATCH, FINISHED_MATCH_REFERENCE);

    assertThat(
            List.of(
                store.match(SCHEDULED_MATCH.id()), store.matchReferencedBy(SEASON_2025_REFERENCE)))
        .containsOnly(Optional.empty());
  }

  @Test
  void savingTheSameMatchAgainReplacesItsStatusStartAndResult() {
    CatalogStore store = withPremierLeagueSeason();
    ExternalReference reference = new ExternalReference(FOOTBALL_DATA, "1");
    Match finished =
        new Match(
            SCHEDULED_MATCH.id(),
            SEASON_2025.id(),
            CHELSEA,
            ARSENAL,
            KICK_OFF.plusSeconds(90_000),
            MatchStatus.FINISHED,
            new MatchResult(new MatchResult.Goals(3, 2), null, null));
    store.saveMatch(SCHEDULED_MATCH, reference);

    store.saveMatch(finished, reference);

    assertThat(store.matches(SEASON_2025.id(), FIRST_PAGE))
        .isEqualTo(new Page<>(List.of(finished), FIRST_PAGE, 1));
  }

  @Test
  void listsTheMatchesOfOneSeasonByStartAndThenByIdOnePageAtTimeWithTheTotal() {
    CatalogStore store = withPremierLeagueSeason();
    store.saveSeason(SEASON_2024, SEASON_2024_REFERENCE);
    Match sameStartLaterId =
        new Match(
            UUID.fromString("01900000-0000-7000-8000-0000000000fe"),
            SEASON_2025.id(),
            CHELSEA,
            ARSENAL,
            KICK_OFF,
            MatchStatus.SCHEDULED,
            null);
    Match otherSeason =
        new Match(
            UUID.fromString("01900000-0000-7000-8000-000000000024"),
            SEASON_2024.id(),
            CHELSEA,
            ARSENAL,
            KICK_OFF,
            MatchStatus.SCHEDULED,
            null);
    store.saveMatch(SCHEDULED_MATCH, new ExternalReference(FOOTBALL_DATA, "1"));
    store.saveMatch(sameStartLaterId, new ExternalReference(FOOTBALL_DATA, "2"));
    store.saveMatch(otherSeason, new ExternalReference(FOOTBALL_DATA, "3"));
    store.saveMatch(FINISHED_MATCH, FINISHED_MATCH_REFERENCE);

    assertThat(
            List.of(
                store.matches(SEASON_2025.id(), new PageRequest(0, 2)),
                store.matches(SEASON_2025.id(), new PageRequest(2, 2)),
                store.matches(SEASON_2023.id(), FIRST_PAGE)))
        .containsExactly(
            new Page<>(List.of(FINISHED_MATCH, sameStartLaterId), new PageRequest(0, 2), 3),
            new Page<>(List.of(SCHEDULED_MATCH), new PageRequest(2, 2), 3),
            new Page<>(List.of(), FIRST_PAGE, 0));
  }

  @Test
  void rejectsMatchReferenceAlreadyLinkedToAnotherMatch() {
    CatalogStore store = withPremierLeagueSeason();
    store.saveMatch(FINISHED_MATCH, FINISHED_MATCH_REFERENCE);

    assertThatIllegalStateException()
        .isThrownBy(() -> store.saveMatch(SCHEDULED_MATCH, FINISHED_MATCH_REFERENCE));
  }

  @Test
  void rejectsSecondMatchReferenceOfTheSameDataProvider() {
    CatalogStore store = withPremierLeagueSeason();
    store.saveMatch(FINISHED_MATCH, FINISHED_MATCH_REFERENCE);

    assertThatIllegalStateException()
        .isThrownBy(() ->
            store.saveMatch(
                FINISHED_MATCH, new ExternalReference(FOOTBALL_DATA, UNKNOWN_EXTERNAL_ID)));
  }

  private static String renameAndAddToSeasonThenFail(CatalogStore store) {
    store.saveTeam(ARSENAL_TEAM.renamed(ARSENAL_FC, RENAMING_SYNC), ARSENAL_REFERENCE);
    store.addTeamToSeason(SEASON_2025.id(), ARSENAL);
    throw new IllegalArgumentException(CHANGES_FAILED);
  }

  private CatalogStore withPremierLeague() {
    CatalogStore store = newCatalogStore();
    store.saveCompetition(PREMIER_LEAGUE, PREMIER_LEAGUE_REFERENCE);
    return store;
  }

  private CatalogStore withPremierLeagueSeason() {
    CatalogStore store = withPremierLeague();
    store.saveSeason(SEASON_2025, SEASON_2025_REFERENCE);
    store.saveTeam(ARSENAL_TEAM, ARSENAL_REFERENCE);
    store.saveTeam(CHELSEA_TEAM, CHELSEA_REFERENCE);
    return store;
  }

  @Test
  void findsSavedTeamWithItsNamesByIdAndByItsExternalReference() {
    CatalogStore store = newCatalogStore();
    Team renamed = ARSENAL_TEAM.renamed(ARSENAL_FC, RENAMING_SYNC);

    store.saveTeam(renamed, ARSENAL_REFERENCE);

    assertThat(List.of(store.team(ARSENAL), store.teamReferencedBy(ARSENAL_REFERENCE)))
        .containsOnly(Optional.of(renamed));
  }

  @Test
  void findsNoTeamForAnUnknownIdNorForTheReferenceOfAnotherKindOfEntity() {
    CatalogStore store = withPremierLeague();
    store.saveTeam(ARSENAL_TEAM, ARSENAL_REFERENCE);

    assertThat(List.of(store.team(CHELSEA), store.teamReferencedBy(PREMIER_LEAGUE_REFERENCE)))
        .containsOnly(Optional.empty());
  }

  @Test
  void savingTheSameTeamAgainReplacesItsNames() {
    CatalogStore store = newCatalogStore();
    Team renamed = ARSENAL_TEAM.renamed(ARSENAL_FC, RENAMING_SYNC);
    store.saveTeam(ARSENAL_TEAM, ARSENAL_REFERENCE);

    store.saveTeam(renamed, ARSENAL_REFERENCE);

    assertThat(store.team(ARSENAL).map(Team::names))
        .contains(
            List.of(
                new TeamName(ARSENAL_NAME, FIRST_SYNC, RENAMING_SYNC),
                new TeamName(ARSENAL_FC, RENAMING_SYNC, null)));
  }

  @Test
  void rejectsTeamReferenceAlreadyLinkedToAnotherTeamAndKeepsTheStoreUnchanged() {
    CatalogStore store = newCatalogStore();
    store.saveTeam(ARSENAL_TEAM, ARSENAL_REFERENCE);

    Throwable thrown = catchThrowable(() -> store.saveTeam(CHELSEA_TEAM, ARSENAL_REFERENCE));

    assertThat(List.of(thrown.getClass(), store.team(CHELSEA)))
        .containsExactly(IllegalStateException.class, Optional.empty());
  }

  @Test
  void listsTheTeamsOfOneSeasonByCurrentNameOnePageAtTimeWithTheTotal() {
    CatalogStore store = withPremierLeagueSeason();
    store.saveSeason(SEASON_2024, SEASON_2024_REFERENCE);
    Team aston =
        Team.named(UUID.fromString("01900000-0000-7000-8000-000000000033"), "Villa", FIRST_SYNC)
            .renamed("Aston Villa", RENAMING_SYNC);
    store.saveTeam(aston, new ExternalReference(FOOTBALL_DATA, "58"));
    store.addTeamToSeason(SEASON_2025.id(), CHELSEA);
    store.addTeamToSeason(SEASON_2025.id(), aston.id());
    store.addTeamToSeason(SEASON_2025.id(), ARSENAL);
    store.addTeamToSeason(SEASON_2025.id(), ARSENAL);
    store.addTeamToSeason(SEASON_2024.id(), CHELSEA);

    assertThat(
            List.of(
                store.teams(SEASON_2025.id(), new PageRequest(0, 2)),
                store.teams(SEASON_2025.id(), new PageRequest(2, 2)),
                store.teams(SEASON_2023.id(), FIRST_PAGE)))
        .containsExactly(
            new Page<>(List.of(ARSENAL_TEAM, aston), new PageRequest(0, 2), 3),
            new Page<>(List.of(CHELSEA_TEAM), new PageRequest(2, 2), 3),
            new Page<>(List.of(), FIRST_PAGE, 0));
  }

  @Test
  void listsTheSeasonsOfOneTeamThatStartsLastFirst() {
    CatalogStore store = withPremierLeagueSeason();
    store.saveCompetition(BUNDESLIGA, BUNDESLIGA_REFERENCE);
    store.saveSeason(SEASON_2023, new ExternalReference(FOOTBALL_DATA, "1564"));
    store.saveSeason(BUNDESLIGA_2025, new ExternalReference(FOOTBALL_DATA, "2406"));
    store.saveSeason(SEASON_2024, SEASON_2024_REFERENCE);
    store.addTeamToSeason(SEASON_2023.id(), ARSENAL);
    store.addTeamToSeason(BUNDESLIGA_2025.id(), ARSENAL);
    store.addTeamToSeason(SEASON_2025.id(), ARSENAL);
    store.addTeamToSeason(SEASON_2024.id(), CHELSEA);

    assertThat(List.of(store.seasonsOf(ARSENAL), store.seasonsOf(CHELSEA)))
        .containsExactly(List.of(BUNDESLIGA_2025, SEASON_2025, SEASON_2023), List.of(SEASON_2024));
  }

  @Test
  void atomicallyKeepsNoTeamNorTeamOfSeasonWhenTheChangesThrow() {
    CatalogStore store = withPremierLeagueSeason();

    var _ = catchThrowable(() -> store.atomically(() -> renameAndAddToSeasonThenFail(store)));

    assertThat(List.of(store.team(ARSENAL), store.seasonsOf(ARSENAL)))
        .containsExactly(Optional.of(ARSENAL_TEAM), List.of());
  }

  @Test
  void findsSavedPlayerByIdAndByItsExternalReference() {
    CatalogStore store = newCatalogStore();

    store.savePlayer(SAKA, SAKA_REFERENCE);

    assertThat(List.of(store.player(SAKA.id()), store.playerReferencedBy(SAKA_REFERENCE)))
        .containsOnly(Optional.of(SAKA));
  }

  @Test
  void findsSavedPlayerWithoutDateOfBirthNorNationality() {
    CatalogStore store = newCatalogStore();

    store.savePlayer(RICE, new ExternalReference(STATSBOMB, "1"));

    assertThat(store.player(RICE.id())).contains(RICE);
  }

  @Test
  void findsNoPlayerForAnUnknownIdNorForTheReferenceOfAnotherKindOfEntity() {
    CatalogStore store = newCatalogStore();
    store.saveTeam(ARSENAL_TEAM, SAKA_REFERENCE);
    store.savePlayer(RICE, new ExternalReference(STATSBOMB, "1"));

    assertThat(List.of(store.player(SAKA.id()), store.playerReferencedBy(SAKA_REFERENCE)))
        .containsOnly(Optional.empty());
  }

  @Test
  void savingTheSamePlayerAgainReplacesItsNameDateOfBirthAndNationality() {
    CatalogStore store = newCatalogStore();
    Player corrected = new Player(SAKA.id(), SAKA_NAME, null, NIGERIA);
    store.savePlayer(SAKA, SAKA_REFERENCE);

    store.savePlayer(corrected, SAKA_REFERENCE);

    assertThat(store.player(SAKA.id())).contains(corrected);
  }

  @Test
  void rejectsPlayerReferenceAlreadyLinkedToAnotherPlayerAndKeepsTheStoreUnchanged() {
    CatalogStore store = newCatalogStore();
    store.savePlayer(SAKA, SAKA_REFERENCE);

    Throwable thrown = catchThrowable(() -> store.savePlayer(RICE, SAKA_REFERENCE));

    assertThat(List.of(thrown.getClass(), store.player(RICE.id())))
        .containsExactly(IllegalStateException.class, Optional.empty());
  }

  @Test
  void rejectsSecondPlayerReferenceOfTheSameDataProvider() {
    CatalogStore store = newCatalogStore();
    store.savePlayer(SAKA, SAKA_REFERENCE);

    assertThatIllegalStateException()
        .isThrownBy(
            () -> store.savePlayer(SAKA, new ExternalReference(STATSBOMB, UNKNOWN_EXTERNAL_ID)));
  }

  @Test
  void listsTheSquadOfOneTeamInOneSeasonByPlayerNameOnePageAtTimeWithTheTotal() {
    CatalogStore store = withPlayers();
    store.saveSeason(SEASON_2024, SEASON_2024_REFERENCE);
    SquadMembership saka = new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), 7, RIGHT_WING);
    SquadMembership rice = new SquadMembership(RICE, ARSENAL, SEASON_2025.id(), null, null);
    SquadMembership jorginho =
        new SquadMembership(JORGINHO, ARSENAL, SEASON_2025.id(), 20, "Center Defensive Midfield");
    store.saveSquadMembership(saka);
    store.saveSquadMembership(jorginho);
    store.saveSquadMembership(rice);
    store.saveSquadMembership(new SquadMembership(SAKA, ARSENAL, SEASON_2024.id(), 7, null));
    store.saveSquadMembership(new SquadMembership(RICE, CHELSEA, SEASON_2025.id(), 41, null));

    assertThat(
            List.of(
                store.squad(ARSENAL, SEASON_2025.id(), new PageRequest(0, 2)),
                store.squad(ARSENAL, SEASON_2025.id(), new PageRequest(2, 2)),
                store.squad(CHELSEA, SEASON_2024.id(), FIRST_PAGE)))
        .containsExactly(
            new Page<>(List.of(saka, rice), new PageRequest(0, 2), 3),
            new Page<>(List.of(jorginho), new PageRequest(2, 2), 3),
            new Page<>(List.of(), FIRST_PAGE, 0));
  }

  @Test
  void listsPlayersWithTheSameNameInTheSquadById() {
    CatalogStore store = withPlayers();
    Player laterId =
        new Player(
            UUID.fromString("01900000-0000-7000-8000-0000000000ff"), BUKAYO_SAKA, null, null);
    store.savePlayer(laterId, new ExternalReference(STATSBOMB, "2"));
    SquadMembership later = new SquadMembership(laterId, ARSENAL, SEASON_2025.id(), null, null);
    SquadMembership earlier = new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), null, null);
    store.saveSquadMembership(later);
    store.saveSquadMembership(earlier);

    assertThat(store.squad(ARSENAL, SEASON_2025.id(), FIRST_PAGE).items())
        .containsExactly(earlier, later);
  }

  @Test
  void keepsMoreThanOneSquadMembershipOfThePlayerInTheSameSeason() {
    CatalogStore store = withPlayers();
    SquadMembership arsenal = new SquadMembership(JORGINHO, ARSENAL, SEASON_2025.id(), 20, null);
    SquadMembership chelsea = new SquadMembership(JORGINHO, CHELSEA, SEASON_2025.id(), 5, null);

    store.saveSquadMembership(arsenal);
    store.saveSquadMembership(chelsea);

    assertThat(
            List.of(
                store.squad(ARSENAL, SEASON_2025.id(), FIRST_PAGE).items(),
                store.squad(CHELSEA, SEASON_2025.id(), FIRST_PAGE).items()))
        .containsExactly(List.of(arsenal), List.of(chelsea));
  }

  @Test
  void savingTheSameSquadMembershipAgainReplacesItsShirtNumberAndPosition() {
    CatalogStore store = withPlayers();
    SquadMembership moved = new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), null, LEFT_WING);
    store.saveSquadMembership(new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), 7, RIGHT_WING));

    store.saveSquadMembership(moved);

    assertThat(store.squad(ARSENAL, SEASON_2025.id(), FIRST_PAGE))
        .isEqualTo(new Page<>(List.of(moved), FIRST_PAGE, 1));
  }

  @Test
  void listsTheSquadWithEachPlayerAsSaved() {
    CatalogStore store = withPlayers();
    store.saveSquadMembership(new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), 7, null));
    Player corrected = new Player(SAKA.id(), SAKA_NAME, null, NIGERIA);

    store.savePlayer(corrected, SAKA_REFERENCE);

    assertThat(store.squad(ARSENAL, SEASON_2025.id(), FIRST_PAGE).items())
        .containsExactly(new SquadMembership(corrected, ARSENAL, SEASON_2025.id(), 7, null));
  }

  @Test
  void listsTheSquadsOfOnePlayerLatestSeasonFirstThenByTeamNameOnePageAtTimeWithTheTotal() {
    CatalogStore store = withPlayers();
    store.saveSeason(SEASON_2024, SEASON_2024_REFERENCE);
    store.saveSquadMembership(new SquadMembership(SAKA, CHELSEA, SEASON_2025.id(), null, null));
    store.saveSquadMembership(new SquadMembership(SAKA, ARSENAL, SEASON_2024.id(), 87, null));
    store.saveSquadMembership(new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), 7, RIGHT_WING));
    store.saveSquadMembership(new SquadMembership(RICE, ARSENAL, SEASON_2025.id(), 41, null));

    assertThat(
            List.of(
                store.playerSquads(SAKA.id(), new PageRequest(0, 2)),
                store.playerSquads(SAKA.id(), new PageRequest(2, 2)),
                store.playerSquads(JORGINHO.id(), FIRST_PAGE)))
        .containsExactly(
            new Page<>(
                List.of(
                    new PlayerSquadMembership(ARSENAL, ARSENAL_NAME, SEASON_2025, 7, RIGHT_WING),
                    new PlayerSquadMembership(CHELSEA, "Chelsea", SEASON_2025, null, null)),
                new PageRequest(0, 2),
                3),
            new Page<>(
                List.of(new PlayerSquadMembership(ARSENAL, ARSENAL_NAME, SEASON_2024, 87, null)),
                new PageRequest(2, 2),
                3),
            new Page<>(List.of(), FIRST_PAGE, 0));
  }

  @Test
  void listsTheSquadsOfOnePlayerWithTheCurrentNameOfEachTeamAndEachSeasonAsSaved() {
    CatalogStore store = withPlayers();
    store.saveSquadMembership(new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), 7, null));
    Season moved =
        new Season(
            SEASON_2025.id(),
            PREMIER_LEAGUE.id(),
            LocalDate.parse("2025-08-16"),
            LocalDate.parse("2026-05-31"));

    store.saveTeam(ARSENAL_TEAM.renamed(ARSENAL_FC, RENAMING_SYNC), ARSENAL_REFERENCE);
    store.saveSeason(moved, SEASON_2025_REFERENCE);

    assertThat(store.playerSquads(SAKA.id(), FIRST_PAGE).items())
        .containsExactly(new PlayerSquadMembership(ARSENAL, ARSENAL_FC, moved, 7, null));
  }

  @Test
  void listsTheSquadsOfOnePlayerInTeamsWithTheSameNameByTeamId() {
    CatalogStore store = withPlayers();
    store.saveTeam(CHELSEA_TEAM.renamed(ARSENAL_NAME, RENAMING_SYNC), CHELSEA_REFERENCE);
    store.saveSquadMembership(new SquadMembership(SAKA, CHELSEA, SEASON_2025.id(), null, null));
    store.saveSquadMembership(new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), null, null));

    assertThat(store.playerSquads(SAKA.id(), FIRST_PAGE).items())
        .extracting(PlayerSquadMembership::team)
        .containsExactly(ARSENAL, CHELSEA);
  }

  @Test
  void rejectsSquadMembershipOfUnsavedPlayerTeamOrSeasonAndKeepsTheStoreUnchanged() {
    CatalogStore store = withPremierLeagueSeason();
    store.savePlayer(SAKA, SAKA_REFERENCE);
    UUID unsaved = UUID.fromString("01900000-0000-7000-8000-0000000000ee");
    Player unsavedPlayer = new Player(unsaved, "Unsaved", null, null);

    List<Throwable> thrown =
        List.of(
            catchThrowable(() ->
                store.saveSquadMembership(
                    new SquadMembership(unsavedPlayer, ARSENAL, SEASON_2025.id(), null, null))),
            catchThrowable(() ->
                store.saveSquadMembership(
                    new SquadMembership(SAKA, unsaved, SEASON_2025.id(), null, null))),
            catchThrowable(() ->
                store.saveSquadMembership(
                    new SquadMembership(SAKA, ARSENAL, unsaved, null, null))));

    assertThat(
            List.of(
                thrown.stream().allMatch(RuntimeException.class::isInstance),
                store.squad(ARSENAL, SEASON_2025.id(), FIRST_PAGE).total(),
                store.squad(unsaved, SEASON_2025.id(), FIRST_PAGE).total(),
                store.squad(ARSENAL, unsaved, FIRST_PAGE).total()))
        .containsExactly(true, 0L, 0L, 0L);
  }

  @Test
  void atomicallyKeepsNoPlayerNorSquadMembershipWhenTheChangesThrow() {
    CatalogStore store = withPremierLeagueSeason();

    var _ = catchThrowable(() -> store.atomically(() -> savePlayerInSquadThenFail(store)));

    assertThat(
            List.of(
                store.player(SAKA.id()),
                store.squad(ARSENAL, SEASON_2025.id(), FIRST_PAGE).total()))
        .containsExactly(Optional.empty(), 0L);
  }

  @Test
  void replacingTheSquadsOfMatchRemovesAndReturnsTheMembershipItNoLongerBrings() {
    CatalogStore store = withPlayers();
    SquadMembership saka = new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), 7, RIGHT_WING);
    SquadMembership rice = new SquadMembership(RICE, ARSENAL, SEASON_2025.id(), 41, null);
    store.replaceMatchSquads(dated(OPENING_MATCH), List.of(saka, rice));
    Player renamed = new Player(RICE.id(), "Declan Rice", LocalDate.parse("1999-01-14"), null);
    store.savePlayer(renamed, new ExternalReference(STATSBOMB, "1"));

    List<SquadMembership> removed = store.replaceMatchSquads(dated(OPENING_MATCH), List.of(saka));

    assertThat(
            List.of(
                removed,
                store.squad(ARSENAL, SEASON_2025.id(), FIRST_PAGE).items(),
                store.player(RICE.id())))
        .containsExactly(
            List.of(new SquadMembership(renamed, ARSENAL, SEASON_2025.id(), 41, null)),
            List.of(saka),
            Optional.of(renamed));
  }

  @Test
  void keepsAndReturnsTheMembershipAnotherMatchStillBrings() {
    CatalogStore store = withPlayers();
    SquadMembership saka = new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), 7, null);
    store.replaceMatchSquads(dated(OPENING_MATCH), List.of(saka));
    store.replaceMatchSquads(dated(SECOND_MATCH), List.of(saka));

    List<SquadMembership> keptByTheSecond = store.removeMatchSquads(OPENING_MATCH);
    List<SquadMembership> squadKept = store.squad(ARSENAL, SEASON_2025.id(), FIRST_PAGE).items();
    List<SquadMembership> removedByTheSecond = store.removeMatchSquads(SECOND_MATCH);

    assertThat(
            List.of(
                keptByTheSecond,
                squadKept,
                removedByTheSecond,
                store.squad(ARSENAL, SEASON_2025.id(), FIRST_PAGE).total()))
        .containsExactly(List.of(saka), List.of(saka), List.of(saka), 0L);
  }

  @Test
  void takesEachValueOfThePlayerAndOfTheMembershipFromTheMostRecentMatchThatGivesItInAnyOrder() {
    List<Map.Entry<DatedMatch, SquadMembership>> brought =
        List.of(
            Map.entry(
                new DatedMatch(OPENING_MATCH, AUGUST_16),
                new SquadMembership(
                    new Player(SAKA.id(), "B. Saka", LocalDate.parse("2001-09-06"), NIGERIA),
                    ARSENAL,
                    SEASON_2025.id(),
                    7,
                    RIGHT_WING)),
            Map.entry(
                new DatedMatch(LONGER_ID_MATCH, AUGUST_16),
                new SquadMembership(
                    new Player(SAKA.id(), BUKAYO_SAKA, null, ENGLAND),
                    ARSENAL,
                    SEASON_2025.id(),
                    null,
                    LEFT_WING)),
            Map.entry(
                new DatedMatch(NEXT_ROUND_MATCH, AUGUST_23),
                new SquadMembership(
                    new Player(SAKA.id(), SAKA_NAME, null, null),
                    ARSENAL,
                    SEASON_2025.id(),
                    87,
                    null)));
    List<Object> catalogInEachOrder = new ArrayList<>();

    for (List<Integer> order : orders(List.of(0, 1, 2))) {
      CatalogStore store = withPlayers();
      for (int index : order) {
        store.replaceMatchSquads(
            brought.get(index).getKey(), List.of(brought.get(index).getValue()));
      }
      catalogInEachOrder.add(store.squad(ARSENAL, SEASON_2025.id(), FIRST_PAGE).items());
    }

    Player expected = new Player(SAKA.id(), SAKA_NAME, LocalDate.parse("2001-09-06"), ENGLAND);
    assertThat(catalogInEachOrder)
        .hasSize(6)
        .containsOnly(
            List.of(new SquadMembership(expected, ARSENAL, SEASON_2025.id(), 87, LEFT_WING)));
  }

  private static List<List<Integer>> orders(List<Integer> items) {
    if (items.isEmpty()) {
      return List.of(List.of());
    }
    List<List<Integer>> orders = new ArrayList<>();
    for (Integer first : items) {
      List<Integer> rest = items.stream().filter(item -> !item.equals(first)).toList();
      for (List<Integer> order : orders(rest)) {
        List<Integer> whole = new ArrayList<>(List.of(first));
        whole.addAll(order);
        orders.add(whole);
      }
    }
    return orders;
  }

  @Test
  void givesThePlayerTheValuesOfTheNextMostRecentMatchOnceTheMostRecentNoLongerBringsHim() {
    CatalogStore store = withPlayers();
    Player older = new Player(SAKA.id(), "B. Saka", LocalDate.parse("2001-09-06"), NIGERIA);
    store.replaceMatchSquads(
        new DatedMatch(OPENING_MATCH, AUGUST_16),
        List.of(new SquadMembership(older, ARSENAL, SEASON_2025.id(), 7, null)));
    store.replaceMatchSquads(
        new DatedMatch(SECOND_MATCH, AUGUST_23),
        List.of(new SquadMembership(SAKA, CHELSEA, SEASON_2025.id(), 7, null)));

    List<SquadMembership> removed = store.removeMatchSquads(SECOND_MATCH);

    assertThat(List.of(removed, store.player(SAKA.id())))
        .containsExactly(
            List.of(new SquadMembership(older, CHELSEA, SEASON_2025.id(), 7, null)),
            Optional.of(older));
  }

  @Test
  void keepsWhatTheCatalogKnowsOfThePlayerWhenNoMatchThatBringsHimGivesIt() {
    CatalogStore store = withPlayers();

    store.replaceMatchSquads(
        dated(OPENING_MATCH),
        List.of(
            new SquadMembership(
                new Player(SAKA.id(), SAKA_NAME, null, null), ARSENAL, SEASON_2025.id(), 7, null)));

    assertThat(store.player(SAKA.id()))
        .contains(new Player(SAKA.id(), SAKA_NAME, SAKA.dateOfBirth(), SAKA.nationality()));
  }

  @Test
  void givesTheMembershipTheValuesOfTheNextMostRecentMatchOnceTheMostRecentNoLongerBringsIt() {
    CatalogStore store = withPlayers();
    store.replaceMatchSquads(
        new DatedMatch(OPENING_MATCH, AUGUST_16),
        List.of(new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), 7, RIGHT_WING)));
    store.replaceMatchSquads(
        new DatedMatch(SECOND_MATCH, AUGUST_23),
        List.of(
            new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), 11, null),
            new SquadMembership(RICE, ARSENAL, SEASON_2025.id(), 41, null)));

    store.replaceMatchSquads(
        new DatedMatch(SECOND_MATCH, AUGUST_23),
        List.of(new SquadMembership(RICE, ARSENAL, SEASON_2025.id(), 41, null)));

    assertThat(store.squad(ARSENAL, SEASON_2025.id(), FIRST_PAGE).items())
        .containsExactly(
            new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), 7, RIGHT_WING),
            new SquadMembership(RICE, ARSENAL, SEASON_2025.id(), 41, null));
  }

  @Test
  void keepsTheShirtNumberAndPositionSavedWhenNoMatchThatBringsTheMembershipGivesThem() {
    CatalogStore store = withPlayers();
    store.saveSquadMembership(new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), 7, RIGHT_WING));

    store.replaceMatchSquads(
        dated(OPENING_MATCH),
        List.of(new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), null, null)));

    assertThat(store.squad(ARSENAL, SEASON_2025.id(), FIRST_PAGE).items())
        .containsExactly(new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), 7, RIGHT_WING));
  }

  @Test
  void replacingTheSquadsOfMatchTakesTheShirtNumberAndPositionItGivesAndKeepsTheOtherTeams() {
    CatalogStore store = withPlayers();
    SquadMembership chelsea = new SquadMembership(RICE, CHELSEA, SEASON_2025.id(), 41, null);
    SquadMembership moved = new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), 11, LEFT_WING);
    store.replaceMatchSquads(
        dated(OPENING_MATCH),
        List.of(new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), 7, RIGHT_WING), chelsea));

    store.replaceMatchSquads(dated(OPENING_MATCH), List.of(moved, chelsea));

    assertThat(
            List.of(
                store.squad(ARSENAL, SEASON_2025.id(), FIRST_PAGE).items(),
                store.squad(CHELSEA, SEASON_2025.id(), FIRST_PAGE).items()))
        .containsExactly(List.of(moved), List.of(chelsea));
  }

  @Test
  void replacingTheSquadsOfMatchLeavesTheMembershipNoMatchBroughtAndThoseOfOtherMatches() {
    CatalogStore store = withPlayers();
    SquadMembership saved = new SquadMembership(JORGINHO, ARSENAL, SEASON_2025.id(), 20, null);
    SquadMembership brought = new SquadMembership(RICE, ARSENAL, SEASON_2025.id(), 41, null);
    store.saveSquadMembership(saved);
    store.replaceMatchSquads(dated(SECOND_MATCH), List.of(brought));

    List<SquadMembership> removed = store.removeMatchSquads(OPENING_MATCH);

    assertThat(List.of(removed, store.squad(ARSENAL, SEASON_2025.id(), FIRST_PAGE).items()))
        .containsExactly(List.of(), List.of(brought, saved));
  }

  @Test
  void atomicallyKeepsWhatTheMatchBroughtWhenTheChangesThrow() {
    CatalogStore store = withPlayers();
    SquadMembership saka = new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), 7, null);
    store.replaceMatchSquads(dated(OPENING_MATCH), List.of(saka));

    var _ = catchThrowable(() -> store.atomically(() -> takeOutTheOpeningMatchThenFail(store)));
    List<SquadMembership> squadAfterTheFailure =
        store.squad(ARSENAL, SEASON_2025.id(), FIRST_PAGE).items();

    assertThat(List.of(squadAfterTheFailure, store.removeMatchSquads(OPENING_MATCH)))
        .containsExactly(List.of(saka), List.of(saka));
  }

  @Test
  void rejectsTheSquadsOfMatchWithMembershipOfUnsavedPlayerAndKeepsWhatItBrought() {
    CatalogStore store = withPlayers();
    SquadMembership saka = new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), 7, null);
    store.replaceMatchSquads(dated(OPENING_MATCH), List.of(saka));
    Player unsaved =
        new Player(UUID.fromString("01900000-0000-7000-8000-0000000000ee"), "Unsaved", null, null);

    Throwable thrown =
        catchThrowable(() ->
            store.replaceMatchSquads(
                dated(OPENING_MATCH),
                List.of(new SquadMembership(unsaved, ARSENAL, SEASON_2025.id(), null, null))));

    assertThat(
            List.of(
                thrown instanceof RuntimeException,
                store.squad(ARSENAL, SEASON_2025.id(), FIRST_PAGE).items()))
        .containsExactly(true, List.of(saka));
  }

  private static String takeOutTheOpeningMatchThenFail(CatalogStore store) {
    store.removeMatchSquads(OPENING_MATCH);
    throw new IllegalArgumentException(CHANGES_FAILED);
  }

  private static String savePlayerInSquadThenFail(CatalogStore store) {
    store.savePlayer(SAKA, SAKA_REFERENCE);
    store.saveSquadMembership(new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), 7, null));
    throw new IllegalArgumentException(CHANGES_FAILED);
  }

  private CatalogStore withPlayers() {
    CatalogStore store = withPremierLeagueSeason();
    store.savePlayer(SAKA, SAKA_REFERENCE);
    store.savePlayer(RICE, new ExternalReference(STATSBOMB, "1"));
    store.savePlayer(JORGINHO, new ExternalReference(STATSBOMB, "3"));
    return store;
  }

  @Test
  void listsEachEntityReferencedInOneDataProviderWithWhetherAnotherDataProviderAlsoReferencesIt() {
    CatalogStore store = withPremierLeagueSeason();
    store.saveMatch(FINISHED_MATCH, FINISHED_MATCH_REFERENCE);
    store.saveMatch(FINISHED_MATCH, new ExternalReference(STATSBOMB, "3869685"));
    store.savePlayer(SAKA, SAKA_REFERENCE);

    assertThat(store.referencedIn(FOOTBALL_DATA))
        .containsExactlyInAnyOrder(
            new ReferencedEntity(Entity.COMPETITION, PREMIER_LEAGUE.id(), false),
            new ReferencedEntity(Entity.SEASON, SEASON_2025.id(), false),
            new ReferencedEntity(Entity.TEAM, ARSENAL, false),
            new ReferencedEntity(Entity.TEAM, CHELSEA, false),
            new ReferencedEntity(Entity.MATCH, FINISHED_MATCH.id(), true));
  }

  @Test
  void deletingMatchRemovesItWithItsReferences() {
    CatalogStore store = withPremierLeagueSeason();
    store.saveMatch(FINISHED_MATCH, FINISHED_MATCH_REFERENCE);

    boolean deleted = store.delete(Entity.MATCH, FINISHED_MATCH.id());

    assertThat(
            List.of(
                deleted,
                store.match(FINISHED_MATCH.id()),
                store.matchReferencedBy(FINISHED_MATCH_REFERENCE)))
        .containsExactly(true, Optional.empty(), Optional.empty());
  }

  @Test
  void deletingWhatIsNotSavedRemovesNothing() {
    CatalogStore store = withPremierLeague();

    assertThat(store.delete(Entity.MATCH, FINISHED_MATCH.id())).isFalse();
  }

  @Test
  void deletingTeamOrSeasonThatMatchRefersToRemovesNothing() {
    CatalogStore store = withPremierLeagueSeason();
    store.saveMatch(FINISHED_MATCH, FINISHED_MATCH_REFERENCE);

    assertThat(
            List.of(
                store.delete(Entity.TEAM, ARSENAL),
                store.delete(Entity.TEAM, CHELSEA),
                store.delete(Entity.SEASON, SEASON_2025.id()),
                store.team(ARSENAL).isPresent(),
                store.season(SEASON_2025.id()).isPresent()))
        .containsExactly(false, false, false, true, true);
  }

  @Test
  void deletingCompetitionWithSeasonRemovesNothing() {
    CatalogStore store = withPremierLeagueSeason();

    assertThat(
            List.of(
                store.delete(Entity.COMPETITION, PREMIER_LEAGUE.id()),
                store.competition(PREMIER_LEAGUE.id())))
        .containsExactly(false, Optional.of(PREMIER_LEAGUE));
  }

  @Test
  void deletingTeamRemovesItFromItsSeasonsAndSquads() {
    CatalogStore store = withPremierLeagueSeason();
    store.addTeamToSeason(SEASON_2025.id(), ARSENAL);
    store.savePlayer(SAKA, SAKA_REFERENCE);
    store.replaceMatchSquads(
        dated(OPENING_MATCH),
        List.of(new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), 7, null)));

    boolean deleted = store.delete(Entity.TEAM, ARSENAL);

    assertThat(
            List.of(
                deleted,
                store.team(ARSENAL),
                store.teamReferencedBy(ARSENAL_REFERENCE),
                store.teams(SEASON_2025.id(), FIRST_PAGE).total(),
                store.squadMembershipsOf(SAKA.id())))
        .containsExactly(true, Optional.empty(), Optional.empty(), 0L, List.of());
  }

  @Test
  void deletingSeasonRemovesItFromItsTeamsAndSquads() {
    CatalogStore store = withPremierLeagueSeason();
    store.addTeamToSeason(SEASON_2025.id(), ARSENAL);
    store.savePlayer(SAKA, SAKA_REFERENCE);
    store.replaceMatchSquads(
        dated(OPENING_MATCH),
        List.of(new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), 7, null)));

    boolean deleted = store.delete(Entity.SEASON, SEASON_2025.id());

    assertThat(
            List.of(
                deleted,
                store.season(SEASON_2025.id()),
                store.seasonReferencedBy(SEASON_2025_REFERENCE),
                store.seasonsOf(ARSENAL),
                store.squadMembershipsOf(SAKA.id())))
        .containsExactly(true, Optional.empty(), Optional.empty(), List.of(), List.of());
  }

  @Test
  void deletingCompetitionWithoutSeasonsRemovesItWithItsReferences() {
    CatalogStore store = withPremierLeague();

    boolean deleted = store.delete(Entity.COMPETITION, PREMIER_LEAGUE.id());

    assertThat(
            List.of(
                deleted,
                store.competitions(FIRST_PAGE).total(),
                store.competitionReferencedBy(PREMIER_LEAGUE_REFERENCE)))
        .containsExactly(true, 0L, Optional.empty());
  }

  @Test
  void deletingPlayerRemovesItWithItsSquadMemberships() {
    CatalogStore store = withPremierLeagueSeason();
    store.savePlayer(SAKA, SAKA_REFERENCE);
    store.replaceMatchSquads(
        dated(OPENING_MATCH),
        List.of(new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), 7, null)));

    boolean deleted = store.delete(Entity.PLAYER, SAKA.id());

    assertThat(
            List.of(
                deleted,
                store.player(SAKA.id()),
                store.playerReferencedBy(SAKA_REFERENCE),
                store.squad(ARSENAL, SEASON_2025.id(), FIRST_PAGE).total()))
        .containsExactly(true, Optional.empty(), Optional.empty(), 0L);
  }

  @Test
  void referenceOfIsTheReferenceTheEntityHasInTheDataProvider() {
    CatalogStore store = withPremierLeagueSeason();
    ExternalReference statsBomb = new ExternalReference(STATSBOMB, "3869685");
    store.saveMatch(FINISHED_MATCH, FINISHED_MATCH_REFERENCE);
    store.saveMatch(FINISHED_MATCH, statsBomb);

    assertThat(
            List.of(
                store.referenceOf(Entity.MATCH, FINISHED_MATCH.id(), STATSBOMB),
                store.referenceOf(Entity.MATCH, FINISHED_MATCH.id(), FOOTBALL_DATA),
                store.referenceOf(Entity.TEAM, FINISHED_MATCH.id(), STATSBOMB),
                store.referenceOf(Entity.MATCH, SCHEDULED_MATCH.id(), STATSBOMB)))
        .containsExactly(
            Optional.of(statsBomb),
            Optional.of(FINISHED_MATCH_REFERENCE),
            Optional.empty(),
            Optional.empty());
  }

  @Test
  void unlinkingRemovesOnlyTheReferenceOfThatDataProviderAndKeepsTheEntity() {
    CatalogStore store = withPremierLeagueSeason();
    ExternalReference statsBomb = new ExternalReference(STATSBOMB, "3869685");
    store.saveMatch(FINISHED_MATCH, FINISHED_MATCH_REFERENCE);
    store.saveMatch(FINISHED_MATCH, statsBomb);

    store.unlink(Entity.MATCH, FINISHED_MATCH.id(), FOOTBALL_DATA);

    assertThat(
            List.of(
                store.match(FINISHED_MATCH.id()),
                store.matchReferencedBy(FINISHED_MATCH_REFERENCE),
                store.matchReferencedBy(statsBomb)))
        .containsExactly(
            Optional.of(FINISHED_MATCH), Optional.empty(), Optional.of(FINISHED_MATCH));
  }

  @Test
  void listsEverySquadMembershipOfOnePlayerWithThePlayerAsSaved() {
    CatalogStore store = withPremierLeagueSeason();
    Player renamed = new Player(SAKA.id(), "Bukayo Ayoyinka Saka", null, null);
    store.savePlayer(SAKA, SAKA_REFERENCE);
    store.saveSquadMembership(new SquadMembership(SAKA, ARSENAL, SEASON_2025.id(), 7, null));
    store.saveSquadMembership(new SquadMembership(SAKA, CHELSEA, SEASON_2025.id(), null, null));
    store.savePlayer(RICE, new ExternalReference(STATSBOMB, "1"));
    store.saveSquadMembership(new SquadMembership(RICE, ARSENAL, SEASON_2025.id(), 41, null));
    store.savePlayer(renamed, SAKA_REFERENCE);

    assertThat(store.squadMembershipsOf(SAKA.id()))
        .containsExactlyInAnyOrder(
            new SquadMembership(renamed, ARSENAL, SEASON_2025.id(), 7, null),
            new SquadMembership(renamed, CHELSEA, SEASON_2025.id(), null, null));
  }

  private static DatedMatch dated(ExternalReference match) {
    return new DatedMatch(match, AUGUST_16);
  }
}
