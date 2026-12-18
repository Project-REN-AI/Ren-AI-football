// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.UUID;

/** The {@code entity} of the catalog with {@code id} that a {@link MatchLink} linked or created. */
public record LinkedEntity(CatalogChanged.Entity entity, UUID id) {}
