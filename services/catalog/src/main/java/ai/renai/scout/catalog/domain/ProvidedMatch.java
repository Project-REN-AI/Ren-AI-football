// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package ai.renai.scout.catalog.domain;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * A {@link Match} as a Data Provider describes it, already in the vocabulary of the catalog: its
 * {@code reference} and the one of its {@code season} in that Data Provider, the references of the
 * {@code homeTeam} and the {@code awayTeam}, the instant it {@code startsAt}, its {@link
 * MatchStatus} and, once it is {@code FINISHED}, its {@link MatchResult}.
 */
public record ProvidedMatch(
    ExternalReference reference,
    ExternalReference season,
    ExternalReference homeTeam,
    ExternalReference awayTeam,
    Instant startsAt,
    MatchStatus status,
    @Nullable MatchResult result) {}
