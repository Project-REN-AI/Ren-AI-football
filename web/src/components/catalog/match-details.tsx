// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { Match } from "../../domain/catalog";
import { formatInstant, formatMatchResult } from "../../domain/catalog-format";
import { MatchStatusBadge } from "./match-status-badge";

/** One Match: when it starts in Brasília time, its MatchStatus and its MatchResult, or that it has none yet. */
export function MatchDetails({ match }: { readonly match: Match }) {
  return (
    <dl className="grid gap-x-6 gap-y-3 text-sm sm:grid-cols-[max-content_1fr]">
      <dt className="text-muted-foreground">Data e hora</dt>
      <dd>
        <time dateTime={match.startsAt}>{formatInstant(match.startsAt)}</time> (horário de Brasília)
      </dd>
      <dt className="text-muted-foreground">Estado</dt>
      <dd>
        <MatchStatusBadge status={match.status} />
      </dd>
      <dt className="text-muted-foreground">Resultado</dt>
      <dd className="font-display text-xl font-bold">
        {match.result === undefined ? "Sem Resultado ainda" : formatMatchResult(match.result)}
      </dd>
    </dl>
  );
}
