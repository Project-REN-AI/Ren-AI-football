// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.UUID;

/**
 * The {@code entity} with {@code id} that a Data Provider has an {@link ExternalReference} of, and
 * whether {@code knownByAnotherDataProvider}, which has a reference of it too.
 */
public record ReferencedEntity(
    CatalogChanged.Entity entity, UUID id, boolean knownByAnotherDataProvider) {}
