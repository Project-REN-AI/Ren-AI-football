// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { Player } from "../../domain/catalog";
import { formatCalendarDate } from "../../domain/catalog-format";

/** One Player: its date of birth and its nationality, or that the Data Provider does not give them. */
export function PlayerDetails({ player }: { readonly player: Player }) {
  return (
    <dl className="grid gap-x-6 gap-y-3 text-sm max-w-md sm:grid-cols-2">
      <dt className="text-muted-foreground">Nascimento</dt>
      <dd>
        {player.dateOfBirth === undefined ? (
          "Não informado"
        ) : (
          <time dateTime={player.dateOfBirth}>{formatCalendarDate(player.dateOfBirth)}</time>
        )}
      </dd>
      <dt className="text-muted-foreground">Nacionalidade</dt>
      <dd>{player.nationality ?? "Não informada"}</dd>
    </dl>
  );
}
