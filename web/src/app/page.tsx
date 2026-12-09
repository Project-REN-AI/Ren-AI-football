// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { Lockup } from "../brand/logo";
import { formatScoreboard } from "../domain/scoreboard";

export default function HomePage() {
  return (
    <main className="grid gap-2 p-6">
      <h1 className="text-3xl">
        <Lockup markClassName="size-8" />
      </h1>
      <output aria-label="Placar" className="font-display text-xl font-bold tabular-nums">
        {formatScoreboard({ home: 0, away: 0 })}
      </output>
    </main>
  );
}
