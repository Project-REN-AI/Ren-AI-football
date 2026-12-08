// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { Then, When } from "quickpickle";
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { expect } from "vitest";
import HomePage from "../src/app/page";

interface GreetingWorld {
  page: string;
}

function textOf(markup: string): string {
  return markup
    .replaceAll(/<[^>]*>/g, " ")
    .replaceAll(/\s+/g, " ")
    .trim();
}

function scoreboards(markup: string): string[] {
  return [...markup.matchAll(/<output[^>]*aria-label="Placar"[^>]*>(.*?)<\/output>/gs)].map(([, inner = ""]) =>
    textOf(inner),
  );
}

function headings(markup: string): string[] {
  return [...markup.matchAll(/<h[1-6][^>]*>(.*?)<\/h[1-6]>/gs)].map(([, inner = ""]) => textOf(inner));
}

When("a visitor opens the home page", (world: GreetingWorld) => {
  world.page = renderToStaticMarkup(createElement(HomePage));
});

Then("the page shows the heading {string}", (world: GreetingWorld, heading: string) => {
  expect(headings(world.page)).toContain(heading);
});

Then("the page shows the scoreboard {string}", (world: GreetingWorld, scoreboard: string) => {
  expect(scoreboards(world.page)).toEqual([scoreboard]);
});
