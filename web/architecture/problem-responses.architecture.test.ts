// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { mkdirSync, mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it } from "vitest";
import { findErrorResponsesOutsideProblemHelper } from "./problem-responses";

function sourceFixture(files: Record<string, string>): string {
  const root = mkdtempSync(join(tmpdir(), "problem-responses-"));
  for (const [path, source] of Object.entries(files)) {
    mkdirSync(dirname(join(root, path)), { recursive: true });
    writeFileSync(join(root, path), source);
  }
  return root;
}

const METHODS = "GET, HEAD, POST, PUT, PATCH, DELETE, OPTIONS";
const HELPER_IMPORT = 'import { problemRoute } from "../../http/problem-response";\n';
const wrappedRoute = `${HELPER_IMPORT}export const { ${METHODS} } = problemRoute("/greetings", {
  GET: async () => Response.json({ greeting: "Olá" }),
  POST: async () => new Response(null, { status: 204 }),
});
`;

describe("findErrorResponsesOutsideProblemHelper", () => {
  it("accepts route handlers exported from problemRoute, success statuses and error statuses inside the helper", () => {
    const src = sourceFixture({
      "app/greetings/route.ts": wrappedRoute,
      "http/problem-response.ts":
        'export const respond = (status: number) => new Response("{}", { status, headers: { "content-type": "application/problem+json" } });\n',
    });

    expect(findErrorResponsesOutsideProblemHelper(src)).toEqual([]);
  });

  it("rejects an error status or a status that is not a literal outside the helper", () => {
    const src = sourceFixture({
      "lib/respond.ts": [
        "export const invalid = () => Response.json({}, { status: 422 });",
        "export const computed = (status: number) => new Response(null, { status });",
        "export const sum = () => new Response(null, { status: 400 + 22 });",
      ].join("\n"),
    });

    expect(findErrorResponsesOutsideProblemHelper(src)).toEqual([
      { file: "lib/respond.ts", reason: "sets the error status 422" },
      { file: "lib/respond.ts", reason: "sets a status that is not a number literal" },
      { file: "lib/respond.ts", reason: "sets a status that is not a number literal" },
    ]);
  });

  it("rejects the Problem media type and Response.error outside the helper", () => {
    const src = sourceFixture({
      "observability/fallback.ts":
        'export const fail = () => new Response("{}", { headers: { "content-type": "application/problem+json" } });\nexport const broken = () => NextResponse.error();\n',
    });

    expect(findErrorResponsesOutsideProblemHelper(src)).toEqual([
      { file: "observability/fallback.ts", reason: "writes the application/problem+json media type" },
      { file: "observability/fallback.ts", reason: "calls NextResponse.error" },
    ]);
  });

  it("rejects route handlers that do not come from problemRoute", () => {
    const src = sourceFixture({
      "app/matches/route.ts": [
        HELPER_IMPORT,
        "export async function GET() { return Response.json([]); }",
        "export const POST = async () => Response.json({});",
        "const put = async () => Response.json({});",
        "export { put as PUT };",
        'export const dynamic = "force-dynamic";',
      ].join("\n"),
    });

    expect(findErrorResponsesOutsideProblemHelper(src)).toEqual([
      { file: "app/matches/route.ts", reason: "exports the route handler GET outside problemRoute" },
      { file: "app/matches/route.ts", reason: "exports the route handler POST outside problemRoute" },
      { file: "app/matches/route.ts", reason: "exports the route handler PUT outside problemRoute" },
      { file: "app/matches/route.ts", reason: `exports no route handler for ${METHODS}` },
    ]);
  });

  it("rejects a route that leaves a method to Next.js", () => {
    const src = sourceFixture({
      "app/greetings/route.ts": `${HELPER_IMPORT}export const { GET, POST } = problemRoute("/greetings", {});\n`,
    });

    expect(findErrorResponsesOutsideProblemHelper(src)).toEqual([
      { file: "app/greetings/route.ts", reason: "exports no route handler for HEAD, PUT, PATCH, DELETE, OPTIONS" },
    ]);
  });

  it("rejects a problemRoute that is not the helper", () => {
    const src = sourceFixture({
      "app/greetings/route.ts": `const problemRoute = (_route: string, handlers: object) => handlers;\nexport const { ${METHODS} } = problemRoute("/greetings", {});\n`,
    });

    expect(findErrorResponsesOutsideProblemHelper(src)).toEqual(
      ["GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"]
        .map((method) => ({
          file: "app/greetings/route.ts",
          reason: `exports the route handler ${method} outside problemRoute`,
        }))
        .concat([{ file: "app/greetings/route.ts", reason: `exports no route handler for ${METHODS}` }]),
    );
  });

  it("ignores test files and test support", () => {
    const src = sourceFixture({
      "app/greetings/route.test.ts": "export const fake = new Response(null, { status: 500 });\n",
      "testing/problem-body.ts": "export const body = { status: 404 };\n",
    });

    expect(findErrorResponsesOutsideProblemHelper(src)).toEqual([]);
  });

  it("finds no error response outside the helper in the web sources", () => {
    const src = fileURLToPath(new URL("../src", import.meta.url));

    expect(findErrorResponsesOutsideProblemHelper(src)).toEqual([]);
  });
});
