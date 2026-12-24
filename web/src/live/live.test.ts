// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { readFileSync } from "node:fs";
import { afterEach, describe, expect, it } from "vitest";
import { parse } from "yaml";
import { liveApiUrl } from "./live";

interface Compose {
  readonly services: Record<
    "web" | "live",
    { readonly environment: Record<string, string>; readonly ports: readonly string[] }
  >;
}

const { services } = parse(readFileSync(new URL("../../../compose.yaml", import.meta.url), "utf8"), {
  merge: true,
}) as Compose;
const configured = process.env["LIVE_API_URL"];

afterEach(() => {
  if (configured === undefined) delete process.env["LIVE_API_URL"];
  else process.env["LIVE_API_URL"] = configured;
});

describe("liveApiUrl", () => {
  it("is where Compose publishes live, on this machine, without LIVE_API_URL", () => {
    delete process.env["LIVE_API_URL"];

    expect(liveApiUrl()).toBe("http://localhost:8085");
    expect(services.live.ports).toEqual(["127.0.0.1:8085:8080"]);
  });

  it("gets from Compose an address the browser reaches and live answers to", () => {
    const address = new URL(services.web.environment["LIVE_API_URL"] ?? "");

    expect(address.origin).toBe("http://localhost:8085");
    expect(services.live.environment["LIVE_HOSTS"]?.split(",")).toContain(address.host);
  });
});
