// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";

export interface DomainSource {
  readonly file: string;
  readonly source: string;
}

/** Every non-test TypeScript module under `domainDirectory`, with its path relative to that directory. */
export function domainSources(domainDirectory: string): DomainSource[] {
  return readdirSync(domainDirectory, { recursive: true, encoding: "utf8" })
    .filter((path) => /\.[cm]?tsx?$/.test(path) && !/\.test\.[cm]?tsx?$/.test(path))
    .map((file) => ({ file, source: readFileSync(join(domainDirectory, file), "utf8") }));
}
