// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.support;

import ai.renai.scout.catalog.domain.DataProvider;
import ai.renai.scout.catalog.domain.ProvidedCompetition;

class FakeDataProviderTest extends DataProviderContract {

  private final FakeDataProvider dataProvider = new FakeDataProvider();

  @Override
  protected void givenCompetition(String code, ProvidedCompetition competition) {
    dataProvider.provide(code, competition);
  }

  @Override
  protected DataProvider newDataProvider() {
    return dataProvider;
  }

  @Override
  protected void openCircuit(DataProvider dataProvider) {
    ((FakeDataProvider) dataProvider).openCircuit();
  }
}
