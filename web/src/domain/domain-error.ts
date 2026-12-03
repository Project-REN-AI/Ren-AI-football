// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import type { ProblemCode } from "./problem";

/**
 * A business rule violation detected by the domain, identified by its ProblemCode.
 * Carries no HTTP status nor any other transport detail; `detail` is an English explanation for developers.
 */
export class DomainError extends Error {
  override name = "DomainError";

  constructor(
    readonly code: ProblemCode,
    readonly detail: string,
  ) {
    super(detail);
  }
}
