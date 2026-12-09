// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { expect, test } from "@playwright/test";

test(
  "a fan goes from the Competitions to a Season and opens one of its Matches",
  { tag: "@integration" },
  async ({ page }) => {
    await page.goto("/");
    await page.getByRole("navigation", { name: "Principal" }).getByRole("link", { name: "Competições" }).click();
    await expect(page.getByRole("heading", { level: 1, name: "Competições" })).toBeVisible();

    await page.getByRole("link", { name: "Premier League" }).click();
    await expect(page.getByRole("heading", { level: 1, name: "Premier League" })).toBeVisible();

    await page.getByRole("link", { name: "2025/26" }).click();
    await expect(page.getByRole("heading", { level: 1, name: "Premier League 2025/26" })).toBeVisible();
    await expect(page.getByText("Atualizado em 09/12/2026 00:12")).toBeVisible();
    const matches = page.getByRole("table", { name: "Partidas" });
    await expect(matches.getByRole("row")).toHaveText([
      "Data e horaEstadoResultado",
      "15/08/2025 16:00Encerrada4 x 2",
      "16/08/2025 08:30Adiada—",
      "24/05/2026 12:00Agendada—",
    ]);

    await matches.getByRole("link", { name: "15/08/2025 16:00" }).click();
    await expect(page.getByRole("heading", { level: 1, name: "Partida" })).toBeVisible();
    await expect(page.getByRole("definition")).toHaveText([
      "15/08/2025 16:00 (horário de Brasília)",
      "Encerrada",
      "4 x 2",
    ]);
    await expect(page.getByRole("contentinfo")).toContainText("Football data provided by the Football-Data.org API");
  },
);
