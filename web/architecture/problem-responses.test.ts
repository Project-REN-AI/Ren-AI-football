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

const wrappedRoute = `import { withProblemHandling } from "../../http/problem-response";
export const GET = withProblemHandling("/greetings", async () => Response.json({ greeting: "Olá" }));
`;

describe("findErrorResponsesOutsideProblemHelper", () => {
  it("accepts route handlers wrapped by withProblemHandling and error statuses inside the helper", () => {
    const src = sourceFixture({
      "app/greetings/route.ts": wrappedRoute,
      "http/problem-response.ts":
        'export const respond = () => new Response("{}", { status: 500, headers: { "content-type": "application/problem+json" } });\n',
    });

    expect(findErrorResponsesOutsideProblemHelper(src)).toEqual([]);
  });

  it("rejects an error status set outside the helper", () => {
    const src = sourceFixture({
      "app/greetings/route.ts": `${wrappedRoute}export const POST = withProblemHandling("/greetings", async () => Response.json({}, { status: 422 }));\n`,
    });

    expect(findErrorResponsesOutsideProblemHelper(src)).toEqual([
      { file: "app/greetings/route.ts", reason: "sets the error status 422" },
    ]);
  });

  it("accepts a success status outside the helper", () => {
    const src = sourceFixture({
      "app/greetings/route.ts": `${wrappedRoute}export const POST = withProblemHandling("/greetings", async () => new Response(null, { status: 204 }));\n`,
    });

    expect(findErrorResponsesOutsideProblemHelper(src)).toEqual([]);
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

  it("rejects route handlers that are not wrapped by withProblemHandling", () => {
    const src = sourceFixture({
      "app/matches/route.ts": [
        "export async function GET() { return Response.json([]); }",
        "export const POST = async () => Response.json({});",
        "const put = async () => Response.json({});",
        "export { put as PUT };",
        'export const dynamic = "force-dynamic";',
      ].join("\n"),
    });

    expect(findErrorResponsesOutsideProblemHelper(src)).toEqual([
      { file: "app/matches/route.ts", reason: "exports the route handler GET without withProblemHandling" },
      { file: "app/matches/route.ts", reason: "exports the route handler POST without withProblemHandling" },
      { file: "app/matches/route.ts", reason: "exports the route handler PUT without withProblemHandling" },
    ]);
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
