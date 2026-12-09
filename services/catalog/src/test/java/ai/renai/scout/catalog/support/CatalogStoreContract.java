// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.catchThrowable;

import ai.renai.scout.catalog.domain.CatalogStore;
import ai.renai.scout.catalog.domain.Competition;
import ai.renai.scout.catalog.domain.ExternalReference;
import ai.renai.scout.catalog.domain.Page;
import ai.renai.scout.catalog.domain.PageRequest;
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
}
