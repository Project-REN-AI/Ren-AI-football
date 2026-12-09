// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.catchThrowable;

import ai.renai.scout.catalog.domain.CatalogStore;
import ai.renai.scout.catalog.domain.Competition;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.Match;
import ai.renai.scout.catalog.domain.MatchResult;
import ai.renai.scout.catalog.domain.MatchStatus;
import ai.renai.scout.catalog.domain.Page;
import ai.renai.scout.catalog.domain.PageRequest;
import ai.renai.scout.catalog.domain.Season;
import ai.renai.scout.catalog.domain.Team;
import ai.renai.scout.catalog.domain.TeamName;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Behaviour every {@link CatalogStore} keeps. A concrete subclass runs it against one
 * implementation by returning a new, empty store from {@link #newCatalogStore()}.
 */
public abstract class CatalogStoreContract {

  private static final Competition PREMIER_LEAGUE =
      new Competition(
          UUID.fromString("01900000-0000-7000-8000-000000000001"), "Premier League", "England");
  private static final Competition BUNDESLIGA =
      new Competition(
          UUID.fromString("01900000-0000-7000-8000-000000000002"), "Bundesliga", "Germany");
  private static final Competition PRIMEIRA_LIGA =
      new Competition(
          UUID.fromString("01900000-0000-7000-8000-000000000003"), "Primeira Liga", "Portugal");
  private static final String FOOTBALL_DATA = "football-data";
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
  private static final ExternalReference ARSENAL_REFERENCE =
      new ExternalReference(FOOTBALL_DATA, "57");
  private static final ExternalReference CHELSEA_REFERENCE =
      new ExternalReference(FOOTBALL_DATA, "61");
  private static final Instant FIRST_SYNC = Instant.parse("2025-07-01T03:00:00.123456Z");
  private static final Instant RENAMING_SYNC = Instant.parse("2025-10-01T03:00:00Z");
  private static final Team ARSENAL_TEAM =
      Team.named(UUID.fromString("01900000-0000-7000-8000-000000000031"), "Arsenal", FIRST_SYNC);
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

    assertThat(store.competitionReferencedBy(new ExternalReference("statsbomb", "2021"))).isEmpty();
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
    ExternalReference statsBomb = new ExternalReference("statsbomb", "2");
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
            store.saveCompetition(PREMIER_LEAGUE, new ExternalReference(FOOTBALL_DATA, "9999")));
  }

  @Test
  void keepsTheStoreUnchangedAfterRejectingSecondReferenceOfTheSameDataProvider() {
    CatalogStore store = newCatalogStore();
    Competition renamed = new Competition(PREMIER_LEAGUE.id(), "English Premier League", "UK");
    ExternalReference other = new ExternalReference(FOOTBALL_DATA, "9999");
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
    throw new IllegalArgumentException("the changes failed");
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
        .isThrownBy(
            () -> store.saveMatch(FINISHED_MATCH, new ExternalReference(FOOTBALL_DATA, "9999")));
  }

  private static String renameAndParticipateThenFail(CatalogStore store) {
    store.saveTeam(ARSENAL_TEAM.renamed(ARSENAL_FC, RENAMING_SYNC), ARSENAL_REFERENCE);
    store.saveParticipation(ARSENAL, SEASON_2025.id());
    throw new IllegalArgumentException("the changes failed");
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
                new TeamName("Arsenal", FIRST_SYNC, RENAMING_SYNC),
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
    store.saveParticipation(CHELSEA, SEASON_2025.id());
    store.saveParticipation(aston.id(), SEASON_2025.id());
    store.saveParticipation(ARSENAL, SEASON_2025.id());
    store.saveParticipation(ARSENAL, SEASON_2025.id());
    store.saveParticipation(CHELSEA, SEASON_2024.id());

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
    store.saveParticipation(ARSENAL, SEASON_2023.id());
    store.saveParticipation(ARSENAL, BUNDESLIGA_2025.id());
    store.saveParticipation(ARSENAL, SEASON_2025.id());
    store.saveParticipation(CHELSEA, SEASON_2024.id());

    assertThat(List.of(store.seasonsOf(ARSENAL), store.seasonsOf(CHELSEA)))
        .containsExactly(List.of(BUNDESLIGA_2025, SEASON_2025, SEASON_2023), List.of(SEASON_2024));
  }

  @Test
  void atomicallyKeepsNoTeamNorParticipationWhenTheChangesThrow() {
    CatalogStore store = withPremierLeagueSeason();

    var _ = catchThrowable(() -> store.atomically(() -> renameAndParticipateThenFail(store)));

    assertThat(List.of(store.team(ARSENAL), store.seasonsOf(ARSENAL)))
        .containsExactly(Optional.of(ARSENAL_TEAM), List.of());
  }
}
