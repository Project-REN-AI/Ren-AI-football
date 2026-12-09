// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { writeFileSync } from "node:fs";
import { renderFaviconSvg } from "../src/brand/mark.ts";
import { renderTokensCss } from "../src/design/tokens-css.ts";

writeFileSync(new URL("../src/app/tokens.css", import.meta.url), renderTokensCss());
writeFileSync(new URL("../src/app/icon.svg", import.meta.url), renderFaviconSvg());
