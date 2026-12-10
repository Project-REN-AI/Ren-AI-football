#!/usr/bin/env node
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import { createServer } from "node:http";
import { readFileSync, readdirSync } from "node:fs";
import { join } from "node:path";
const [dir, port = "8090"] = process.argv.slice(2);
const mappings = readdirSync(dir).filter((f) => f.endsWith(".json"))
  .flatMap((f) => JSON.parse(readFileSync(join(dir, f), "utf8")).mappings);
createServer((req, res) => {
  const path = new URL(req.url, "http://x").pathname;
  if (path === "/__admin/health") { res.writeHead(200, { "Content-Type": "application/json" }); return res.end('{"status":"healthy"}'); }
  const m = mappings.find((x) => x.request.method === req.method && x.request.urlPath === path);
  console.log(`${new Date().toISOString()} ${req.method} ${req.url} -> ${m ? m.response.status : 404}`);
  if (!m) { res.writeHead(404); return res.end("no stub mapping"); }
  res.writeHead(m.response.status, m.response.headers ?? {});
  res.end(m.response.jsonBody !== undefined ? JSON.stringify(m.response.jsonBody) : (m.response.body ?? ""));
}).listen(Number(port), "127.0.0.1", () => console.log(`catalog-stub ready on http://127.0.0.1:${port} (${mappings.length} mappings)`));
