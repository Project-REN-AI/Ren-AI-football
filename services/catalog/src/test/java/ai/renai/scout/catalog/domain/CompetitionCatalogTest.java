// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import ai.renai.scout.catalog.support.FakeCatalogStore;
import ai.renai.scout.catalog.support.FakeIdGenerator;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CompetitionCatalogTest {

  private static final UUID FIRST_ID = UUID.fromString("01900000-0000-7000-8000-000000000001");
  private static final UUID SECOND_ID = UUID.fromString("01900000-0000-7000-8000-000000000002");
  private static final String PREMIER_LEAGUE_NAME = "Premier League";
  private static final String ENGLAND = "England";
  private static final ExternalReference PREMIER_LEAGUE =
      new ExternalReference("football-data", "2021");

  private final CompetitionCatalog catalog =
      new CompetitionCatalog(new FakeCatalogStore(), new FakeIdGenerator());

  @Test
  void recordsNewCompetitionUnderTheNextId() {
    Competition recorded = catalog.record(PREMIER_LEAGUE, PREMIER_LEAGUE_NAME, ENGLAND);

    assertThat(List.of(recorded, catalog.competition(FIRST_ID)))
        .containsOnly(new Competition(FIRST_ID, PREMIER_LEAGUE_NAME, ENGLAND));
  }

  @Test
  void recordingKnownReferenceAgainKeepsTheIdAndReplacesNameAndArea() {
    catalog.record(PREMIER_LEAGUE, PREMIER_LEAGUE_NAME, ENGLAND);

    catalog.record(PREMIER_LEAGUE, "English Premier League", "United Kingdom");

    assertThat(catalog.competitions(new PageRequest(0, 50)))
        .isEqualTo(
            new Page<>(
                List.of(new Competition(FIRST_ID, "English Premier League", "United Kingdom")),
                new PageRequest(0, 50),
                1));
  }

  @Test
  void recordsEachUnknownReferenceUnderItsOwnId() {
    catalog.record(PREMIER_LEAGUE, PREMIER_LEAGUE_NAME, ENGLAND);

    Competition bundesliga =
        catalog.record(new ExternalReference("football-data", "2002"), "Bundesliga", "Germany");

    assertThat(bundesliga.id()).isEqualTo(SECOND_ID);
  }

  @Test
  void listsTheCompetitionsOnePageAtTime() {
    catalog.record(PREMIER_LEAGUE, PREMIER_LEAGUE_NAME, ENGLAND);
    catalog.record(new ExternalReference("football-data", "2002"), "Bundesliga", "Germany");

    assertThat(catalog.competitions(new PageRequest(1, 1)))
        .isEqualTo(
            new Page<>(
                List.of(new Competition(FIRST_ID, PREMIER_LEAGUE_NAME, ENGLAND)),
                new PageRequest(1, 1),
                2));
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
}
