// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import ai.renai.scout.catalog.domain.CatalogCache.Hit;
import ai.renai.scout.catalog.domain.CatalogCache.Miss;
import ai.renai.scout.catalog.domain.CatalogCache.Owner;
import ai.renai.scout.catalog.domain.CatalogChanged.Entity;
import ai.renai.scout.catalog.support.FakeCatalogCache;
import ai.renai.scout.catalog.support.FakeCatalogStore;
import ai.renai.scout.catalog.support.FakeCatalogSyncStore;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeIdGenerator;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CompetitionCatalogTest {

  private static final UUID FIRST_ID = UUID.fromString("01900000-0000-7000-8000-000000000001");
  private static final UUID SECOND_ID = UUID.fromString("01900000-0000-7000-8000-000000000002");
  private static final UUID THIRD_ID = UUID.fromString("01900000-0000-7000-8000-000000000003");
  private static final UUID FOURTH_ID = UUID.fromString("01900000-0000-7000-8000-000000000004");
  private static final UUID FIFTH_ID = UUID.fromString("01900000-0000-7000-8000-000000000005");
  private static final Instant FIRST_SYNC = Instant.parse("2025-07-01T03:00:00Z");
  private static final String FOOTBALL_DATA = "football-data";
  private static final String PREMIER_LEAGUE_NAME = "Premier League";
  private static final String ENGLAND = "England";
  private static final PageRequest FIRST_PAGE = new PageRequest(0, 50);
  private static final String READ = "/read";
  private static final String CACHED = "{}";
  private static final ProblemCode SEASON_NOT_FOUND = new ProblemCode("catalog.season-not-found");
  private static final ExternalReference PREMIER_LEAGUE =
      new ExternalReference(FOOTBALL_DATA, "2021");
  private static final ProvidedSeason SEASON_2025 =
      new ProvidedSeason(
          new ExternalReference(FOOTBALL_DATA, "2403"),
          LocalDate.parse("2025-08-15"),
          LocalDate.parse("2026-05-24"));
  private static final String ARSENAL_FC = "Arsenal FC";
  private static final ExternalReference ARSENAL_REFERENCE =
      new ExternalReference(FOOTBALL_DATA, "57");
  private static final ProvidedTeam ARSENAL = new ProvidedTeam(ARSENAL_REFERENCE, ARSENAL_FC);
  private static final ProvidedTeam CHELSEA =
      new ProvidedTeam(new ExternalReference(FOOTBALL_DATA, "61"), "Chelsea FC");
  private static final Instant KICK_OFF = Instant.parse("2025-08-17T15:30:00Z");
  private static final MatchResult TWO_ONE =
      new MatchResult(new MatchResult.Goals(2, 1), null, null);
  private static final ProvidedMatch FINISHED =
      new ProvidedMatch(
          new ExternalReference(FOOTBALL_DATA, "537785"),
          SEASON_2025.reference(),
          ARSENAL,
          CHELSEA,
          KICK_OFF,
          MatchStatus.FINISHED,
          TWO_ONE);

  private final FakeCatalogSyncStore syncs = new FakeCatalogSyncStore();
  private final FakeClock clock = new FakeClock(FIRST_SYNC);
  private final FakeCatalogStore store = new FakeCatalogStore();
  private final FakeCatalogCache cache = new FakeCatalogCache(clock);
  private final CompetitionCatalog catalog =
      new CompetitionCatalog(
          store, syncs, new FakeIdGenerator(), clock, new CatalogChangedHandler(cache));

  @Test
  void recordsNewCompetitionUnderTheNextId() {
    Competition recorded = catalog.record(premierLeague(PREMIER_LEAGUE_NAME, ENGLAND));

    assertThat(List.of(recorded, catalog.competition(FIRST_ID)))
        .containsOnly(new Competition(FIRST_ID, PREMIER_LEAGUE_NAME, ENGLAND));
  }

  @Test
  void recordingKnownReferenceAgainKeepsTheIdAndReplacesNameAndArea() {
    catalog.record(premierLeague(PREMIER_LEAGUE_NAME, ENGLAND));

    catalog.record(premierLeague("English Premier League", "United Kingdom"));

    assertThat(catalog.competitions(FIRST_PAGE))
        .isEqualTo(
            new Page<>(
                List.of(new Competition(FIRST_ID, "English Premier League", "United Kingdom")),
                FIRST_PAGE,
                1));
  }

  @Test
  void recordsEachUnknownReferenceUnderItsOwnId() {
    catalog.record(premierLeague(PREMIER_LEAGUE_NAME, ENGLAND));

    Competition bundesliga = catalog.record(bundesliga());

    assertThat(bundesliga.id()).isEqualTo(SECOND_ID);
  }

  @Test
  void listsTheCompetitionsOnePageAtTime() {
    catalog.record(premierLeague(PREMIER_LEAGUE_NAME, ENGLAND));
    catalog.record(bundesliga());

    assertThat(catalog.competitions(new PageRequest(1, 1)))
        .isEqualTo(
            new Page<>(
                List.of(new Competition(FIRST_ID, PREMIER_LEAGUE_NAME, ENGLAND)),
                new PageRequest(1, 1),
                2));
  }

  @Test
  void recordsTheSeasonsAndMatchesOfTheCompetitionUnderTheNextIds() {
    catalog.record(withSeasonAndMatches(FINISHED));

    assertThat(
            List.of(
                catalog.seasons(FIRST_ID, FIRST_PAGE).items(),
                catalog.matches(SECOND_ID, FIRST_PAGE).items()))
        .containsExactly(
            List.of(
                new Season(SECOND_ID, FIRST_ID, SEASON_2025.startDate(), SEASON_2025.endDate())),
            List.of(
                new Match(
                    FIFTH_ID,
                    SECOND_ID,
                    THIRD_ID,
                    FOURTH_ID,
                    KICK_OFF,
                    MatchStatus.FINISHED,
                    TWO_ONE)));
  }

  @Test
  void recordingTheSameMatchAgainKeepsItsIdAndReplacesWhatChanged() {
    ProvidedMatch scheduled =
        new ProvidedMatch(
            FINISHED.reference(),
            SEASON_2025.reference(),
            ARSENAL,
            CHELSEA,
            KICK_OFF.minusSeconds(3_600),
            MatchStatus.SCHEDULED,
            null);
    catalog.record(withSeasonAndMatches(scheduled));

    catalog.record(withSeasonAndMatches(FINISHED));

    assertThat(catalog.match(FIFTH_ID))
        .isEqualTo(
            new Match(
                FIFTH_ID, SECOND_ID, THIRD_ID, FOURTH_ID, KICK_OFF, MatchStatus.FINISHED, TWO_ONE));
  }

  @Test
  void recordsEachTeamOnceWithItsNameSinceTheSyncAndAsPlayingInTheSeasonOfItsMatches() {
    catalog.record(withSeasonAndMatches(FINISHED, chelseaAgainstArsenalNamed(ARSENAL.name())));

    assertThat(
            List.of(
                catalog.teams(SECOND_ID, FIRST_PAGE),
                catalog.seasonsOf(THIRD_ID),
                catalog.seasonsOf(FOURTH_ID)))
        .containsExactly(
            new Page<>(
                List.of(
                    Team.named(THIRD_ID, ARSENAL_FC, FIRST_SYNC),
                    Team.named(FOURTH_ID, "Chelsea FC", FIRST_SYNC)),
                FIRST_PAGE,
                2),
            List.of(catalog.season(SECOND_ID)),
            List.of(catalog.season(SECOND_ID)));
  }

  @Test
  void syncThatSeesAnotherNameEndsTheCurrentOneAtTheSyncAndStartsTheNewOne() {
    catalog.record(withSeasonAndMatches(FINISHED));
    clock.advance(Duration.ofDays(92));

    catalog.record(withSeasonAndMatches(chelseaAgainstArsenalNamed("Arsenal")));

    Instant renamingSync = FIRST_SYNC.plus(Duration.ofDays(92));
    assertThat(catalog.team(THIRD_ID).names())
        .containsExactly(
            new TeamName(ARSENAL_FC, FIRST_SYNC, renamingSync),
            new TeamName("Arsenal", renamingSync, null));
  }

  @Test
  void syncThatSeesTheCurrentNameAgainKeepsTheTeamAsItWas() {
    catalog.record(withSeasonAndMatches(FINISHED));
    clock.advance(Duration.ofDays(92));

    catalog.record(withSeasonAndMatches(FINISHED));

    assertThat(catalog.team(THIRD_ID)).isEqualTo(Team.named(THIRD_ID, ARSENAL_FC, FIRST_SYNC));
  }

  private static ProvidedMatch chelseaAgainstArsenalNamed(String nameOfArsenal) {
    return new ProvidedMatch(
        new ExternalReference(FOOTBALL_DATA, "537786"),
        SEASON_2025.reference(),
        CHELSEA,
        new ProvidedTeam(ARSENAL_REFERENCE, nameOfArsenal),
        KICK_OFF.plus(Duration.ofDays(7)),
        MatchStatus.SCHEDULED,
        null);
  }

  @Test
  void keepsTheMatchesTheDataProviderNoLongerSends() {
    catalog.record(withSeasonAndMatches(FINISHED));

    catalog.record(withSeasonAndMatches());

    assertThat(catalog.matches(SECOND_ID, FIRST_PAGE).total()).isEqualTo(1);
  }

  @Test
  void recordsNothingOfTheCompetitionWhenOneOfItsMatchesIsOfAnUnknownSeason() {
    ProvidedMatch ofUnknownSeason =
        new ProvidedMatch(
            new ExternalReference(FOOTBALL_DATA, "1"),
            new ExternalReference(FOOTBALL_DATA, "9999"),
            ARSENAL,
            CHELSEA,
            KICK_OFF,
            MatchStatus.SCHEDULED,
            null);

    Throwable rejected =
        catchThrowable(() -> catalog.record(withSeasonAndMatches(FINISHED, ofUnknownSeason)));

    assertThat(List.of(rejected.getClass(), catalog.competitions(FIRST_PAGE).total()))
        .containsExactly(IllegalArgumentException.class, 0L);
  }

  @Test
  void seasonIsUpdatedWhenTheLastFinishedSyncThatSyncedItsCompetitionEnded() {
    catalog.record(withSeasonAndMatches());
    Instant finishedAt = Instant.parse("2026-01-01T04:18:30Z");
    syncs.save(
        new CatalogSync(
            FOURTH_ID,
            SyncTrigger.SCHEDULED,
            finishedAt.minusSeconds(90),
            finishedAt,
            List.of("PL"),
            List.of(
                new CompetitionOutcome("PL", CompetitionOutcome.Status.SYNCED, null, FIRST_ID))));

    assertThat(catalog.updatedAt(catalog.season(SECOND_ID).competition())).contains(finishedAt);
  }

  @Test
  void seasonOfCompetitionNoSyncHasSyncedHasNoUpdate() {
    catalog.record(withSeasonAndMatches());

    assertThat(catalog.updatedAt(catalog.season(SECOND_ID).competition()))
        .isEqualTo(Optional.empty());
  }

  @Test
  void competitionWithUnknownIdIsTheCompetitionNotFoundError() {
    CompetitionNotFoundError error =
        catchThrowableOfType(CompetitionNotFoundError.class, () -> catalog.competition(SECOND_ID));

    assertThat(error)
        .returns(new ProblemCode("catalog.competition-not-found"), DomainError::code)
        .returns(
            "No competition has the id 01900000-0000-7000-8000-000000000002.", DomainError::detail);
  }

  @Test
  void seasonsOfUnknownCompetitionAreTheCompetitionNotFoundError() {
    assertThat(
            catchThrowableOfType(
                    CompetitionNotFoundError.class, () -> catalog.seasons(FIRST_ID, FIRST_PAGE))
                .code())
        .isEqualTo(new ProblemCode("catalog.competition-not-found"));
  }

  @Test
  void seasonWithUnknownIdIsTheSeasonNotFoundError() {
    SeasonNotFoundError error =
        catchThrowableOfType(SeasonNotFoundError.class, () -> catalog.season(SECOND_ID));

    assertThat(error)
        .returns(SEASON_NOT_FOUND, DomainError::code)
        .returns("No season has the id 01900000-0000-7000-8000-000000000002.", DomainError::detail);
  }

  @Test
  void matchesOfUnknownSeasonAreTheSeasonNotFoundError() {
    assertThat(
            catchThrowableOfType(
                    SeasonNotFoundError.class, () -> catalog.matches(FIRST_ID, FIRST_PAGE))
                .code())
        .isEqualTo(SEASON_NOT_FOUND);
  }

  @Test
  void matchWithUnknownIdIsTheMatchNotFoundError() {
    MatchNotFoundError error =
        catchThrowableOfType(MatchNotFoundError.class, () -> catalog.match(THIRD_ID));

    assertThat(error)
        .returns(new ProblemCode("catalog.match-not-found"), DomainError::code)
        .returns("No match has the id 01900000-0000-7000-8000-000000000003.", DomainError::detail);
  }

  @Test
  void teamWithUnknownIdIsTheTeamNotFoundError() {
    TeamNotFoundError error =
        catchThrowableOfType(TeamNotFoundError.class, () -> catalog.team(THIRD_ID));

    assertThat(error)
        .returns(new ProblemCode("catalog.team-not-found"), DomainError::code)
        .returns("No team has the id 01900000-0000-7000-8000-000000000003.", DomainError::detail);
  }

  @Test
  void seasonsOfUnknownTeamAreTheTeamNotFoundError() {
    assertThat(
            catchThrowableOfType(TeamNotFoundError.class, () -> catalog.seasonsOf(THIRD_ID)).code())
        .isEqualTo(new ProblemCode("catalog.team-not-found"));
  }

  @Test
  void teamsOfUnknownSeasonAreTheSeasonNotFoundError() {
    assertThat(
            catchThrowableOfType(
                    SeasonNotFoundError.class, () -> catalog.teams(FIRST_ID, FIRST_PAGE))
                .code())
        .isEqualTo(SEASON_NOT_FOUND);
  }

  @Test
  void findsThePlayerWithId() {
    Player saka = new Player(FIFTH_ID, "Bukayo Saka", LocalDate.parse("2001-09-05"), "England");
    store.savePlayer(saka, new ExternalReference("statsbomb", "3468"));

    assertThat(catalog.player(FIFTH_ID)).isEqualTo(saka);
  }

  @Test
  void playerWithUnknownIdIsThePlayerNotFoundError() {
    PlayerNotFoundError error =
        catchThrowableOfType(PlayerNotFoundError.class, () -> catalog.player(FIFTH_ID));

    assertThat(error)
        .returns(new ProblemCode("catalog.player-not-found"), DomainError::code)
        .returns("No player has the id 01900000-0000-7000-8000-000000000005.", DomainError::detail);
  }

  @Test
  void listsTheSquadOfTheTeamInTheSeason() {
    catalog.record(withSeasonAndMatches(FINISHED));
    Player saka = new Player(FIFTH_ID, "Bukayo Saka", null, null);
    store.savePlayer(saka, new ExternalReference("statsbomb", "3468"));
    SquadMembership membership = new SquadMembership(saka, THIRD_ID, SECOND_ID, 7, "Right Wing");
    store.saveSquadMembership(membership);

    assertThat(catalog.squad(THIRD_ID, SECOND_ID, FIRST_PAGE))
        .isEqualTo(new Page<>(List.of(membership), FIRST_PAGE, 1));
  }

  @Test
  void squadOfUnknownTeamIsTheTeamNotFoundError() {
    catalog.record(withSeasonAndMatches(FINISHED));

    assertThat(
            catchThrowableOfType(
                    TeamNotFoundError.class, () -> catalog.squad(FIFTH_ID, SECOND_ID, FIRST_PAGE))
                .code())
        .isEqualTo(new ProblemCode("catalog.team-not-found"));
  }

  @Test
  void squadInUnknownSeasonIsTheSeasonNotFoundError() {
    catalog.record(withSeasonAndMatches(FINISHED));

    assertThat(
            catchThrowableOfType(
                    SeasonNotFoundError.class, () -> catalog.squad(THIRD_ID, FIFTH_ID, FIRST_PAGE))
                .code())
        .isEqualTo(SEASON_NOT_FOUND);
  }

  @Test
  void listsTheSquadsOfThePlayer() {
    catalog.record(withSeasonAndMatches(FINISHED));
    Player saka = new Player(FIFTH_ID, "Bukayo Saka", null, null);
    store.savePlayer(saka, new ExternalReference("statsbomb", "3468"));
    store.saveSquadMembership(new SquadMembership(saka, THIRD_ID, SECOND_ID, 7, "Right Wing"));

    assertThat(catalog.playerSquads(FIFTH_ID, FIRST_PAGE))
        .isEqualTo(
            new Page<>(
                List.of(
                    new PlayerSquadMembership(
                        THIRD_ID, ARSENAL_FC, catalog.season(SECOND_ID), 7, "Right Wing")),
                FIRST_PAGE,
                1));
  }

  @Test
  void squadsOfUnknownPlayerAreThePlayerNotFoundError() {
    assertThat(
            catchThrowableOfType(
                    PlayerNotFoundError.class, () -> catalog.playerSquads(FIFTH_ID, FIRST_PAGE))
                .code())
        .isEqualTo(new ProblemCode("catalog.player-not-found"));
  }

  @Test
  void recordEvictsTheCachedReadsOfWhatItRecordedAndOfTheListingOfCompetitions() {
    catalog.record(withSeasonAndMatches(FINISHED));
    List<Owner> recorded =
        List.of(
            Owner.competitions(),
            Owner.of(Entity.COMPETITION, FIRST_ID),
            Owner.of(Entity.SEASON, SECOND_ID),
            Owner.of(Entity.TEAM, THIRD_ID),
            Owner.of(Entity.TEAM, FOURTH_ID),
            Owner.of(Entity.MATCH, FIFTH_ID));
    recorded.forEach(this::cacheReadOf);

    catalog.record(withSeasonAndMatches(FINISHED));

    assertThat(recorded).allMatch(owner -> cache.lookup(owner, READ) instanceof Miss);
  }

  @Test
  void renamedTeamEvictsTheReadsOfItsSeasonsAndMatchesInEveryCompetition() {
    catalog.record(withSeasonAndMatches(FINISHED));
    ExternalReference season = new ExternalReference(FOOTBALL_DATA, "2441");
    Competition championsLeague =
        catalog.record(
            new ProvidedCompetition(
                new ExternalReference(FOOTBALL_DATA, "2001"),
                "UEFA Champions League",
                "Europe",
                List.of(
                    new ProvidedSeason(
                        season, LocalDate.parse("2025-09-16"), LocalDate.parse("2026-05-30"))),
                List.of(
                    new ProvidedMatch(
                        new ExternalReference(FOOTBALL_DATA, "551001"),
                        season,
                        ARSENAL,
                        new ProvidedTeam(new ExternalReference(FOOTBALL_DATA, "5"), "FC Bayern"),
                        Instant.parse("2025-10-01T19:00:00Z"),
                        MatchStatus.SCHEDULED,
                        null))));
    UUID championsLeagueSeason =
        catalog.seasons(championsLeague.id(), FIRST_PAGE).items().getFirst().id();
    List<Owner> showTheName =
        List.of(
            Owner.of(Entity.SEASON, championsLeagueSeason),
            Owner.of(
                Entity.MATCH,
                catalog.matches(championsLeagueSeason, FIRST_PAGE).items().getFirst().id()));
    showTheName.forEach(this::cacheReadOf);
    clock.advance(Duration.ofHours(1));

    catalog.record(
        new ProvidedCompetition(
            PREMIER_LEAGUE,
            PREMIER_LEAGUE_NAME,
            ENGLAND,
            List.of(SEASON_2025),
            List.of(
                new ProvidedMatch(
                    FINISHED.reference(),
                    SEASON_2025.reference(),
                    new ProvidedTeam(ARSENAL_REFERENCE, "Arsenal"),
                    CHELSEA,
                    KICK_OFF,
                    MatchStatus.FINISHED,
                    TWO_ONE))));

    assertThat(showTheName).allMatch(owner -> cache.lookup(owner, READ) instanceof Miss);
  }

  @Test
  void recordKeepsTheCachedReadsOfOtherCompetitions() {
    Owner bundesliga = Owner.of(Entity.COMPETITION, FIRST_ID);
    catalog.record(bundesliga());
    cacheReadOf(bundesliga);

    catalog.record(withSeasonAndMatches(FINISHED));

    assertThat(cache.lookup(bundesliga, READ)).isEqualTo(new Hit(CACHED));
  }

  @Test
  void recordThatRecordsNothingEvictsNothing() {
    cacheReadOf(Owner.competitions());
    ProvidedMatch ofUnknownSeason =
        new ProvidedMatch(
            new ExternalReference(FOOTBALL_DATA, "1"),
            new ExternalReference(FOOTBALL_DATA, "9999"),
            ARSENAL,
            CHELSEA,
            KICK_OFF,
            MatchStatus.SCHEDULED,
            null);

    var _ = catchThrowable(() -> catalog.record(withSeasonAndMatches(ofUnknownSeason)));

    assertThat(cache.lookup(Owner.competitions(), READ)).isEqualTo(new Hit(CACHED));
  }

  @Test
  void changeOfUpdatedAtEvictsTheCachedReadsOfTheCompetitionAndOfEachOfItsSeasons() {
    catalog.record(withSeasonAndMatches());
    catalog.record(
        new ProvidedCompetition(
            PREMIER_LEAGUE,
            PREMIER_LEAGUE_NAME,
            ENGLAND,
            List.of(
                new ProvidedSeason(
                    new ExternalReference(FOOTBALL_DATA, "2287"),
                    LocalDate.parse("2024-08-16"),
                    LocalDate.parse("2025-05-25"))),
            List.of()));
    List<Owner> updated =
        List.of(
            Owner.of(Entity.COMPETITION, FIRST_ID),
            Owner.of(Entity.SEASON, SECOND_ID),
            Owner.of(Entity.SEASON, THIRD_ID));
    updated.forEach(this::cacheReadOf);

    catalog.updatedAtChanged(FIRST_ID);

    assertThat(updated).allMatch(owner -> cache.lookup(owner, READ) instanceof Miss);
  }

  private void cacheReadOf(Owner owner) {
    cache.fill((Miss) cache.lookup(owner, READ), CACHED);
  }

  private static ProvidedCompetition premierLeague(String name, String area) {
    return new ProvidedCompetition(PREMIER_LEAGUE, name, area, List.of(), List.of());
  }

  private static ProvidedCompetition bundesliga() {
    return new ProvidedCompetition(
        new ExternalReference(FOOTBALL_DATA, "2002"),
        "Bundesliga",
        "Germany",
        List.of(),
        List.of());
  }

  private static ProvidedCompetition withSeasonAndMatches(ProvidedMatch... matches) {
    return new ProvidedCompetition(
        PREMIER_LEAGUE, PREMIER_LEAGUE_NAME, ENGLAND, List.of(SEASON_2025), List.of(matches));
  }
}
