// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { spawnSync } from "node:child_process";
import { existsSync } from "node:fs";
import { join, resolve } from "node:path";

const COMPOSE_FILE = "compose.yaml";
const LOOPBACK = "127.0.0.1";

interface LocalService {
  readonly name: string;
  readonly path: string;
  readonly loopbackPorts: readonly number[];
}

// See ADR-0033
const LOCAL_SERVICES: readonly LocalService[] = [
  { name: "ingestion", path: "services/ingestion", loopbackPorts: [] },
  { name: "live", path: "services/live", loopbackPorts: [8080] },
  { name: "web", path: "web", loopbackPorts: [3000] },
];

type Mapping = Record<string, unknown>;

function mapping(value: unknown): Mapping {
  return typeof value === "object" && value !== null && !Array.isArray(value) ? (value as Mapping) : {};
}

function list(value: unknown): readonly unknown[] {
  return Array.isArray(value) ? value : [];
}

function text(value: unknown): string | undefined {
  return typeof value === "string" ? value : undefined;
}

function resolveCompose(root: string, ...options: readonly string[]): Mapping {
  const args = ["compose", "--profile", "*", "config", "--format", "json", ...options];
  const result = spawnSync("docker", args, { cwd: root, encoding: "utf8" });
  if (result.status !== 0) throw new Error((result.stderr || result.error?.message || "").trim());
  return mapping(JSON.parse(result.stdout));
}

function runs(root: string, name: string, service: Mapping, local: LocalService): boolean {
  const build = mapping(service["build"]);
  const dockerfile = resolve(root, text(build["context"]) ?? "", text(build["dockerfile"]) ?? "Dockerfile");
  return name === local.name || dockerfile === resolve(root, local.path, "Dockerfile");
}

function portReach(port: Mapping, { loopbackPorts }: LocalService): string[] {
  const target = Number(port["target"]);
  const address = text(port["host_ip"]) ?? "every address";
  if (loopbackPorts.length === 0) return [`publishes container port ${target}, and it may publish none`];
  return [
    ...(loopbackPorts.includes(target)
      ? []
      : [`publishes container port ${target}, and it may publish only ${loopbackPorts.join(", ")}`]),
    ...(address === LOOPBACK ? [] : [`publishes container port ${target} on ${address}, not on ${LOOPBACK}`]),
  ];
}

function networkReach(service: Mapping, networks: Mapping): string[] {
  const mode = text(service["network_mode"]);
  return [
    ...(mode === undefined ? [] : [`sets network_mode ${mode}`]),
    ...Object.keys(mapping(service["networks"])).flatMap((name) => {
      const { driver = "bridge", driver_opts, external } = mapping(networks[name]);
      const own = driver === "bridge" && driver_opts === undefined && external !== true;
      return own ? [] : [`joins the network ${name}, which is not a plain bridge of this Compose file`];
    }),
  ];
}

function readsVariable({ ports, network_mode, networks }: Mapping): boolean {
  return JSON.stringify([ports, network_mode, networks]).replaceAll("$$", "").includes("$");
}

function exposures(root: string): string[] {
  const resolved = resolveCompose(root);
  const services = Object.entries(mapping(resolved["services"])).map(
    ([name, service]) => [name, mapping(service)] as const,
  );
  const literal = resolveCompose(root, "--no-interpolate");
  const networks = mapping(resolved["networks"]);
  const literalNetworks = mapping(literal["networks"]);

  return LOCAL_SERVICES.flatMap((local) =>
    services
      .filter(([name, service]) => runs(root, name, service, local))
      .flatMap(([name, service]) => {
        const joined = Object.keys(mapping(service["networks"])).map((network) => literalNetworks[network]);
        const written = { ...mapping(mapping(literal["services"])[name]), networks: joined };
        return [
          ...list(service["ports"]).flatMap((port) => portReach(mapping(port), local)),
          ...networkReach(service, networks),
          ...(readsVariable(written) ? ["takes its ports or network from a variable"] : []),
        ]
          .map((reach) => `service ${name} ${reach}`)
          .concat(
            services
              .filter(([, other]) => other["network_mode"] === `service:${name}`)
              .map(([other]) => `service ${other} shares the network of ${name}`),
          );
      }),
  ).concat(
    services
      .filter(([, service]) => text(service["network_mode"])?.startsWith("container:"))
      .map(([name]) => `service ${name} joins the network of a container, which may be one of a local-only service`),
  );
}

/** What lets the StatsBomb data the local-only services serve leave this machine, in the Compose file docker resolves at root. */
export function composeExposureProblems(root: string): string[] {
  if (!existsSync(join(root, COMPOSE_FILE))) return [];
  try {
    return exposures(root).map(
      (what) => `${COMPOSE_FILE}: ${what}; the StatsBomb terms forbid providing the data to third parties`,
    );
  } catch (error) {
    return [
      `${COMPOSE_FILE}: docker compose does not resolve it: ${error instanceof Error ? error.message : String(error)}`,
    ];
  }
}
