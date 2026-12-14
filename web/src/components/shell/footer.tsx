// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import Image from "next/image";

/**
 * Credits the Data Providers on every screen; StatsBomb also by its logo, as its terms ask.
 * See ADR-0021
 */
export function Footer() {
  return (
    <footer className="mx-auto grid w-full max-w-content gap-1 border-t px-6 py-4 text-xs text-muted-foreground">
      <p className="flex flex-wrap items-center gap-2">
        <span>Dados de eventos: StatsBomb Open Data</span>
        <Image src="/statsbomb-lockup.png" alt="StatsBomb" width={125} height={20} unoptimized />
      </p>
      <p lang="en">Football data provided by the Football-Data.org API</p>
    </footer>
  );
}
