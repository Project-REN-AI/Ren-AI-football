// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

/**
 * A Competition as a Data Provider describes it, already in the vocabulary of the catalog: its
 * {@code reference} in that Data Provider, its {@code name} and its {@code area}.
 */
public record ProvidedCompetition(ExternalReference reference, String name, String area) {}
