// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

/**
 * The identity of a catalog entity in one Data Provider: the {@code dataProvider} and the {@code
 * id} it uses, such as {@code football-data} and {@code 2021}. Never leaves the service.
 */
public record ExternalReference(String dataProvider, String id) {

  /**
   * Accepts only a {@code dataProvider} and an {@code id} that are not blank.
   *
   * @throws IllegalArgumentException if {@code dataProvider} or {@code id} is blank
   */
  public ExternalReference {
    if (dataProvider.isBlank() || id.isBlank()) {
      throw new IllegalArgumentException(
          "external reference needs a data provider and an id, got '"
              + dataProvider
              + "' and '"
              + id
              + "'");
    }
  }
}
