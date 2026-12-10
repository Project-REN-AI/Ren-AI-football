// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { describe, expect, it } from "vitest";
import { AMENDMENT_MARKER, CONTINUATION_MARKER, OUT_OF_SCOPE_MARKER, specItems, uncoveredItems } from "./items";

const BODY = [
  "## User Stories",
  "**US1.** Como consumidor, quero A.",
  "**US2.** Como consumidor, quero B, como em D9 do domínio anterior.",
  "## Implementation Decisions",
  "**D1.** Token bucket. Checagem: teste de contrato.",
  "## Testing Decisions",
  "**T1.** Suíte de contrato.",
].join("\n");

describe("spec items", () => {
  it("reads ids only from bold definitions at the start of a line", () => {
    expect(specItems({ body: BODY, comments: [] }).ids).toEqual(["US1", "US2", "D1", "T1"]);
  });

  it("reads continuations and amendments, and ignores other comments", () => {
    const comments = [
      `${CONTINUATION_MARKER}\n**T2.** Teste de borda.`,
      "**D7.** comentário solto não é spec",
      `${AMENDMENT_MARKER}\n**D2.** Nova decisão.`,
    ];

    expect(specItems({ body: BODY, comments }).ids).toEqual(["US1", "US2", "D1", "T1", "T2", "D2"]);
  });

  it("reports a duplicated id", () => {
    const comments = [`${AMENDMENT_MARKER}\n**D1.** De novo.`];

    expect(specItems({ body: BODY, comments }).duplicates).toEqual(["D1"]);
  });

  it("returns the items no ticket cites, minus those declared out of scope", () => {
    const spec = specItems({ body: BODY, comments: [`${OUT_OF_SCOPE_MARKER}\nT1 fica para o §5.`] });

    expect(uncoveredItems(spec, ["- [ ] Entrega US1 e D1", "- [ ] Entrega US12"])).toEqual(["US2"]);
  });
});
