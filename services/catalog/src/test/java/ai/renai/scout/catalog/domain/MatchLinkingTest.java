// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.domain.CatalogCache.Hit;
import ai.renai.scout.catalog.domain.CatalogCache.Miss;
import ai.renai.scout.catalog.domain.CatalogCache.Owner;
import ai.renai.scout.catalog.domain.CatalogChanged.Entity;
import ai.renai.scout.catalog.support.FakeCatalogCache;
import ai.renai.scout.catalog.support.FakeCatalogLock;
import ai.renai.scout.catalog.support.FakeCatalogStore;
import ai.renai.scout.catalog.support.FakeCatalogSyncStore;
import ai.renai.scout.catalog.support.FakeClock;
import ai.renai.scout.catalog.support.FakeIdGenerator;
import ai.renai.scout.catalog.support.FakeMatchLinkStore;
import ai.renai.scout.catalog.support.FakePause;
import ai.renai.scout.catalog.support.FakeRawRecordSource;
import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

class MatchLinkingTest {

  private static final String FOOTBALL_DATA = "football-data";
  private static final String STATSBOMB_PROVIDER = "statsbomb";
  private static final String WC = "WC";
  private static final String ARGENTINA = "Argentina";
  private static final String FRANCE = "France";
  private static final String CROATIA = "Croatia";
  private static final String CACHED_READ = "/seasons/matches";
  private static final String RIGHT_WING = "Right Wing";
  private static final String LIONEL_MESSI = "Lionel Messi";
  private static final PageRequest ALL = new PageRequest(0, 200);
  private static final Instant NOW = Instant.parse("2026-12-18T10:00:00Z");
  private static final Duration INITIAL_BACKOFF = Duration.ofSeconds(1);
  private static final UUID BATCH_ID = UUID.fromString("0c1d2e3f-4a5b-4c6d-8e7f-9a0b1c2d3e4f");
  private static final RawRecordVersion LINEUPS =
      new RawRecordVersion(UUID.fromString("3f8c1a4e-6b3d-5e7f-9a1b-3c5d7e9f1a2b"), BigInteger.ONE);
  private static final ExternalReference WORLD_CUP_REFERENCE =
      new ExternalReference(FOOTBALL_DATA, "2000");
  private static final ProvidedSeason WORLD_CUP_2022 =
      new ProvidedSeason(
          new ExternalReference(FOOTBALL_DATA, "1382"),
          LocalDate.parse("2022-11-20"),
          LocalDate.parse("2022-12-18"));
  private static final Instant FINAL_KICK_OFF = Instant.parse("2022-12-18T15:00:00Z");
  private static final LocalDate FINAL_2018_DATE = LocalDate.parse("2018-07-15");
  private static final Instant FINAL_2018_KICK_OFF = Instant.parse("2018-07-15T15:00:00Z");
  private static final SourceEdition EDITION_2022 = edition("106");
  private static final SourceEdition EDITION_2018 = edition("3");
  private static final ExternalReference FINAL = statsBombReference("3869685");
  private static final ExternalReference THIRD_PLACE = statsBombReference("3869684");
  private static final ExternalReference FINAL_2018 = statsBombReference("8658");
  private static final ProvidedTeam SB_ARGENTINA =
      new ProvidedTeam(statsBombReference("779"), ARGENTINA);
  private static final ProvidedTeam SB_FRANCE = new ProvidedTeam(statsBombReference("771"), FRANCE);
  private static final ProvidedTeam SB_CROATIA =
      new ProvidedTeam(statsBombReference("785"), CROATIA);
  private static final ProvidedTeam SB_MOROCCO =
      new ProvidedTeam(statsBombReference("788"), "Morocco");
  private static final RawMatch RAW_FINAL =
      rawMatch(WORLD_CUP_2022.endDate(), "2022-12-18T16:00:00Z", SB_ARGENTINA, SB_FRANCE);
  private static final RawMatch RAW_THIRD_PLACE =
      rawMatch(LocalDate.parse("2022-12-17"), "2022-12-17T15:00:00Z", SB_CROATIA, SB_MOROCCO);
  private static final ProvidedPlayer SB_MESSI =
      new ProvidedPlayer(
          statsBombReference("5503"), "Lionel Andrés Messi Cuccittini", null, ARGENTINA);
  private static final ProvidedPlayer SB_MBAPPE =
      new ProvidedPlayer(statsBombReference("3009"), "Kylian Mbappé Lottin", null, null);
  private static final ProvidedPlayer SB_GRIEZMANN =
      new ProvidedPlayer(statsBombReference("5487"), "Antoine Griezmann", null, FRANCE);
  private static final RawMatch RAW_FINAL_WITH_SQUADS =
      withSquads(
          RAW_FINAL,
          List.of(member(SB_MESSI, 10, RIGHT_WING)),
          List.of(member(SB_MBAPPE, null, null), member(SB_GRIEZMANN, 7, "Left Center Midfield")));

  private final FakeClock clock = new FakeClock(NOW);
  private final FakeCatalogStore store = new FakeCatalogStore();
  private final FakeCatalogSyncStore syncs = new FakeCatalogSyncStore();
  private final FakeMatchLinkStore links = new FakeMatchLinkStore();
  private final FakeRawRecordSource source = new FakeRawRecordSource();
  private final FakeIdGenerator ids = new FakeIdGenerator();
  private final FakePause pause = new FakePause(clock);
  private final RawRecordFailure unreachable =
      new RawRecordFailure("unreachable", "the ingestion did not answer");
  private final FakeCatalogCache cache = new FakeCatalogCache(clock);
  private final CatalogChangedHandler changes = new CatalogChangedHandler(cache);
  private final CompetitionCatalog catalog =
      new CompetitionCatalog(store, syncs, ids, clock, changes);
  private final MatchLinking linking =
      new MatchLinking(
          store,
          syncs,
          links,
          source,
          ids,
          clock,
          changes,
          Map.of(
              EDITION_2022, new MappedSeason(WC, 2022),
              EDITION_2018, new MappedSeason(WC, 2018)),
          pause,
          INITIAL_BACKOFF);

  @Test
  void linksTheMatchTheCatalogHasInsteadOfCreatingAnother() {
    UUID worldCup = syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF));
    source.keep(EDITION_2022, FINAL, RAW_FINAL);

    MatchLink link = linking.link(batchOf(EDITION_2022, FINAL));

    Season season = onlySeason(worldCup, 2022);
    Match match = onlyMatch(season);
    assertThat(
            List.of(
                link,
                links.current(FINAL),
                store.matchReferencedBy(FINAL).map(Match::id),
                store.teamReferencedBy(SB_ARGENTINA.reference()).map(Team::id),
                store.seasonReferencedBy(EDITION_2022.seasonReference()).map(Season::id)))
        .containsExactly(
            new MatchLink(
                link.id(),
                batchOf(EDITION_2022, FINAL),
                MatchLinkState.LINKED,
                null,
                List.of(
                    new LinkedEntity(Entity.SEASON, season.id()),
                    new LinkedEntity(Entity.TEAM, match.homeTeam()),
                    new LinkedEntity(Entity.TEAM, match.awayTeam()),
                    new LinkedEntity(Entity.MATCH, match.id())),
                List.of(),
                NOW),
            Optional.of(link),
            Optional.of(match.id()),
            Optional.of(match.homeTeam()),
            Optional.of(season.id()));
  }

  @Test
  void pairsTheMatchWhoseInstantFallsOnItsLocalDateSomewhere() {
    UUID worldCup =
        syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, Instant.parse("2022-12-19T01:00:00Z")));
    source.keep(EDITION_2022, FINAL, RAW_FINAL);

    MatchLink link = linking.link(batchOf(EDITION_2022, FINAL));

    assertThat(List.of(link.state(), matchesOf(onlySeason(worldCup, 2022)).size()))
        .containsExactly(MatchLinkState.LINKED, 1);
  }

  @Test
  void createsTheMatchOfDateTooFarFromTheOneTheCatalogHas() {
    UUID worldCup =
        syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, Instant.parse("2022-12-20T15:00:00Z")));
    source.keep(EDITION_2022, FINAL, RAW_FINAL);

    MatchLink link = linking.link(batchOf(EDITION_2022, FINAL));

    assertThat(List.of(link.state(), matchesOf(onlySeason(worldCup, 2022)).size()))
        .containsExactly(MatchLinkState.CREATED, 2);
  }

  @Test
  void pairsTeamsByTheirNameWithoutCaseAccentsNorClubSuffixes() {
    UUID worldCup =
        syncWorldCup(fdMatch("1", "Atlético Madrid", "Paris Saint-Germain FC", FINAL_KICK_OFF));
    source.keep(
        EDITION_2022,
        FINAL,
        rawMatch(
            WORLD_CUP_2022.endDate(),
            "2022-12-18T16:00:00Z",
            new ProvidedTeam(statsBombReference("212"), "ATLETICO MADRID"),
            new ProvidedTeam(statsBombReference("231"), "Paris Saint Germain")));

    MatchLink link = linking.link(batchOf(EDITION_2022, FINAL));

    assertThat(List.of(link.state(), teamNames(onlySeason(worldCup, 2022))))
        .containsExactly(
            MatchLinkState.LINKED, List.of("Atlético Madrid", "Paris Saint-Germain FC"));
  }

  @Test
  void createsTheHistoricalMatchWithItsSeasonAndTeamsOnlyWithTheStatsBombReference() {
    UUID worldCup = syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF));
    LocalDate opening = LocalDate.parse("2018-06-14");
    source.keep(
        EDITION_2018,
        FINAL_2018,
        new RawMatch(
            FINAL_2018_DATE,
            FINAL_2018_KICK_OFF,
            SB_FRANCE,
            SB_CROATIA,
            opening,
            FINAL_2018_DATE,
            List.of(),
            List.of()));

    MatchLink link = linking.link(batchOf(EDITION_2018, FINAL_2018));

    Season season = onlySeason(worldCup, 2018);
    Match match = onlyMatch(season);
    assertThat(
            List.of(
                link.state(),
                link.created(),
                List.of(season.startDate(), season.endDate()),
                match,
                teamNames(season),
                List.of(
                    store.referenceOf(Entity.SEASON, season.id(), FOOTBALL_DATA),
                    store.referenceOf(Entity.TEAM, match.homeTeam(), FOOTBALL_DATA),
                    store.referenceOf(Entity.MATCH, match.id(), FOOTBALL_DATA))))
        .containsExactly(
            MatchLinkState.CREATED,
            List.of(
                new LinkedEntity(Entity.SEASON, season.id()),
                new LinkedEntity(Entity.TEAM, match.homeTeam()),
                new LinkedEntity(Entity.TEAM, match.awayTeam()),
                new LinkedEntity(Entity.MATCH, match.id())),
            List.of(opening, FINAL_2018_DATE),
            new Match(
                match.id(),
                season.id(),
                match.homeTeam(),
                match.awayTeam(),
                FINAL_2018_KICK_OFF,
                MatchStatus.FINISHED,
                null),
            List.of(CROATIA, FRANCE),
            List.of(Optional.empty(), Optional.empty(), Optional.empty()));
  }

  @Test
  void createsTheTeamsTheLinkedSeasonLacksAndAddsThemToIt() {
    UUID worldCup = syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF));
    source.keep(EDITION_2022, THIRD_PLACE, RAW_THIRD_PLACE);

    MatchLink link = linking.link(batchOf(EDITION_2022, THIRD_PLACE));

    Season season = onlySeason(worldCup, 2022);
    assertThat(List.of(link.state(), link.linked(), teamNames(season), matchesOf(season).size()))
        .containsExactly(
            MatchLinkState.CREATED,
            List.of(new LinkedEntity(Entity.SEASON, season.id())),
            List.of(ARGENTINA, CROATIA, FRANCE, "Morocco"),
            2);
  }

  @Test
  void linkingTheSameBatchTwiceLeavesTheSameCatalog() {
    UUID worldCup = syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF));
    source.keep(EDITION_2022, THIRD_PLACE, RAW_THIRD_PLACE);
    MatchLink first = linking.link(batchOf(EDITION_2022, THIRD_PLACE));
    List<Object> before = snapshot(worldCup);

    MatchLink second = linking.link(batchOf(EDITION_2022, THIRD_PLACE));

    assertThat(
            List.of(
                snapshot(worldCup),
                first.state(),
                second.state(),
                second.created(),
                links.current(THIRD_PLACE)))
        .containsExactly(
            before, MatchLinkState.CREATED, MatchLinkState.LINKED, List.of(), Optional.of(second));
  }

  @Test
  void createsTheSeasonOfEachEditionEvenWhenTheFileOfTheEditionBeforeStartsInItsYear() {
    final UUID worldCup = syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF));
    SourceEdition edition2003 = edition("44");
    SourceEdition edition2004 = edition("37");
    MatchLinking consecutive =
        new MatchLinking(
            store,
            syncs,
            links,
            source,
            ids,
            clock,
            changes,
            Map.of(
                edition2003, new MappedSeason(WC, 2003),
                edition2004, new MappedSeason(WC, 2004)),
            pause,
            INITIAL_BACKOFF);
    ExternalReference final2004 = statsBombReference("18236");
    ExternalReference final2005 = statsBombReference("18237");
    LocalDate final2004Date = LocalDate.parse("2004-05-26");
    LocalDate final2005Date = LocalDate.parse("2005-05-25");
    source.keep(
        edition2003,
        final2004,
        new RawMatch(
            final2004Date,
            Instant.parse("2004-05-26T18:45:00Z"),
            SB_FRANCE,
            SB_CROATIA,
            final2004Date,
            final2004Date,
            List.of(),
            List.of()));
    source.keep(
        edition2004,
        final2005,
        new RawMatch(
            final2005Date,
            Instant.parse("2005-05-25T18:45:00Z"),
            SB_ARGENTINA,
            SB_MOROCCO,
            final2005Date,
            final2005Date,
            List.of(),
            List.of()));

    consecutive.link(batchOf(edition2003, final2004));
    MatchLink second = consecutive.link(batchOf(edition2004, final2005));

    Season season2004 = onlySeason(worldCup, 2004);
    Season season2005 = onlySeason(worldCup, 2005);
    assertThat(
            List.of(
                second.state(),
                store.seasonReferencedBy(edition2003.seasonReference()),
                store.seasonReferencedBy(edition2004.seasonReference()),
                matchesOf(season2004).size(),
                matchesOf(season2005).size()))
        .containsExactly(
            MatchLinkState.CREATED, Optional.of(season2004), Optional.of(season2005), 1, 1);
  }

  @Test
  void pairsByNameTheTeamThatAnotherEditionCreatedWithTheSameReference() {
    final UUID worldCup = syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF));
    source.keep(
        EDITION_2018,
        FINAL_2018,
        new RawMatch(
            FINAL_2018_DATE,
            FINAL_2018_KICK_OFF,
            SB_FRANCE,
            SB_CROATIA,
            FINAL_2018_DATE,
            FINAL_2018_DATE,
            List.of(),
            List.of()));
    linking.link(batchOf(EDITION_2018, FINAL_2018));
    source.keep(EDITION_2022, FINAL, RAW_FINAL);

    MatchLink link = linking.link(batchOf(EDITION_2022, FINAL));

    Season season = onlySeason(worldCup, 2022);
    assertThat(List.of(link.state(), matchesOf(season).size(), teamNames(season)))
        .containsExactly(MatchLinkState.LINKED, 1, List.of(ARGENTINA, FRANCE));
  }

  @Test
  void leavesTheCatalogAsItWasAndRecordsUnlinkedForAnEditionOutsideTheMap() {
    UUID worldCup = syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF));
    SourceEdition unmapped = edition("51");
    source.keep(unmapped, FINAL, RAW_FINAL);
    List<Object> before = snapshot(worldCup);

    MatchLink link = linking.link(batchOf(unmapped, FINAL));

    assertThat(unlinked(link, worldCup)).containsExactly("edition-not-mapped", true, before);
  }

  @Test
  void recordsUnlinkedWhenNoCatalogSyncBroughtTheMappedCompetition() {
    source.keep(EDITION_2022, FINAL, RAW_FINAL);

    MatchLink link = linking.link(batchOf(EDITION_2022, FINAL));

    assertThat(
            List.of(link.state(), code(link), links.current(FINAL), store.matchReferencedBy(FINAL)))
        .containsExactly(
            MatchLinkState.UNLINKED,
            "competition-not-in-catalog",
            Optional.of(link),
            Optional.empty());
  }

  @Test
  void neitherCreatesNorLinksWhenTwoTeamsOfTheSeasonHaveTheName() {
    UUID worldCup =
        syncWorldCup(
            fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF),
            fdMatch("2", "France FC", "Chile", Instant.parse("2022-12-01T15:00:00Z")));
    source.keep(EDITION_2022, FINAL, RAW_FINAL);
    List<Object> before = snapshot(worldCup);

    MatchLink link = linking.link(batchOf(EDITION_2022, FINAL));

    assertThat(unlinked(link, worldCup)).containsExactly("ambiguous-team", true, before);
  }

  @Test
  void neitherCreatesNorLinksWhenTwoMatchesCouldBeTheOne() {
    UUID worldCup =
        syncWorldCup(
            fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF),
            fdMatch("2", ARGENTINA, FRANCE, Instant.parse("2022-12-18T20:00:00Z")));
    source.keep(EDITION_2022, FINAL, RAW_FINAL);
    List<Object> before = snapshot(worldCup);

    MatchLink link = linking.link(batchOf(EDITION_2022, FINAL));

    assertThat(unlinked(link, worldCup)).containsExactly("ambiguous-match", true, before);
  }

  @Test
  void neitherCreatesNorLinksWhenTwoSeasonsStartInTheMappedYear() {
    UUID worldCup =
        sync(
            List.of(
                WORLD_CUP_2022,
                new ProvidedSeason(
                    new ExternalReference(FOOTBALL_DATA, "1383"),
                    LocalDate.parse("2022-06-01"),
                    LocalDate.parse("2022-07-01"))),
            List.of(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF)));
    source.keep(EDITION_2022, FINAL, RAW_FINAL);
    List<Object> before = snapshot(worldCup);

    MatchLink link = linking.link(batchOf(EDITION_2022, FINAL));

    assertThat(unlinked(link, worldCup)).containsExactly("ambiguous-season", true, before);
  }

  @Test
  void readsTheRawRecordsAgainAfterBackingOffAndLinksTheMatchOnceTheyAnswer() {
    syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF));
    source.keep(EDITION_2022, FINAL, RAW_FINAL);
    source.failNext(2, unreachable);

    MatchLink link = linking.link(batchOf(EDITION_2022, FINAL));

    assertThat(List.of(link.state(), link.linkedAt(), links.current(FINAL)))
        .containsExactly(MatchLinkState.LINKED, NOW.plusSeconds(1 + 2), Optional.of(link));
  }

  @Test
  void recordsFailedAfterTheThirdFailedReadAndLinksTheNextBatch() {
    syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF));
    source.keep(EDITION_2022, THIRD_PLACE, RAW_THIRD_PLACE);
    source.failNext(3, unreachable);

    MatchLink failed = linking.link(batchOf(EDITION_2022, FINAL));
    MatchLink next = linking.link(batchOf(EDITION_2022, THIRD_PLACE));

    assertThat(
            List.of(
                failed.state(),
                String.valueOf(failed.reason()),
                failed.linkedAt(),
                next.state(),
                links.current(FINAL),
                links.current(THIRD_PLACE)))
        .containsExactly(
            MatchLinkState.FAILED,
            "unreachable: the ingestion did not answer",
            NOW.plusSeconds(1 + 2),
            MatchLinkState.CREATED,
            Optional.of(failed),
            Optional.of(next));
  }

  @Test
  void recordsFailedWithoutReadingAgainWhenInterruptedWhileBackingOff() {
    UUID worldCup = syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF));
    source.keep(EDITION_2022, FINAL, RAW_FINAL);
    source.failNext(1, unreachable);
    List<Object> before = snapshot(worldCup);
    Thread.currentThread().interrupt();

    MatchLink link = linking.link(batchOf(EDITION_2022, FINAL));

    assertThat(
            List.of(
                Thread.interrupted(),
                link.state(),
                code(link),
                link.linkedAt(),
                links.current(FINAL),
                snapshot(worldCup)))
        .containsExactly(
            true, MatchLinkState.FAILED, "interrupted", NOW, Optional.of(link), before);
  }

  @Test
  void recordsFailedWithTheReasonWhenTheRawRecordsCannotDescribeTheMatch() {
    UUID worldCup = syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF));
    source.breakDown(
        new RawRecordFailure("missing-field", "a match of the matches file lacks kick_off"));
    List<Object> before = snapshot(worldCup);

    MatchLink link = linking.link(batchOf(EDITION_2022, FINAL));

    assertThat(List.of(link, links.current(FINAL), snapshot(worldCup)))
        .containsExactly(
            new MatchLink(
                link.id(),
                batchOf(EDITION_2022, FINAL),
                MatchLinkState.FAILED,
                "missing-field: a match of the matches file lacks kick_off",
                List.of(),
                List.of(),
                NOW.plusSeconds(1 + 2)),
            Optional.of(link),
            before);
  }

  @Test
  void linksWhileCatalogSyncHoldsTheCatalogLock() {
    final UUID worldCup = syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF));
    FakeCatalogLock lock = new FakeCatalogLock(clock);
    UUID sync = UUID.fromString("01900000-0000-7000-8000-0000000000f1");
    lock.acquire(sync);
    source.keep(EDITION_2022, THIRD_PLACE, RAW_THIRD_PLACE);

    MatchLink link = linking.link(batchOf(EDITION_2022, THIRD_PLACE));

    assertThat(
            List.of(link.state(), matchesOf(onlySeason(worldCup, 2022)).size(), lock.renew(sync)))
        .containsExactly(MatchLinkState.CREATED, 2, true);
  }

  @Test
  void evictsTheCachedReadsOfWhatItChangedOnceTheLinkIsCommitted() {
    UUID worldCup = syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF));
    Owner season = Owner.of(Entity.SEASON, onlySeason(worldCup, 2022).id());
    cache.fill((Miss) cache.lookup(season, CACHED_READ), "[]");
    boolean cachedBefore = cache.lookup(season, CACHED_READ) instanceof Hit;
    source.keep(EDITION_2022, THIRD_PLACE, RAW_THIRD_PLACE);

    linking.link(batchOf(EDITION_2022, THIRD_PLACE));

    assertThat(List.of(cachedBefore, cache.lookup(season, CACHED_READ) instanceof Miss))
        .containsExactly(true, true);
  }

  @Test
  void createsEachPlayerOfTheSquadsWithItsStatsBombReferenceAndItsSquadMembership() {
    UUID worldCup = syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF));
    source.keep(EDITION_2022, FINAL, RAW_FINAL_WITH_SQUADS);

    MatchLink link = linking.link(batchOf(EDITION_2022, FINAL));

    Season season = onlySeason(worldCup, 2022);
    Match match = onlyMatch(season);
    Player messi = player(SB_MESSI);
    Player mbappe = player(SB_MBAPPE);
    Player griezmann = player(SB_GRIEZMANN);
    assertThat(
            List.of(
                link.state(),
                link.created(),
                List.of(messi, mbappe),
                store.squad(match.homeTeam(), season.id(), ALL).items(),
                store.squad(match.awayTeam(), season.id(), ALL).items(),
                store.playerSquads(messi.id(), ALL).items()))
        .containsExactly(
            MatchLinkState.LINKED,
            List.of(
                new LinkedEntity(Entity.PLAYER, messi.id()),
                new LinkedEntity(Entity.PLAYER, mbappe.id()),
                new LinkedEntity(Entity.PLAYER, griezmann.id())),
            List.of(
                new Player(messi.id(), SB_MESSI.name(), null, ARGENTINA),
                new Player(mbappe.id(), SB_MBAPPE.name(), null, null)),
            List.of(new SquadMembership(messi, match.homeTeam(), season.id(), 10, RIGHT_WING)),
            List.of(
                new SquadMembership(
                    griezmann, match.awayTeam(), season.id(), 7, "Left Center Midfield"),
                new SquadMembership(mbappe, match.awayTeam(), season.id(), null, null)),
            List.of(
                new PlayerSquadMembership(match.homeTeam(), ARGENTINA, season, 10, RIGHT_WING)));
  }

  @Test
  void keepsOnePlayerOfTheSamePlayerInTwoMatchesWithBothSquadMemberships() {
    syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF));
    source.keep(
        EDITION_2018,
        FINAL_2018,
        new RawMatch(
            FINAL_2018_DATE,
            FINAL_2018_KICK_OFF,
            SB_FRANCE,
            SB_CROATIA,
            FINAL_2018_DATE,
            FINAL_2018_DATE,
            List.of(member(SB_GRIEZMANN, 7, "Center Forward")),
            List.of()));
    source.keep(EDITION_2022, FINAL, RAW_FINAL_WITH_SQUADS);
    MatchLink first = linking.link(batchOf(EDITION_2018, FINAL_2018));

    MatchLink second = linking.link(batchOf(EDITION_2022, FINAL));

    Player griezmann = player(SB_GRIEZMANN);
    LinkedEntity entity = new LinkedEntity(Entity.PLAYER, griezmann.id());
    assertThat(
            List.of(
                first.created().contains(entity),
                second.linked().contains(entity),
                second.created().contains(entity),
                store.referencedIn(STATSBOMB_PROVIDER).stream()
                    .filter(referenced -> referenced.entity() == Entity.PLAYER)
                    .count(),
                store.playerSquads(griezmann.id(), ALL).items().stream()
                    .map(membership ->
                        membership.season().startDate().getYear() + " " + membership.position())
                    .toList()))
        .containsExactly(
            true, true, false, 3L, List.of("2022 Left Center Midfield", "2018 Center Forward"));
  }

  @Test
  void listsPlayerThatAppearsTwiceInTheBatchOnce() {
    syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF));
    source.keep(
        EDITION_2022,
        FINAL,
        withSquads(
            RAW_FINAL,
            List.of(member(SB_MESSI, 10, RIGHT_WING), member(SB_MESSI, 19, RIGHT_WING)),
            List.of()));

    MatchLink link = linking.link(batchOf(EDITION_2022, FINAL));

    Player messi = player(SB_MESSI);
    assertThat(
            List.of(
                link.created(),
                store.playerSquads(messi.id(), ALL).items().stream()
                    .map(PlayerSquadMembership::shirtNumber)
                    .toList()))
        .containsExactly(List.of(new LinkedEntity(Entity.PLAYER, messi.id())), List.of(19));
  }

  @Test
  void linkingTheSameBatchWithSquadsTwiceLeavesTheSamePlayersAndSquads() {
    UUID worldCup = syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF));
    source.keep(EDITION_2022, FINAL, RAW_FINAL_WITH_SQUADS);
    MatchLink first = linking.link(batchOf(EDITION_2022, FINAL));
    List<Object> before = squadSnapshot(worldCup);

    MatchLink second = linking.link(batchOf(EDITION_2022, FINAL));

    assertThat(List.of(squadSnapshot(worldCup), second.created(), second.linked().subList(4, 7)))
        .containsExactly(before, List.of(), first.created());
  }

  @Test
  void updatesTheNameOfThePlayerTheCatalogHasAndKeepsWhatTheSourceOmits() {
    syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF));
    UUID known = ids.next();
    LocalDate born = LocalDate.parse("1987-06-24");
    store.savePlayer(new Player(known, "Leo Messi", born, ARGENTINA), SB_MESSI.reference());
    ProvidedPlayer omitting = new ProvidedPlayer(SB_MESSI.reference(), LIONEL_MESSI, null, null);
    source.keep(
        EDITION_2022, FINAL, withSquads(RAW_FINAL, List.of(member(omitting, 10, null)), List.of()));

    MatchLink link = linking.link(batchOf(EDITION_2022, FINAL));

    assertThat(
            List.of(
                store.playerReferencedBy(SB_MESSI.reference()),
                link.linked().getLast(),
                link.created()))
        .containsExactly(
            Optional.of(new Player(known, LIONEL_MESSI, born, ARGENTINA)),
            new LinkedEntity(Entity.PLAYER, known),
            List.of());
  }

  @Test
  void replacesWhatTheCatalogKnowsOfThePlayerWithWhatTheSourceGives() {
    syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF));
    UUID known = ids.next();
    store.savePlayer(
        new Player(known, "Leo Messi", LocalDate.parse("1987-06-25"), "Spain"),
        SB_MESSI.reference());
    ProvidedPlayer giving =
        new ProvidedPlayer(
            SB_MESSI.reference(), LIONEL_MESSI, LocalDate.parse("1987-06-24"), ARGENTINA);
    source.keep(
        EDITION_2022, FINAL, withSquads(RAW_FINAL, List.of(member(giving, 10, null)), List.of()));

    linking.link(batchOf(EDITION_2022, FINAL));

    assertThat(store.playerReferencedBy(SB_MESSI.reference()))
        .contains(new Player(known, LIONEL_MESSI, LocalDate.parse("1987-06-24"), ARGENTINA));
  }

  @Test
  void evictsTheCachedReadsOfThePlayersOfTheSquadsOnceTheLinkIsCommitted() {
    syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF));
    UUID known = ids.next();
    store.savePlayer(new Player(known, "Leo Messi", null, null), SB_MESSI.reference());
    Owner player = Owner.of(Entity.PLAYER, known);
    cache.fill((Miss) cache.lookup(player, CACHED_READ), "{}");
    boolean cachedBefore = cache.lookup(player, CACHED_READ) instanceof Hit;
    source.keep(EDITION_2022, FINAL, RAW_FINAL_WITH_SQUADS);

    linking.link(batchOf(EDITION_2022, FINAL));

    assertThat(List.of(cachedBefore, cache.lookup(player, CACHED_READ) instanceof Miss))
        .containsExactly(true, true);
  }

  @Test
  void createsNoPlayerWhenTheMatchIsNotLinked() {
    UUID worldCup = syncWorldCup(fdMatch("1", ARGENTINA, FRANCE, FINAL_KICK_OFF));
    SourceEdition unmapped = edition("51");
    source.keep(unmapped, FINAL, RAW_FINAL_WITH_SQUADS);
    List<Object> before = squadSnapshot(worldCup);

    MatchLink link = linking.link(batchOf(unmapped, FINAL));

    assertThat(
            List.of(
                link.state(),
                store.playerReferencedBy(SB_MESSI.reference()),
                squadSnapshot(worldCup)))
        .containsExactly(MatchLinkState.UNLINKED, Optional.empty(), before);
  }

  private List<Object> unlinked(MatchLink link, UUID competition) {
    return List.of(
        code(link),
        link.state() == MatchLinkState.UNLINKED
            && link.linked().isEmpty()
            && link.created().isEmpty()
            && links.current(link.match()).equals(Optional.of(link)),
        snapshot(competition));
  }

  private static String code(MatchLink link) {
    String reason = String.valueOf(link.reason());
    return reason.substring(0, Math.max(reason.indexOf(": "), 0));
  }

  private UUID syncWorldCup(ProvidedMatch... matches) {
    return sync(List.of(WORLD_CUP_2022), List.of(matches));
  }

  private UUID sync(List<ProvidedSeason> seasons, List<ProvidedMatch> matches) {
    UUID worldCup =
        catalog
            .record(
                new ProvidedCompetition(
                    WORLD_CUP_REFERENCE, "FIFA World Cup", "World", seasons, matches))
            .id();
    syncs.save(
        new CatalogSync(
            ids.next(),
            SyncTrigger.MANUAL,
            NOW,
            NOW,
            List.of(WC),
            List.of(CompetitionOutcome.synced(WC, worldCup))));
    return worldCup;
  }

  private Season onlySeason(UUID competition, int year) {
    return only(
        store.seasons(competition, ALL).items().stream()
            .filter(season -> season.startDate().getYear() == year)
            .toList());
  }

  private Match onlyMatch(Season season) {
    return only(matchesOf(season));
  }

  private static <T> T only(List<T> items) {
    return items.stream()
        .reduce((first, second) -> {
          throw new IllegalStateException("expected one item, got " + items);
        })
        .orElseThrow();
  }

  private List<Match> matchesOf(Season season) {
    return store.matches(season.id(), ALL).items();
  }

  private List<String> teamNames(Season season) {
    return store.teams(season.id(), ALL).items().stream()
        .map(team -> team.currentName().name())
        .sorted()
        .toList();
  }

  private Player player(ProvidedPlayer provided) {
    return store.playerReferencedBy(provided.reference()).orElseThrow();
  }

  private List<Object> squadSnapshot(UUID competition) {
    List<Object> snapshot = snapshot(competition);
    for (Season season : store.seasons(competition, ALL).items()) {
      for (Team team : store.teams(season.id(), ALL).items()) {
        snapshot.add(store.squad(team.id(), season.id(), ALL));
      }
    }
    for (ReferencedEntity referenced : store.referencedIn(STATSBOMB_PROVIDER)) {
      if (referenced.entity() == Entity.PLAYER) {
        snapshot.add(store.player(referenced.id()));
        snapshot.add(store.playerSquads(referenced.id(), ALL));
      }
    }
    return snapshot;
  }

  private List<Object> snapshot(UUID competition) {
    List<Object> snapshot = new ArrayList<>();
    for (Season season : store.seasons(competition, ALL).items()) {
      snapshot.add(season);
      snapshot.add(store.teams(season.id(), ALL).items());
      snapshot.add(store.matches(season.id(), ALL).items());
    }
    snapshot.add(store.referencedIn(STATSBOMB_PROVIDER));
    return snapshot;
  }

  private static ProvidedMatch fdMatch(String id, String home, String away, Instant startsAt) {
    return new ProvidedMatch(
        new ExternalReference(FOOTBALL_DATA, id),
        WORLD_CUP_2022.reference(),
        new ProvidedTeam(new ExternalReference(FOOTBALL_DATA, home), home),
        new ProvidedTeam(new ExternalReference(FOOTBALL_DATA, away), away),
        startsAt,
        MatchStatus.FINISHED,
        null);
  }

  private static RawMatch rawMatch(
      LocalDate date, String startsAt, ProvidedTeam home, ProvidedTeam away) {
    return new RawMatch(
        date,
        Instant.parse(startsAt),
        home,
        away,
        WORLD_CUP_2022.startDate(),
        WORLD_CUP_2022.endDate(),
        List.of(),
        List.of());
  }

  private static RawMatch withSquads(
      RawMatch match,
      List<ProvidedSquadMembership> homeSquad,
      List<ProvidedSquadMembership> awaySquad) {
    return new RawMatch(
        match.date(),
        match.startsAt(),
        match.homeTeam(),
        match.awayTeam(),
        match.seasonStart(),
        match.seasonEnd(),
        homeSquad,
        awaySquad);
  }

  private static ProvidedSquadMembership member(
      ProvidedPlayer player, @Nullable Integer shirtNumber, @Nullable String position) {
    return new ProvidedSquadMembership(player, shirtNumber, position);
  }

  private static IngestionBatchIngested batchOf(SourceEdition edition, ExternalReference match) {
    return new IngestionBatchIngested(BATCH_ID, match, edition, LINEUPS);
  }

  private static SourceEdition edition(String season) {
    return new SourceEdition(statsBombReference("43"), statsBombReference(season));
  }

  private static ExternalReference statsBombReference(String id) {
    return new ExternalReference(STATSBOMB_PROVIDER, id);
  }
}
