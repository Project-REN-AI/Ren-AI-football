// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { cleanup, render } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { MATCH_STATUSES } from "../../domain/catalog";
import { MatchStatusBadge } from "./match-status-badge";

afterEach(cleanup);

describe("MatchStatusBadge", () => {
  it.each(MATCH_STATUSES)("writes %s out next to an icon, never by color alone", (status) => {
    const { container } = render(<MatchStatusBadge status={status} />);

    expect(container.textContent).not.toBe("");
    expect(container.querySelector("svg")?.getAttribute("aria-hidden")).toBe("true");
  });
});
