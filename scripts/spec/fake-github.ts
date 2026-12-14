// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawn } from "node:child_process";
import { createServer, type IncomingMessage } from "node:http";
import type { AddressInfo } from "node:net";

export interface FakeIssue {
  readonly number: number;
  readonly state?: "open" | "closed";
  readonly body: string;
  readonly labels?: readonly string[];
  readonly comments?: readonly string[];
  readonly subIssues?: readonly number[];
  readonly assignees?: readonly string[];
  readonly openBlockers?: number;
}

export interface FakeIssueState {
  state: "open" | "closed";
  readonly comments: string[];
  readonly assignees: string[];
}

export interface FakeWorld {
  readonly issues: readonly FakeIssue[];
  readonly branches?: Readonly<Record<string, string>>;
}

export interface FakePullRequest {
  readonly title: string;
  readonly body: string;
  readonly head: string;
  readonly base: string;
}

export interface CliResult {
  readonly exitCode: number | null;
  readonly output: string;
}

const REPOSITORY = "Project-REN-AI/Ren-AI-football";

async function readJson(request: IncomingMessage): Promise<Record<string, unknown>> {
  let text = "";
  for await (const chunk of request) text += String(chunk);
  return text === "" ? {} : (JSON.parse(text) as Record<string, unknown>);
}

/** Serves the issue routes of the GitHub REST API from in-memory issues, and exposes their state after writes. Like GitHub, it answers 415 to a write whose body is not JSON. */
export async function serveFakeGitHub(world: readonly FakeIssue[] | FakeWorld) {
  const { issues, branches = {} }: FakeWorld = Array.isArray(world) ? { issues: world } : (world as FakeWorld);
  const pulls: FakePullRequest[] = [];
  const byNumber = new Map(issues.map((issue) => [issue.number, issue]));
  const state = new Map<number, FakeIssueState>(
    issues.map((issue) => [
      issue.number,
      { state: issue.state ?? "open", comments: [...(issue.comments ?? [])], assignees: [...(issue.assignees ?? [])] },
    ]),
  );
  const parentOf = new Map(
    issues.flatMap((issue) => (issue.subIssues ?? []).map((sub) => [sub, issue.number] as const)),
  );
  const raw = (issue: FakeIssue) => ({
    number: issue.number,
    state: state.get(issue.number)?.state ?? "open",
    body: issue.body,
    labels: (issue.labels ?? []).map((name) => ({ name })),
    assignees: (state.get(issue.number)?.assignees ?? []).map((login) => ({ login })),
    issue_dependencies_summary: { blocked_by: issue.openBlockers ?? 0 },
  });
  const prefix = `/repos/${REPOSITORY}/issues/`;

  const repo = `/repos/${REPOSITORY}/`;
  const route = async (method: string, url: URL, request: IncomingMessage): Promise<unknown> => {
    if (method === "GET" && url.pathname.startsWith(`${repo}branches/`)) {
      const sha = branches[decodeURIComponent(url.pathname.slice(`${repo}branches/`.length))];
      return sha === undefined ? undefined : { commit: { sha } };
    }
    if (method === "POST" && url.pathname === `${repo}pulls`) {
      const body = await readJson(request);
      pulls.push({
        title: String(body["title"]),
        body: String(body["body"]),
        head: String(body["head"]),
        base: String(body["base"]),
      });
      return { number: 900 + pulls.length, html_url: `https://github.com/${REPOSITORY}/pull/${900 + pulls.length}` };
    }
    if (!url.pathname.startsWith(prefix)) return undefined;
    const [number, resource] = url.pathname.slice(prefix.length).split("/");
    const issue = byNumber.get(Number(number));
    const issueState = state.get(Number(number));
    if (issue === undefined || issueState === undefined) return undefined;
    if (method === "POST" && resource === "comments") {
      issueState.comments.push(String((await readJson(request))["body"]));
      return {};
    }
    if (method === "POST" && resource === "assignees") {
      issueState.assignees.push(...((await readJson(request))["assignees"] as string[]));
      return raw(issue);
    }
    if (method === "PATCH" && resource === undefined) {
      issueState.state = (await readJson(request))["state"] === "closed" ? "closed" : "open";
      return raw(issue);
    }
    if (method !== "GET") return undefined;
    if (resource === undefined) return raw(issue);
    if (resource === "parent") {
      const parent = byNumber.get(parentOf.get(issue.number) ?? 0);
      return parent === undefined ? undefined : raw(parent);
    }
    if (url.searchParams.get("page") !== "1") return [];
    if (resource === "comments") return issueState.comments.map((body) => ({ body }));
    if (resource === "sub_issues") {
      return (issue.subIssues ?? []).flatMap((n) => {
        const sub = byNumber.get(n);
        return sub === undefined ? [] : [raw(sub)];
      });
    }
    return undefined;
  };

  const server = createServer((request, response) => {
    if (request.method !== "GET" && !String(request.headers["content-type"]).startsWith("application/json")) {
      response.writeHead(415, { "content-type": "application/json" });
      response.end(JSON.stringify({ message: "Unsupported Media Type" }));
      return;
    }
    void route(request.method ?? "GET", new URL(request.url ?? "/", "http://localhost"), request).then((json) => {
      response.writeHead(json === undefined ? 404 : 200, { "content-type": "application/json" });
      response.end(JSON.stringify(json ?? { message: "Not Found" }));
    });
  });
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  const { port } = server.address() as AddressInfo;
  return {
    url: `http://127.0.0.1:${port}`,
    pulls,
    issue: (number: number): FakeIssueState => state.get(number) ?? { state: "open", comments: [], assignees: [] },
    stop: () => new Promise<void>((resolve) => server.close(() => resolve())),
  };
}

export function runCli(script: string, apiUrl: string, args: readonly string[], stdin = ""): Promise<CliResult> {
  return new Promise((resolve) => {
    const child = spawn("bun", [script, ...args], {
      env: { ...process.env, GH_TOKEN: "test-token", GITHUB_API_URL: apiUrl, REPOSITORY },
    });
    let output = "";
    child.stdout.on("data", (chunk: Buffer) => (output += chunk.toString()));
    child.stderr.on("data", (chunk: Buffer) => (output += chunk.toString()));
    child.on("close", (exitCode) => resolve({ exitCode, output }));
    child.stdin.end(stdin);
  });
}
