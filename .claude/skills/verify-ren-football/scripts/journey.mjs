#!/usr/bin/env node
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import { createRequire } from "node:module";
const req = createRequire((process.env.REPO ?? "/home/user/Ren-AI-football") + "/web/package.json");
let pw; try { pw = req("playwright"); } catch { pw = req("@playwright/test"); }
const { chromium } = pw;
import { mkdirSync, writeFileSync } from "node:fs";
const [url = "http://127.0.0.1:3100", out = "./evidence"] = process.argv.slice(2);
mkdirSync(out, { recursive: true });
const browser = await chromium.launch();
const page = await browser.newPage({ viewport: { width: 1280, height: 900 } });
let n = 0;
const step = async (name, check) => {
  await check();
  const id = `${String(++n).padStart(2, "0")}-${name}`;
  writeFileSync(`${out}/${id}.aria.txt`, `URL: ${page.url()}\n` + (await page.locator("body").ariaSnapshot()));
  await page.screenshot({ path: `${out}/${id}.png`, fullPage: true });
  console.log(`ok ${id} ${page.url()}`);
};
const h1 = (name) => page.getByRole("heading", { level: 1, name }).waitFor();
try {
  await page.goto(url + "/");
  await step("home", () => h1(/Ren/i).catch(() => page.getByRole("status").or(page.locator("output[aria-label=Placar]")).first().waitFor()));
  await page.getByRole("navigation", { name: "Principal" }).getByRole("link", { name: "Competições" }).click();
  await step("competitions", () => h1("Competições"));
  await page.getByRole("link", { name: "Premier League" }).click();
  await step("competition", () => h1("Premier League"));
  await page.getByRole("link", { name: "2025/26" }).click();
  await step("season", () => h1("Premier League 2025/26"));
  await page.getByRole("table", { name: "Partidas" }).getByRole("link", { name: "15/08/2025 16:00" }).click();
  await step("match", () => h1("Partida"));
  await page.getByRole("button", { name: "Assistir ao Replay" }).click();
  const moments = page.getByRole("list", { name: "Linha do tempo" });
  const pitch = page.getByRole("region", { name: "Campo" });
  await step("replay-goal", async () => {
    await moments.getByText("Gol de Lia Duarte (Arsenal FC)").waitFor();
    await pitch.getByText("Quadro 360: Arsenal FC com 3 jogadores e Chelsea FC com 2 jogadores na imagem").waitFor();
  });
  await step("replay-freeze-frame-away", () =>
    pitch.getByText("Quadro 360: Arsenal FC com 2 jogadores e Chelsea FC com 2 jogadores na imagem").waitFor());
  const replay = (name) => page.getByRole("button", { name, exact: true });
  const scoreboard = page.getByRole("status", { name: "Placar" });
  const point = page.getByRole("status", { name: "Ponto exibido" });
  await replay("Pausar").click();
  await page.getByText("Pausado").waitFor();
  await page.getByRole("slider", { name: "Ponto da Partida" }).fill("4");
  await step("replay-rewound", async () => {
    await point.getByText("No passado").waitFor();
    await scoreboard.getByText("Arsenal FC 0 x 0 Chelsea FC").waitFor();
  });
  await replay("Voltar ao vivo").click();
  await step("replay-back-to-live", async () => {
    await point.getByText("Ao vivo").waitFor();
    await scoreboard.getByText("Arsenal FC 1 x 0 Chelsea FC").waitFor();
  });
  await replay("Encerrar").click();
  const confirmation = page.getByRole("alertdialog", { name: "Encerrar o Replay?" });
  await step("replay-end-asked", () => confirmation.getByText("O Replay termina e não pode ser retomado.").waitFor());
  await replay("Cancelar").click();
  await confirmation.waitFor({ state: "hidden" });
  await replay("Retomar").click();
  await step("replay-completed", () => page.getByText("Concluído").waitFor());
  await page.goBack();
  await h1("Partida");
  await page.getByRole("link", { name: "Arsenal FC" }).click();
  await step("team", () => h1("Arsenal"));
  await page.getByRole("table", { name: "Elenco" }).getByRole("link", { name: "Bukayo Saka" }).click();
  await step("player", () => page.getByRole("table", { name: "Elencos" }).waitFor());
  await page.goto(url + "/matches/00000000-0000-4000-8000-000000000000");
  await step("match-not-found", () => page.waitForLoadState("networkidle"));
} finally { await browser.close(); }
