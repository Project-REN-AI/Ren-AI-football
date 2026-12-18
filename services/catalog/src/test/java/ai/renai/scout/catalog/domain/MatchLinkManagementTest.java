// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import ai.renai.scout.catalog.support.FakeCatalogCache;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MatchLinkManagementTest {

  private static final String STATSBOMB = "statsbomb";
  private static final String FOOTBALL_DATA = "football-data";
  private static final String WC = "WC";
  private static final Instant NOW = Instant.parse("2026-12-18T10:00:00Z");
  private static final PageRequest FIRST_PAGE = new PageRequest(0, 50);
  private static final SourceEdition EDITION_2022 =
      new SourceEdition(reference("43"), reference("106"));
  private static final SourceEdition UNMAPPED = new SourceEdition(reference("43"), reference("51"));
  private static final ExternalReference FINAL = reference("3869685");
  private static final ExternalReference THIRD_PLACE = reference("3869684");
  private static final ProvidedSeason WORLD_CUP_2022 =
      new ProvidedSeason(
          new ExternalReference(FOOTBALL_DATA, "1382"),
          LocalDate.parse("2022-11-20"),
          LocalDate.parse("2022-12-18"));
  private static final RawMatch RAW_FINAL =
      new RawMatch(
          LocalDate.parse("2022-12-18"),
          Instant.parse("2022-12-18T15:00:00Z"),
          new ProvidedTeam(reference("779"), "Argentina"),
          new ProvidedTeam(reference("771"), "France"),
          WORLD_CUP_2022.startDate(),
          WORLD_CUP_2022.endDate(),
          List.of(),
          List.of());

  private final FakeClock clock = new FakeClock(NOW);
  private final FakeCatalogStore store = new FakeCatalogStore();
  private final FakeCatalogSyncStore syncs = new FakeCatalogSyncStore();
  private final FakeMatchLinkStore links = new FakeMatchLinkStore();
  private final FakeRawRecordSource source = new FakeRawRecordSource();
  private final FakeIdGenerator ids = new FakeIdGenerator();
  private final CatalogChangedHandler changes =
      new CatalogChangedHandler(new FakeCatalogCache(clock));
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
          Map.of(EDITION_2022, new MappedSeason(WC, 2022)),
          TeamAliases.none(),
          new FakePause(clock),
          Duration.ofSeconds(1));
  private final MatchLinkManagement management = new MatchLinkManagement(links, linking);

  @Test
  void listsOnlyTheLinksInForceInTheStateAskedFor() {
    syncWorldCup();
    source.keep(UNMAPPED, THIRD_PLACE, RAW_FINAL);
    source.keep(EDITION_2022, FINAL, RAW_FINAL);
    MatchLink unlinked = linking.link(batchOf(UNMAPPED, THIRD_PLACE));
    linking.link(batchOf(EDITION_2022, FINAL));

    assertThat(management.links(Optional.of(MatchLinkState.UNLINKED), FIRST_PAGE))
        .isEqualTo(new Page<>(List.of(unlinked), FIRST_PAGE, 1));
  }

  @Test
  void showsTheLinkInForceOfTheMatch() {
    source.keep(EDITION_2022, FINAL, RAW_FINAL);
    linking.link(batchOf(EDITION_2022, FINAL));
    clock.advance(Duration.ofMinutes(1));
    MatchLink latest = linking.link(batchOf(EDITION_2022, FINAL));

    assertThat(management.link(FINAL)).isEqualTo(latest);
  }

  @Test
  void matchWithoutLinkIsTheMatchLinkNotFoundError() {
    MatchLinkNotFoundError error =
        catchThrowableOfType(MatchLinkNotFoundError.class, () -> management.link(FINAL));

    assertThat(error.code()).isEqualTo(new ProblemCode("catalog.match-link-not-found"));
  }

  @Test
  void relinkingLinksTheMatchOnceTheCatalogHasItsCompetition() {
    source.keep(EDITION_2022, FINAL, RAW_FINAL);
    MatchLink unlinked = linking.link(batchOf(EDITION_2022, FINAL));
    syncWorldCup();
    clock.advance(Duration.ofMinutes(1));

    MatchLink relinked = management.relink(FINAL);

    assertThat(
            List.of(
                unlinked.state(),
                relinked.state(),
                relinked.batch(),
                relinked.linkedAt(),
                links.current(FINAL)))
        .containsExactly(
            MatchLinkState.UNLINKED,
            MatchLinkState.LINKED,
            batchOf(EDITION_2022, FINAL),
            NOW.plus(Duration.ofMinutes(1)),
            Optional.of(relinked));
  }

  @Test
  void relinkingReadsTheRawRecordsAsTheyAreNow() {
    syncWorldCup();
    source.breakDown(new RawRecordFailure("missing-field", "the match lacks kick_off"));
    MatchLink failed = linking.link(batchOf(EDITION_2022, FINAL));
    source.clear();
    source.keep(EDITION_2022, FINAL, RAW_FINAL);

    MatchLink relinked = management.relink(FINAL);

    assertThat(List.of(failed.state(), relinked.state()))
        .containsExactly(MatchLinkState.FAILED, MatchLinkState.LINKED);
  }

  @Test
  void relinkingMatchWithoutLinkIsTheMatchLinkNotFoundErrorAndLinksNothing() {
    source.keep(EDITION_2022, FINAL, RAW_FINAL);

    MatchLinkNotFoundError error =
        catchThrowableOfType(MatchLinkNotFoundError.class, () -> management.relink(FINAL));

    assertThat(List.of(error.code().value(), links.all()))
        .containsExactly("catalog.match-link-not-found", List.of());
  }

  private void syncWorldCup() {
    UUID worldCup =
        catalog
            .record(
                new ProvidedCompetition(
                    new ExternalReference(FOOTBALL_DATA, "2000"),
                    "FIFA World Cup",
                    "World",
                    List.of(WORLD_CUP_2022),
                    List.of(
                        new ProvidedMatch(
                            new ExternalReference(FOOTBALL_DATA, "1"),
                            WORLD_CUP_2022.reference(),
                            new ProvidedTeam(
                                new ExternalReference(FOOTBALL_DATA, "762"), "Argentina"),
                            new ProvidedTeam(new ExternalReference(FOOTBALL_DATA, "773"), "France"),
                            Instant.parse("2022-12-18T15:00:00Z"),
                            MatchStatus.FINISHED,
                            null))))
            .id();
    syncs.save(
        new CatalogSync(
            ids.next(),
            SyncTrigger.MANUAL,
            NOW,
            NOW,
            List.of(WC),
            List.of(CompetitionOutcome.synced(WC, worldCup))));
  }

  private static IngestionBatchIngested batchOf(SourceEdition edition, ExternalReference match) {
    return new IngestionBatchIngested(
        UUID.fromString("0c1d2e3f-4a5b-4c6d-8e7f-9a0b1c2d3e4f"),
        match,
        edition,
        new RawRecordVersion(
            UUID.fromString("3f8c1a4e-6b3d-5e7f-9a1b-3c5d7e9f1a2b"), BigInteger.ONE));
  }

  private static ExternalReference reference(String id) {
    return new ExternalReference(STATSBOMB, id);
  }
}
