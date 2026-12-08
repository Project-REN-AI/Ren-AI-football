// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { servicesAt } from "../affected-services/verdict";

const TEST_CODE: Readonly<Record<string, (path: string) => boolean>> = {
  java: (path) => path.startsWith("src/test/"),
  python: (path) => {
    const name = path.slice(path.lastIndexOf("/") + 1);
    return (
      path.split("/").includes("tests") ||
      /^test_.*\.py$/.test(name) ||
      name.endsWith("_test.py") ||
      name === "conftest.py"
    );
  },
  go: (path) => {
    const segments = path.split("/");
    return path.endsWith("_test.go") || segments.includes("testdata") || segments.includes("testsupport");
  },
  typescript: (path) => /\.test\.[cm]?[jt]sx?$/.test(path),
};

/**
 * Tells whether a repo-relative path is production code of the service at target: inside the service, outside its
 * acceptance/ directory and outside the test paths of the language its service.json declares.
 */
export function productionCodeOf(target: string, service: string): (file: string) => boolean {
  const declared = servicesAt(target).find(({ path }) => path === service);
  if (!declared) throw new Error(`${service} is not a service at ${target}`);
  const isTestCode = TEST_CODE[declared.language];
  if (!isTestCode) throw new Error(`${service}: no test path convention for ${declared.language}`);
  return (file) => {
    if (!file.startsWith(`${service}/`)) return false;
    const path = file.slice(service.length + 1);
    return !path.startsWith("acceptance/") && !isTestCode(path);
  };
}
