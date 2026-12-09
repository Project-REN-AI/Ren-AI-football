// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.LocalDate;

/**
 * A {@link Season} as a Data Provider describes it: its {@code reference} in that Data Provider and
 * the dates it starts and ends.
 */
public record ProvidedSeason(ExternalReference reference, LocalDate startDate, LocalDate endDate) {}
