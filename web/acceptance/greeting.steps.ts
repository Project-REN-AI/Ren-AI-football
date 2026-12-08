// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { Then, When } from "quickpickle";
import { expect } from "vitest";

interface GreetingWorld {
  page: string;
}

function textOf(markup: string): string {
  return markup
    .replaceAll(/<[^>]*>/g, " ")
    .replaceAll(/\s+/g, " ")
    .trim();
}

function headings(markup: string): string[] {
  return [...markup.matchAll(/<h[1-6][^>]*>(.*?)<\/h[1-6]>/gs)].map(([, inner = ""]) => textOf(inner));
}

When("a visitor opens the home page", async (world: GreetingWorld) => {
  const [{ createElement }, { renderToStaticMarkup }, { default: HomePage }] = await Promise.all([
    import("react"),
    import("react-dom/server"),
    import("../src/app/page"),
  ]);
  world.page = renderToStaticMarkup(createElement(HomePage));
});

Then("the page shows the heading {string}", (world: GreetingWorld, heading: string) => {
  expect(headings(world.page)).toContain(heading);
});

Then("the page shows the scoreboard {string}", (world: GreetingWorld, scoreboard: string) => {
  expect(textOf(world.page)).toContain(scoreboard);
});
