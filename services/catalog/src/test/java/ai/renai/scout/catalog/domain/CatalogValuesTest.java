// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CatalogValuesTest {

  private static final UUID ID = UUID.fromString("01900000-0000-7000-8000-000000000001");

  @ParameterizedTest
  @CsvSource({"' ', England, blank name", "Premier League, '', blank area"})
  void competitionRejectsBlankNameOrArea(String name, String area, String message) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new Competition(ID, name, area))
        .withMessage("competition " + ID + " has a " + message);
  }

  @ParameterizedTest
  @CsvSource({"' ', 2021", "football-data, ''"})
  void externalReferenceRejectsBlankDataProviderOrId(String dataProvider, String id) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new ExternalReference(dataProvider, id))
        .withMessageContaining("needs a data provider and an id");
  }

  @ParameterizedTest
  @CsvSource({
    "-1, 50, 'offset must not be negative, got -1'",
    "0, 0, 'limit must be positive, got 0'"
  })
  void pageRequestRejectsNegativeOffsetOrLimitBelowOne(int offset, int limit, String message) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new PageRequest(offset, limit))
        .withMessage(message);
  }

  @Test
  void pageKeepsItsItemsWhenTheListItCameFromChanges() {
    List<String> items = new ArrayList<>(List.of("Premier League"));
    Page<String> page = new Page<>(items, new PageRequest(0, 50), 1);

    items.add("Bundesliga");

    assertThat(page.items()).containsExactly("Premier League");
  }
}
