// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

import { writeFileSync } from "node:fs";
import { renderTokensCss } from "../src/design/tokens-css.ts";

writeFileSync(new URL("../src/app/tokens.css", import.meta.url), renderTokensCss());
