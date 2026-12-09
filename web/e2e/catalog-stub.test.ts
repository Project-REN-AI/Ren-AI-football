// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import { type CatalogOperation, catalogPath, catalogSchemaViolations } from "../src/testing/catalog-contract";

interface Mapping {
  readonly request: { readonly method: string; readonly urlPath: string };
  readonly response: { readonly status: number; readonly jsonBody: unknown };
}

const OPERATIONS: CatalogOperation[] = [
  "listCompetitions",
  "getCompetition",
  "listCompetitionSeasons",
  "getSeason",
  "listSeasonMatches",
  "getMatch",
];

const { mappings } = JSON.parse(
  readFileSync(new URL("catalog-stub/mappings/catalog.json", import.meta.url), "utf8"),
) as { mappings: Mapping[] };

function operationOf(urlPath: string): CatalogOperation | undefined {
  return OPERATIONS.find((operation) =>
    new RegExp(`^${catalogPath(operation).replace("{id}", "[0-9a-f-]{36}")}$`).test(urlPath),
  );
}

describe("the catalog stub of the E2E", () => {
  it.each(mappings.map((mapping): [string, Mapping] => [mapping.request.urlPath, mapping]))(
    "answers GET %s as contracts/catalog describes it",
    (urlPath, { request, response }) => {
      const operation = operationOf(urlPath);

      expect([request.method, operation === undefined]).toEqual(["GET", false]);
      expect(catalogSchemaViolations(operation ?? "getMatch", response.status, response.jsonBody)).toEqual([]);
    },
  );
});
