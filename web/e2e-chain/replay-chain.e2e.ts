// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { expect, test } from "@playwright/test";
import { askInside } from "./stack";
import events from "./wiremock/__files/open-data-events.json" with { type: "json" };

const OPEN_DATA_MATCH = 910000300;
const CATALOG_MANAGEMENT = "http://catalog:8081";
const INGESTION_MANAGEMENT = "http://127.0.0.1:8001";
const INGESTION = "http://127.0.0.1:8000";
const LIVE = "http://localhost:8085";
const WITHIN_A_MINUTE = { timeout: 60_000 };

const [goal = 0, equalizer = 0] = events.filter(({ shot }) => shot?.outcome.name === "Goal").map(({ index }) => index);

async function syncTheCatalog(): Promise<void> {
  await expect
    .poll(() => askInside("POST", `${CATALOG_MANAGEMENT}/sync`).status, {
      message: "the catalog accepts a sync",
      ...WITHIN_A_MINUTE,
    })
    .toBe(202);
  await expect
    .poll(() => askInside("GET", `${CATALOG_MANAGEMENT}/sync/latest`).body, {
      message: "the sync finishes",
      ...WITHIN_A_MINUTE,
    })
    .toMatchObject({ outcomes: [{ competition: "SYN", status: "SYNCED" }] });
}

async function ingestTheMatch(): Promise<void> {
  expect(askInside("POST", `${INGESTION_MANAGEMENT}/plans`)).toMatchObject({ status: 202, body: { created: 1 } });
  await expect
    .poll(() => askInside("GET", `${INGESTION}/batches`).body, { message: "the Match is ingested", ...WITHIN_A_MINUTE })
    .toMatchObject({ items: [{ match: OPEN_DATA_MATCH, state: "INGESTED" }] });
}

interface MatchLink {
  readonly state: string;
  readonly linked: readonly { readonly entity: string; readonly id: string }[];
}

async function linkedMatch(): Promise<string> {
  const link = () => askInside("GET", `${CATALOG_MANAGEMENT}/match-links/statsbomb/${OPEN_DATA_MATCH}`);
  await expect
    .poll(link, { message: "the Match is linked", ...WITHIN_A_MINUTE })
    .toMatchObject({ status: 200, body: { state: "LINKED" } });
  const { linked } = link().body as MatchLink;
  const match = linked.find(({ entity }) => entity === "MATCH");
  if (match === undefined) throw new Error("the Match Link names no Match");
  return match.id;
}

test(
  "a fan watches a goal change the Scoreboard, goes back to before it and returns to the live point",
  { tag: "@integration" },
  async ({ page, request }) => {
    await syncTheCatalog();
    await ingestTheMatch();
    const match = await linkedMatch();
    await expect
      .poll(async () => (await request.get(`${LIVE}/matches/${match}/replayability`)).json(), {
        message: "the Match can be replayed",
        ...WITHIN_A_MINUTE,
      })
      .toEqual({ replayable: true });

    await page.goto(`/matches/${match}`);
    await expect(page.getByRole("definition").last()).toHaveText("1 x 1");
    await page.getByRole("button", { name: "Assistir ao Replay" }).click();

    const scoreboard = page.getByRole("status", { name: "Placar" });
    const point = page.getByRole("status", { name: "Ponto exibido" });
    const slider = page.getByRole("slider", { name: "Ponto da Partida" });
    const button = (name: string) => page.getByRole("button", { name, exact: true });
    await expect(scoreboard).toHaveText("Aurora FC 0 x 0 Boreal United");
    await button("30x").click();
    await expect(button("30x")).toHaveAttribute("aria-pressed", "true");
    await expect(scoreboard).toHaveText("Aurora FC 1 x 0 Boreal United", { timeout: 20_000 });

    await slider.fill(String(goal - 1));
    await expect(scoreboard).toHaveText("Aurora FC 0 x 0 Boreal United");
    await expect(point).toHaveText("No passado");

    await expect
      .poll(async () => Number(await slider.getAttribute("max")), {
        message: "the equalizer is published",
        timeout: 20_000,
      })
      .toBeGreaterThanOrEqual(equalizer);
    await expect(scoreboard).toHaveText("Aurora FC 0 x 0 Boreal United");
    await button("Voltar ao vivo").click();
    await expect(scoreboard).toHaveText("Aurora FC 1 x 1 Boreal United");
    await expect(point).toHaveText("Ao vivo");

    await expect(page.getByText("Concluído")).toBeVisible({ timeout: 45_000 });
    await expect(scoreboard).toHaveText("Aurora FC 1 x 1 Boreal United");
    await expect(page.getByRole("status", { name: "Aviso de lacuna" })).toHaveText("");
  },
);
