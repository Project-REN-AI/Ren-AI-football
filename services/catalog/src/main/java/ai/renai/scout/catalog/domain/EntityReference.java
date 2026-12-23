// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.util.UUID;

/**
 * The entity of the catalog with {@code id} and the {@code reference} a Data Provider has of it.
 */
public record EntityReference(UUID id, ExternalReference reference) {}
