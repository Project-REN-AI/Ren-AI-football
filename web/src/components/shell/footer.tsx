// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

/** Credits the Data Providers on every screen, in words only: their terms allow no logo of theirs (ADR-0021). */
export function Footer() {
  return (
    <footer className="mx-auto grid w-full max-w-content gap-1 border-t px-6 py-4 text-xs text-muted-foreground">
      <p>Dados de eventos: StatsBomb Open Data</p>
      <p lang="en">Football data provided by the Football-Data.org API</p>
    </footer>
  );
}
