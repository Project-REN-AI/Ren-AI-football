// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import static org.assertj.core.api.Assertions.assertThat;

import ai.renai.scout.catalog.domain.CatalogChanged;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.LinkedEntity;
import ai.renai.scout.catalog.domain.MatchLink;
import ai.renai.scout.catalog.domain.MatchLinkState;
import ai.renai.scout.catalog.domain.MatchLinkStore;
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
  private static final UUID BATCH = UUID.fromString("0c1d2e3f-4a5b-4c6d-8e7f-9a0b1c2d3e4f");
  private static final ExternalReference FINAL = new ExternalReference("statsbomb", "3869685");
  private static final ExternalReference THIRD_PLACE =
      new ExternalReference("statsbomb", "3869684");
  private static final Instant LINKED_AT = Instant.parse("2026-12-18T10:15:30.123456Z");
  private static final MatchLink CREATED =
      new MatchLink(
          FIRST_ID,
          BATCH,
          FINAL,
          MatchLinkState.CREATED,
          null,
          List.of(
              new LinkedEntity(
                  CatalogChanged.Entity.SEASON,
                  UUID.fromString("01900000-0000-7000-8000-0000000000b1"))),
          List.of(
              new LinkedEntity(
                  CatalogChanged.Entity.TEAM,
                  UUID.fromString("01900000-0000-7000-8000-0000000000b2")),
              new LinkedEntity(
                  CatalogChanged.Entity.MATCH,
                  UUID.fromString("01900000-0000-7000-8000-0000000000b3"))),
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

  private static MatchLink link(
      UUID id,
      ExternalReference match,
      MatchLinkState state,
      @Nullable String reason,
      Instant linkedAt) {
    return new MatchLink(id, BATCH, match, state, reason, List.of(), List.of(), linkedAt);
  }
}
