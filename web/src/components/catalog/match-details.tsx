// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { Match } from "../../domain/catalog";
import { formatInstant, formatMatchResult } from "../../domain/catalog-format";
import { MatchStatusBadge } from "./match-status-badge";
import { TeamLink } from "./team-link";

/**
 * One Match: its Teams by the name they had when it starts, each a link to the Team, when it starts in Brasília time,
 * its MatchStatus and its MatchResult, or that it has none yet.
 */
export function MatchDetails({ match }: { readonly match: Match }) {
  return (
    <dl className="grid gap-x-6 gap-y-3 text-sm max-w-md sm:grid-cols-2">
      <dt className="text-muted-foreground">Mandante</dt>
      <dd className="font-semibold">
        <TeamLink team={match.homeTeam} />
      </dd>
      <dt className="text-muted-foreground">Visitante</dt>
      <dd className="font-semibold">
        <TeamLink team={match.awayTeam} />
      </dd>
      <dt className="text-muted-foreground">Data e hora</dt>
      <dd>
        <time dateTime={match.startsAt}>{formatInstant(match.startsAt)}</time> (horário de Brasília)
      </dd>
      <dt className="text-muted-foreground">Estado</dt>
      <dd>
        <MatchStatusBadge status={match.status} />
      </dd>
      <dt className="text-muted-foreground">Resultado</dt>
      <dd className="font-semibold">
        {match.result === undefined ? "Sem Resultado ainda" : formatMatchResult(match.result)}
      </dd>
    </dl>
  );
}
