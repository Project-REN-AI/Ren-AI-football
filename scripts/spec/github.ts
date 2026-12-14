// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

export interface GitHubIssue {
  readonly number: number;
  readonly state: "open" | "closed";
  readonly body: string;
  readonly labels: readonly string[];
  readonly assignees: readonly string[];
  readonly openBlockers: number;
}

export interface GitHubConfig {
  readonly apiUrl: string;
  readonly token: string;
  readonly repository: string;
}

interface RawIssue {
  readonly number: number;
  readonly state: "open" | "closed";
  readonly body: string | null;
  readonly labels: readonly { readonly name: string }[];
  readonly assignees: readonly { readonly login: string }[];
  readonly issue_dependencies_summary?: { readonly blocked_by: number };
}

const PAGE_SIZE = 100;

function toIssue(raw: RawIssue): GitHubIssue {
  return {
    number: raw.number,
    state: raw.state,
    body: raw.body ?? "",
    labels: raw.labels.map((label) => label.name),
    assignees: raw.assignees.map((assignee) => assignee.login),
    openBlockers: raw.issue_dependencies_summary?.blocked_by ?? 0,
  };
}

/** REST-only client: remote sessions have no GraphQL. */
export class GitHub {
  readonly #config: GitHubConfig;

  constructor(config: GitHubConfig) {
    this.#config = config;
  }

  static fromEnv(): GitHub {
    const token = process.env["GH_TOKEN"] ?? process.env["GITHUB_TOKEN"];
    if (!token) throw new Error("missing environment variable GH_TOKEN");
    return new GitHub({
      apiUrl: process.env["GITHUB_API_URL"] ?? "https://api.github.com",
      token,
      repository: process.env["REPOSITORY"] ?? "Project-REN-AI/Ren-AI-football",
    });
  }

  async issue(number: number): Promise<GitHubIssue> {
    return toIssue(await this.#get<RawIssue>(`issues/${number}`));
  }

  async comments(number: number): Promise<string[]> {
    const comments = await this.#all<{ readonly body: string | null }>(`issues/${number}/comments`);
    return comments.map((comment) => comment.body ?? "");
  }

  async subIssues(number: number): Promise<GitHubIssue[]> {
    return (await this.#all<RawIssue>(`issues/${number}/sub_issues`)).map(toIssue);
  }

  async parent(number: number): Promise<GitHubIssue | undefined> {
    const response = await this.#request("GET", `issues/${number}/parent`);
    if (response.status === 404) return undefined;
    return toIssue((await this.#json(response, "GET", `issues/${number}/parent`)) as RawIssue);
  }

  async comment(number: number, body: string): Promise<void> {
    await this.#json(
      await this.#request("POST", `issues/${number}/comments`, { body }),
      "POST",
      `issues/${number}/comments`,
    );
  }

  async assign(number: number, login: string): Promise<void> {
    const path = `issues/${number}/assignees`;
    await this.#json(await this.#request("POST", path, { assignees: [login] }), "POST", path);
  }

  async close(number: number): Promise<void> {
    const path = `issues/${number}`;
    await this.#json(await this.#request("PATCH", path, { state: "closed", state_reason: "completed" }), "PATCH", path);
  }

  async branchHead(branch: string): Promise<string> {
    return (await this.#get<{ readonly commit: { readonly sha: string } }>(`branches/${encodeURIComponent(branch)}`))
      .commit.sha;
  }

  async openPullRequest(pull: { title: string; body: string; head: string; base: string }): Promise<string> {
    const response = await this.#request("POST", "pulls", pull);
    return ((await this.#json(response, "POST", "pulls")) as { readonly html_url: string }).html_url;
  }

  async #all<T>(path: string): Promise<T[]> {
    const items: T[] = [];
    for (let page = 1; ; page++) {
      const batch = await this.#get<T[]>(`${path}?per_page=${PAGE_SIZE}&page=${page}`);
      items.push(...batch);
      if (batch.length < PAGE_SIZE) return items;
    }
  }

  async #get<T>(path: string): Promise<T> {
    return (await this.#json(await this.#request("GET", path), "GET", path)) as T;
  }

  #request(method: string, path: string, body?: unknown): Promise<Response> {
    return fetch(`${this.#config.apiUrl}/repos/${this.#config.repository}/${path}`, {
      method,
      headers: {
        authorization: `Bearer ${this.#config.token}`,
        accept: "application/vnd.github+json",
        ...(body === undefined ? {} : { "content-type": "application/json" }),
      },
      ...(body === undefined ? {} : { body: JSON.stringify(body) }),
    });
  }

  async #json(response: Response, method: string, path: string): Promise<unknown> {
    if (!response.ok) throw new Error(`${method} ${path} failed (${response.status})`);
    return response.json();
  }
}
