// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import Link from "next/link";
import type { TeamSummary } from "../../domain/catalog";

/** The name of a Team as a link to the Team. */
export function TeamLink({ team }: { readonly team: TeamSummary }) {
  return (
    <Link href={`/teams/${team.id}`} className="hover:underline">
      {team.name}
    </Link>
  );
}
