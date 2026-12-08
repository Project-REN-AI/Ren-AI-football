// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { existsSync, readdirSync, readFileSync } from "node:fs";
import { dirname, join, normalize } from "node:path";
import { type ForbiddenImport, type ModuleRequest, moduleRequests } from "./domain-imports";

const PUBLIC_EDGE = [/^acceptance\//, /^src\/app\//, /^src\/instrumentation(\.[cm]?tsx?)?$/, /^\.\.\/contracts\//];
const FAKE_MODULE = /^src\/(.+\/)?testing\/fake[^/]*$/i;
const PACKAGE = /^(node:)?(@[\w-][\w.-]*\/)?[\w-][\w.-]*(\/[^:]*)?$/;

function acceptanceFiles(directory: string): string[] {
  if (!existsSync(directory)) return [];
  return readdirSync(directory, { recursive: true, encoding: "utf8" }).filter((path) => /\.[cm]?[jt]sx?$/.test(path));
}

function reachesThroughPublicEdge(file: string, { specifier, literal }: ModuleRequest): boolean {
  if (!literal) return false;
  if (!specifier.startsWith("./") && !specifier.startsWith("../")) return PACKAGE.test(specifier);
  const resolved = normalize(join("acceptance", dirname(file), specifier));
  return PUBLIC_EDGE.some((allowed) => allowed.test(resolved)) || FAKE_MODULE.test(resolved);
}

/**
 * Lists every import in `<serviceDirectory>/acceptance` that reaches into the service other than through its
 * startup point (`src/app/`, `src/instrumentation`), a Fake under a `testing/` directory or `contracts/`.
 * Packages, named by a bare literal specifier, are allowed; any other specifier is forbidden. Paths in the result are relative to the acceptance directory.
 */
export function findForbiddenAcceptanceImports(serviceDirectory: string): ForbiddenImport[] {
  const acceptance = join(serviceDirectory, "acceptance");
  return acceptanceFiles(acceptance).flatMap((file) =>
    moduleRequests(file, readFileSync(join(acceptance, file), "utf8"))
      .filter((request) => !reachesThroughPublicEdge(file, request))
      .map(({ specifier }) => ({ file, specifier })),
  );
}
