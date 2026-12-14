// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { expect, test } from "@playwright/test";

test(
  "a fan goes from the Competitions to a Season, opens one of its Matches, follows a Team and one of its Players",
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
      "Data e horaMandanteVisitanteEstadoResultado",
      "15/08/2025 16:00Arsenal FCChelsea FCEncerrada4 x 2",
      "16/08/2025 08:30Arsenal FCChelsea FCAdiada—",
      "24/05/2026 12:00Arsenal FCChelsea FCAgendada—",
    ]);
    await expect(page.getByRole("table", { name: "Times" }).getByRole("row")).toHaveText([
      "Time",
      "Arsenal",
      "Chelsea FC",
    ]);

    await matches.getByRole("link", { name: "15/08/2025 16:00" }).click();
    await expect(page.getByRole("heading", { level: 1, name: "Partida" })).toBeVisible();
    await expect(page.getByRole("definition")).toHaveText([
      "Arsenal FC",
      "Chelsea FC",
      "15/08/2025 16:00 (horário de Brasília)",
      "Encerrada",
      "4 x 2",
    ]);

    await page.getByRole("link", { name: "Arsenal FC" }).click();
    await expect(page.getByRole("heading", { level: 1, name: "Arsenal" })).toBeVisible();
    await expect(page.getByRole("list", { name: "Nomes anteriores" }).getByRole("listitem")).toHaveText([
      "Arsenal FCde 01/07/2025 até 10/01/2026",
      "Woolwich Arsenalde 01/07/2024 até 01/07/2025",
    ]);
    await expect(page.getByRole("table", { name: "Elenco" }).getByRole("row")).toHaveText([
      "CamisaJogadorPosição",
      "7Bukayo SakaRight Wing",
      "—Declan Rice—",
    ]);

    await page.getByRole("link", { name: "Bukayo Saka" }).click();
    await expect(page.getByRole("heading", { level: 1, name: "Bukayo Saka" })).toBeVisible();
    await expect(page.getByRole("definition")).toHaveText(["05/09/2001", "England"]);
    await expect(page.getByRole("table", { name: "Elencos" }).getByRole("row")).toHaveText([
      "TemporadaTimeCamisaPosição",
      "2025/26Arsenal7Right Wing",
      "2024/25Arsenal——",
    ]);
    await expect(page.getByRole("contentinfo").getByRole("img", { name: "StatsBomb" })).toBeVisible();

    await page.goBack();
    await expect(page.getByRole("heading", { level: 1, name: "Arsenal" })).toBeVisible();

    await page.getByRole("table", { name: "Temporadas" }).getByRole("link", { name: "2024/25" }).click();
    await expect(page.getByRole("heading", { level: 1, name: "Premier League 2024/25" })).toBeVisible();
    await expect(page.getByRole("contentinfo")).toContainText("Football data provided by the Football-Data.org API");
  },
);
