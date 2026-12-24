// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

const DEFAULT_LIVE_API_URL = "http://localhost:8085";

/** The address at which the browser reaches the API of `live`: LIVE_API_URL, read on each call. */
export function liveApiUrl(): string {
  return process.env["LIVE_API_URL"] ?? DEFAULT_LIVE_API_URL;
}
