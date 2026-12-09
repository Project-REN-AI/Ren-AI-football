// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { formatScoreboard } from "../domain/scoreboard";

export default function HomePage() {
  return (
    <main className="grid gap-2 p-6">
      <h1 className="font-display text-3xl font-extrabold tracking-tight">Ren Football</h1>
      <output aria-label="Placar" className="font-display text-xl font-bold tabular-nums">
        {formatScoreboard({ home: 0, away: 0 })}
      </output>
    </main>
  );
}
