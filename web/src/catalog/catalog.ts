// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { type CatalogClient, httpCatalogClient } from "./catalog-client";

/** Where the catalog API answers when CATALOG_API_URL is not set: the port the Compose file publishes. */
const DEFAULT_CATALOG_API_URL = "http://127.0.0.1:8084";

/** Items per page of every listing the screens show. */
export const PAGE_SIZE = 50;

/** The CatalogClient of the catalog API at CATALOG_API_URL, read on each call. */
export function catalogClient(): CatalogClient {
  return httpCatalogClient(process.env["CATALOG_API_URL"] ?? DEFAULT_CATALOG_API_URL);
}
