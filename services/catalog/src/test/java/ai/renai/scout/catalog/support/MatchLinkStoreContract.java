// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.domain.CatalogChanged;
import ai.renai.scout.catalog.domain.EntityReference;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.IngestionBatchIngested;
import ai.renai.scout.catalog.domain.LinkedEntity;
import ai.renai.scout.catalog.domain.LinkedTeams;
import ai.renai.scout.catalog.domain.MatchLink;
import ai.renai.scout.catalog.domain.MatchLinkState;
import ai.renai.scout.catalog.domain.MatchLinkStore;
import ai.renai.scout.catalog.domain.Page;
import ai.renai.scout.catalog.domain.PageRequest;
import ai.renai.scout.catalog.domain.RawRecordVersion;
import ai.renai.scout.catalog.domain.SourceEdition;
import java.math.BigInteger;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Behaviour every {@link MatchLinkStore} keeps. A concrete subclass runs it against one
 * implementation by returning a new, empty store from {@link #newMatchLinkStore()}.
 */
public abstract class MatchLinkStoreContract {

  private static final UUID FIRST_ID = UUID.fromString("01900000-0000-7000-8000-000000000001");
  private static final UUID SECOND_ID = UUID.fromString("01900000-0000-7000-8000-000000000002");
  private static final UUID THIRD_ID = UUID.fromString("01900000-0000-7000-8000-0000000000a3");
  private static final UUID FOURTH_ID = UUID.fromString("01900000-0000-7000-8000-0000000000a4");
  private static final UUID CATALOG_MATCH = UUID.fromString("01900000-0000-7000-8000-0000000000b3");
  private static final UUID BATCH = UUID.fromString("0c1d2e3f-4a5b-4c6d-8e7f-9a0b1c2d3e4f");
  private static final String STATSBOMB = "statsbomb";
  private static final SourceEdition WORLD_CUP_2022 =
      new SourceEdition(
          new ExternalReference(STATSBOMB, "43"), new ExternalReference(STATSBOMB, "106"));
  private static final ExternalReference FINAL = new ExternalReference(STATSBOMB, "3869685");
  private static final ExternalReference THIRD_PLACE = new ExternalReference(STATSBOMB, "3869684");
  private static final ExternalReference SEMI_FINAL = new ExternalReference(STATSBOMB, "3869519");
  private static final PageRequest FIRST_PAGE = new PageRequest(0, 50);
  private static final Instant LINKED_AT = Instant.parse("2026-12-18T10:15:30.123456Z");
  private static final MatchLink CREATED =
      new MatchLink(
          FIRST_ID,
          new IngestionBatchIngested(
              UUID.fromString("0c1d2e3f-4a5b-4c6d-8e7f-9a0b1c2d3e50"),
              FINAL,
              new SourceEdition(
                  new ExternalReference(STATSBOMB, "55"), new ExternalReference(STATSBOMB, "282")),
              new RawRecordVersion(
                  UUID.fromString("3f8c1a4e-6b3d-5e7f-9a1b-3c5d7e9f1a2b"),
                  new BigInteger("18446744073709551617"))),
          MatchLinkState.CREATED,
          null,
          teams(),
          List.of(
              new LinkedEntity(
                  CatalogChanged.Entity.SEASON,
                  UUID.fromString("01900000-0000-7000-8000-0000000000b1"))),
          List.of(
              new LinkedEntity(
                  CatalogChanged.Entity.TEAM,
                  UUID.fromString("01900000-0000-7000-8000-0000000000b2")),
              new LinkedEntity(CatalogChanged.Entity.MATCH, CATALOG_MATCH)),
          LINKED_AT);

  /** Returns a store that no test has saved into yet. */
  protected abstract MatchLinkStore newMatchLinkStore();

  @Test
  void matchWithoutLinksHasNoneInForce() {
    assertThat(newMatchLinkStore().current(FINAL)).isEmpty();
  }

  @Test
  void keepsTheLinkWithWhatItLinkedAndCreated() {
    MatchLinkStore store = newMatchLinkStore();

    store.save(CREATED);

    assertThat(store.current(FINAL)).contains(CREATED);
  }

  @Test
  void theLinkInForceIsTheOneLinkedLast() {
    MatchLinkStore store = newMatchLinkStore();
    MatchLink relinked =
        link(SECOND_ID, FINAL, MatchLinkState.LINKED, null, LINKED_AT.plusSeconds(60));
    store.save(relinked);
    store.save(CREATED);

    assertThat(store.current(FINAL)).contains(relinked);
  }

  @Test
  void amongLinksOfTheSameInstantTheGreatestIdIsInForce() {
    MatchLinkStore store = newMatchLinkStore();
    MatchLink greater = link(THIRD_ID, FINAL, MatchLinkState.LINKED, null, LINKED_AT);
    store.save(greater);
    store.save(link(SECOND_ID, FINAL, MatchLinkState.LINKED, null, LINKED_AT));

    assertThat(store.current(FINAL)).contains(greater);
  }

  @Test
  void keepsTheReasonOfFailedLinkApartFromTheLinksOfOtherMatches() {
    MatchLinkStore store = newMatchLinkStore();
    MatchLink failed =
        link(
            SECOND_ID,
            THIRD_PLACE,
            MatchLinkState.FAILED,
            "missing-field: a match of the matches file lacks kick_off",
            LINKED_AT.plusSeconds(60));
    store.save(CREATED);
    store.save(failed);

    assertThat(List.of(store.current(FINAL), store.current(THIRD_PLACE)))
        .containsExactly(Optional.of(CREATED), Optional.of(failed));
  }

  @Test
  void savingTheSameLinkAgainReplacesIt() {
    MatchLinkStore store = newMatchLinkStore();
    MatchLink unlinked =
        link(
            FIRST_ID,
            FINAL,
            MatchLinkState.UNLINKED,
            "ambiguous-team: 2 teams of the season are named Argentina",
            LINKED_AT);
    store.save(CREATED);

    store.save(unlinked);

    assertThat(store.current(FINAL)).contains(unlinked);
  }

  @Test
  void theLinkOfMatchOfTheCatalogIsTheResolvedOneLinkedLastUnderAnyIdOfTheDataProvider() {
    MatchLinkStore store = newMatchLinkStore();
    MatchLink underAnotherId = linkedTo(THIRD_ID, THIRD_PLACE, LINKED_AT.plusSeconds(60));
    store.save(CREATED);
    store.save(underAnotherId);
    store.save(linkedTo(SECOND_ID, SEMI_FINAL, LINKED_AT.plusSeconds(120)));
    store.save(
        link(
            FOURTH_ID,
            SEMI_FINAL,
            MatchLinkState.FAILED,
            "unreachable: the ingestion did not answer",
            LINKED_AT.plusSeconds(180)));

    assertThat(
            List.of(
                store.currentOf(CATALOG_MATCH, STATSBOMB),
                store.currentOf(CATALOG_MATCH, "football-data"),
                store.currentOf(FIRST_ID, STATSBOMB)))
        .containsExactly(Optional.of(underAnotherId), Optional.empty(), Optional.empty());
  }

  @Test
  void theLinkThatCreatedTheMatchOfTheCatalogIsItsLink() {
    MatchLinkStore store = newMatchLinkStore();
    store.save(CREATED);

    assertThat(store.currentOf(CATALOG_MATCH, STATSBOMB)).contains(CREATED);
  }

  @Test
  void withoutLinksNoneIsInForce() {
    assertThat(newMatchLinkStore().current(Optional.empty(), FIRST_PAGE))
        .isEqualTo(new Page<MatchLink>(List.of(), FIRST_PAGE, 0));
  }

  @Test
  void listsTheLinkInForceOfEachMatchTheOneLinkedLastFirst() {
    MatchLinkStore store = newMatchLinkStore();
    MatchLink thirdPlace =
        link(SECOND_ID, THIRD_PLACE, MatchLinkState.LINKED, null, LINKED_AT.plusSeconds(60));
    MatchLink relinked =
        link(THIRD_ID, FINAL, MatchLinkState.LINKED, null, LINKED_AT.plusSeconds(120));
    store.save(CREATED);
    store.save(thirdPlace);
    store.save(relinked);

    assertThat(store.current(Optional.empty(), FIRST_PAGE))
        .isEqualTo(new Page<>(List.of(relinked, thirdPlace), FIRST_PAGE, 2));
  }

  @Test
  void listsTheLinksInForceOfTheSameInstantByGreatestIdFirst() {
    MatchLinkStore store = newMatchLinkStore();
    MatchLink lesser = link(SECOND_ID, THIRD_PLACE, MatchLinkState.LINKED, null, LINKED_AT);
    MatchLink greater = link(THIRD_ID, SEMI_FINAL, MatchLinkState.LINKED, null, LINKED_AT);
    store.save(lesser);
    store.save(greater);

    assertThat(store.current(Optional.empty(), FIRST_PAGE).items())
        .containsExactly(greater, lesser);
  }

  @Test
  void listsOnlyTheLinksInForceInTheStateAskedFor() {
    MatchLinkStore store = newMatchLinkStore();
    String reason = "unreachable: the ingestion did not answer";
    MatchLink failedThirdPlace =
        link(SECOND_ID, THIRD_PLACE, MatchLinkState.FAILED, reason, LINKED_AT);
    MatchLink failedBeforeTheFinal =
        link(THIRD_ID, FINAL, MatchLinkState.FAILED, reason, LINKED_AT.minusSeconds(60));
    store.save(failedThirdPlace);
    store.save(failedBeforeTheFinal);
    store.save(CREATED);

    assertThat(
            List.of(
                store.current(Optional.of(MatchLinkState.FAILED), FIRST_PAGE),
                store.current(Optional.of(MatchLinkState.CREATED), FIRST_PAGE),
                store.current(Optional.of(MatchLinkState.UNLINKED), FIRST_PAGE)))
        .containsExactly(
            new Page<>(List.of(failedThirdPlace), FIRST_PAGE, 1),
            new Page<>(List.of(CREATED), FIRST_PAGE, 1),
            new Page<MatchLink>(List.of(), FIRST_PAGE, 0));
  }

  @Test
  void pagesTheLinksInForceCountingThemAll() {
    MatchLinkStore store = newMatchLinkStore();
    MatchLink first = link(SECOND_ID, THIRD_PLACE, MatchLinkState.LINKED, null, LINKED_AT);
    MatchLink second =
        link(THIRD_ID, SEMI_FINAL, MatchLinkState.LINKED, null, LINKED_AT.minusSeconds(60));
    MatchLink third =
        link(
            FOURTH_ID,
            new ExternalReference(STATSBOMB, "3869520"),
            MatchLinkState.LINKED,
            null,
            LINKED_AT.minusSeconds(120));
    store.save(first);
    store.save(second);
    store.save(third);
    PageRequest middle = new PageRequest(1, 1);

    assertThat(store.current(Optional.empty(), middle))
        .isEqualTo(new Page<>(List.of(second), middle, 3));
  }

  private static MatchLink linkedTo(UUID id, ExternalReference match, Instant linkedAt) {
    MatchLink link = link(id, match, MatchLinkState.LINKED, null, linkedAt);
    return new MatchLink(
        id,
        link.batch(),
        link.state(),
        null,
        link.teams(),
        List.of(new LinkedEntity(CatalogChanged.Entity.MATCH, CATALOG_MATCH)),
        List.of(),
        linkedAt);
  }

  private static LinkedTeams teams() {
    return new LinkedTeams(
        new EntityReference(
            UUID.fromString("01900000-0000-7000-8000-0000000000b2"),
            new ExternalReference(STATSBOMB, "779")),
        new EntityReference(
            UUID.fromString("01900000-0000-7000-8000-0000000000b4"),
            new ExternalReference(STATSBOMB, "771")));
  }

  private static MatchLink link(
      UUID id,
      ExternalReference match,
      MatchLinkState state,
      @Nullable String reason,
      Instant linkedAt) {
    return new MatchLink(
        id,
        new IngestionBatchIngested(
            BATCH,
            match,
            WORLD_CUP_2022,
            new RawRecordVersion(
                UUID.nameUUIDFromBytes(match.id().getBytes(UTF_8)), BigInteger.ONE)),
        state,
        reason,
        reason == null ? teams() : null,
        List.of(),
        List.of(),
        linkedAt);
  }
}
